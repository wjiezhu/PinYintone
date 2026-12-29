package joy.pinyintone.core.research

import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str

/**
 * 研究数据的上报通道：退出指令、问卷、尝试、事件。对应 Swift `ResearchUploader.swift`
 * （Android 这一阶段没有录音上传与练习建议）。
 *
 * - **幂等靠编号**：上报失败不丢记录、不换编号，下次原样重传。
 * - **成功才出队**。**顺序有外键依赖**：身份与背景表确认 → 尝试 → 关联事件。
 * - **区分「等一等」和「没用了」**：断网、超时、5xx 保留队列；服务端对某条记录的明确拒绝则移出队列并计数。
 * - **退出优先**：有待同步的退出指令时，先发它；发出去之前和之后都不再上传任何研究内容。
 * - **不看采集窗口**：这里传的是已经合法产生的数据。窗口关闭后照样补传。
 */
class ResearchUploader internal constructor(
    private val store: ResearchStore,
    private val transport: ResearchTransport,
    private val surveys: SurveyCenter,
    private val attempts: ResearchAttemptLog,
    private val events: ResearchEventLog,
    private val stopLocally: (ResearchState.Participation) -> Unit,
) {
    private val busy = Any()
    @Volatile private var uploading = false
    @Volatile private var requestedWhileBusy = false

    /** 尝试上报全部待传内容。返回本次服务端确认的记录条数。**阻塞**，在后台线程调 */
    fun flush(): Int {
        synchronized(busy) {
            if (uploading) { requestedWhileBusy = true; return 0 }   // 正在传：传完再跑一轮
            uploading = true
        }
        var total = 0
        try {
            do {
                requestedWhileBusy = false
                total += flushOnce()
            } while (requestedWhileBusy)
        } finally {
            uploading = false
        }
        return total
    }

    private fun flushOnce(): Int {
        // 上传途中用户可能登出或换账号。每一步落结果前都核对还是不是同一个账号，
        // 不是就立刻停——不能把 A 的回执记到 B 的状态上。
        val account = store.accountKey ?: return 0
        fun sameAccount() = store.accountKey == account

        // 1) 退出指令最先。它没同步成功之前，什么研究内容都不传。
        store.state.pendingWithdrawal?.let { w ->
            try {
                transport.request("POST", "research/withdraw", body = mapOf(
                    "participantID" to w.participantID, "consentVersion" to w.consentVersion,
                    "consentLanguage" to w.language, "occurredAt" to isoTime(w.occurredAt)))
            } catch (e: ResearchApiException) {
                // 服务端不认识这位参与者等：再试也一样。指令作废，端侧早已停采
                if (e.isRetryable) return 0
            }
            if (!sameAccount()) return 0
            store.update { it.copy(pendingWithdrawal = null) }
            return 1
        }

        val state = store.state
        if (!ResearchGate.canUpload(state)) return 0
        val pid = state.participantID ?: return 0
        val mid = state.manifestID ?: return 0
        var uploaded = 0

        // 2) 问卷。背景表排最前：它是服务端复核资格的依据。
        for (record in SurveyCenter.recordsNeedingUpload(state)) {
            val sending = record.status
            val timing = record.timingClass
                ?: SurveyCenter.timingClass(record.formKey, record.invitedAt, store.state)
            try {
                val ack = transport.request("POST", "research/surveys",
                                            body = surveyBody(record, timing, pid, mid)).obj()
                if (!sameAccount()) return uploaded
                // 与服务端此刻保存的状态对账（它可能已存有另一台设备提交的最终答案）
                surveys.reconcile(record.formKey, sending, SurveyRecord.Status.of(ack["status"].str()))
                uploaded += 1
            } catch (e: ResearchApiException) {
                if (!sameAccount()) return uploaded
                if (handleRefusal(e) || e.isRetryable) return uploaded
                // 这份问卷被明确拒收（如窗口已关闭、版本不符）：不再重试，也**不**显示为已提交
                surveys.markRejected(record.formKey, e.reasonCode ?: "rejected")
            }
        }

        // 背景表还没被服务端确认：尝试与事件先不传（外键与资格都依赖它）
        if (!store.state.backgroundAcked) return uploaded

        // 3) 尝试 → 4) 事件。前一类没传完就不传后一类。
        while (true) {
            val batch = attempts.pending.take(BATCH_SIZE)
            if (batch.isEmpty()) break
            val ok = send("attempts", batch.size, ::sameAccount) {
                transport.request("POST", "research/attempts", body = mapOf(
                    "participantID" to pid, "manifestID" to mid, "attempts" to batch.map { it.toMap(wire = true) }))
            }
            if (!ok) return uploaded
            attempts.remove(batch.map { it.attemptID }.toSet())
            uploaded += batch.size
        }
        while (true) {
            val batch = events.pending.take(BATCH_SIZE)
            if (batch.isEmpty()) break
            val ok = send("events", batch.size, ::sameAccount) {
                transport.request("POST", "research/events", body = mapOf(
                    "participantID" to pid, "manifestID" to mid, "events" to batch.map { it.toMap(wire = true) }))
            }
            if (!ok) return uploaded
            events.remove(batch.map { it.eventID }.toSet())
            uploaded += batch.size
        }
        return uploaded
    }

    /**
     * 发一批。true = 这批处理完了，可以出队（入库、重复或被明确拒收）；
     * false = 这一轮到此为止（稍后重试，或换了账号，或已被服务端停收）。
     */
    private fun send(queue: String, count: Int, sameAccount: () -> Boolean, call: () -> Any?): Boolean {
        return try {
            val ack = call() as? Map<*, *>
            if (!sameAccount()) return false
            store.addDeadLetters((ack?.get("rejected") as? List<*>)?.size ?: 0, queue)
            true
        } catch (e: ResearchApiException) {
            if (!sameAccount()) return false
            if (handleRefusal(e) || e.isRetryable) return false
            // 整批被明确拒绝（格式不被接受等）。重传不会有不同结果：记入拒收计数后出队
            store.addDeadLetters(count, queue)
            true
        }
    }

    /**
     * 服务端表示「不再接收这位参与者的研究数据」时，端侧跟着停。返回 true 表示本轮上传应当结束。
     * 两种情形：服务端已无有效同意，或背景表复核后不符合纳入条件。
     */
    private fun handleRefusal(e: ResearchApiException): Boolean {
        if (e.status != 403) return false
        stopLocally(if (e.reasonCode == "not_eligible") ResearchState.Participation.INELIGIBLE
                    else ResearchState.Participation.WITHDRAWN)
        return true
    }

    companion object {
        /** 单批上限。批太大时一次网络失败会拖住全部记录 */
        const val BATCH_SIZE = 50

        /**
         * 一份问卷的上报体。邀请时间、邀请时合格次数、语言、表单与译文版本都取自**实例里的快照**，
         * 不是此刻的值。未最终提交时不带答案。
         */
        fun surveyBody(record: SurveyRecord, timingClass: String, participantID: String,
                       manifestID: String): Map<String, Any?> {
            val isFinal = record.status.isFinal
            return mapOf(
                "participantID" to participantID, "manifestID" to manifestID,
                "surveyInstanceID" to record.instanceID,
                "invitedAt" to isoTime(record.invitedAt),
                "outcome" to mapOf(
                    "formKey" to record.formKey, "formVersion" to record.formVersion,
                    "translationVersion" to record.translationVersion, "language" to record.language,
                    "answers" to (if (isFinal) record.answers else emptyList()).map {
                        mapOf("questionID" to it.questionID, "state" to it.state.raw,
                              "optionCodes" to it.optionCodes, "textValue" to it.textValue,
                              "answeredAt" to it.answeredAt?.let(::isoTime))
                    },
                    "status" to record.status.raw,
                    "startedAt" to record.startedAt?.let(::isoTime),
                    "submittedAt" to (if (isFinal) record.submittedAt?.let(::isoTime) else null),
                ),
                "timingClass" to timingClass,
                "qualifyingAttemptsAtInvite" to record.qualifyingAttemptsAtInvite,
            )
        }
    }
}
