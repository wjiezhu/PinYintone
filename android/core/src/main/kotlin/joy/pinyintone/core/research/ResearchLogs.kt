package joy.pinyintone.core.research

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.bool
import joy.pinyintone.core.json.double
import joy.pinyintone.core.json.i
import joy.pinyintone.core.json.long
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str
import joy.pinyintone.core.json.toJson
import joy.pinyintone.core.practice.RecordSchema
import java.time.Instant
import java.util.UUID

/** 研究接口的时间：带时区的 ISO8601（UTC，毫秒非零时带小数秒）。服务端拒收数字与不带时区的串 */
fun isoTime(millis: Long): String = Instant.ofEpochMilli(millis).toString()

fun parseIsoTime(text: String): Long = Instant.parse(
    // 服务端输出 +00:00；Instant.parse 在 JDK 17 / Android 上两种都认，这里统一成 Z 以防旧实现
    if (text.endsWith("+00:00")) text.removeSuffix("+00:00") + "Z" else text
).toEpochMilli()

/**
 * 前台使用会话编号（字典 §7 `session_id`）。对应 Swift `ResearchSession.swift`。
 *
 * 操作定义：**冷启动，或退到后台超过 30 分钟**，即创建新编号。这**不是真实学习课次**。
 * `session_elapsed_ms` 用单调时钟测量：墙钟会被改动或校时，做差值会出现负数。
 */
class ResearchSession(private val uptimeMs: () -> Long) {
    var sessionID: String = UUID.randomUUID().toString()
        private set
    private var startedAt = uptimeMs()
    private var backgroundedAt: Long? = null

    /** 自本会话开始的单调经过毫秒数 */
    val elapsedMs: Long get() = maxOf(0, uptimeMs() - startedAt)

    fun didEnterBackground() { backgroundedAt = uptimeMs() }

    /** 回到前台。超过阈值则轮换会话编号并返回 true */
    fun willEnterForeground(): Boolean {
        val bg = backgroundedAt
        backgroundedAt = null
        if (bg == null || uptimeMs() - bg <= BACKGROUND_THRESHOLD_MS) return false
        sessionID = UUID.randomUUID().toString()
        startedAt = uptimeMs()
        return true
    }

    companion object { const val BACKGROUND_THRESHOLD_MS = 30 * 60 * 1000L }
}

/** 固定错误码（字典 §8）。服务端按白名单校验 */
enum class ResearchErrorCode(val raw: String) {
    PERMISSION_DENIED("permission_denied"), NO_SIGNAL("no_signal"), SIGNAL_UNUSABLE("signal_unusable"),
    NETWORK_UNAVAILABLE("network_unavailable"), TIMEOUT("timeout"),
    ANALYSIS_ENGINE_ERROR("analysis_engine_error"), PLAYBACK_ERROR("playback_error"),
    RENDER_ERROR("render_error"), ADVICE_SERVICE_ERROR("advice_service_error"), UNKNOWN("unknown"),
}

/** 一次练习尝试的研究记录（字典 §7）。对应 Swift `ResearchAttemptRecord` */
data class ResearchAttemptRecord(
    val attemptID: String,
    val sessionID: String,
    /** fixed_word / free_text / self_test（Android 这一阶段没有现场实测的 pretest / posttest） */
    val taskType: String,
    /** free_text 为 null——**不存用户原文** */
    val lexemeVersionID: String?,
    val retryOfAttemptID: String?,
    /** 自测时记该词此前已练过几次 */
    val priorPracticeCount: Int?,
    val startedAt: Long,
    val status: String,
    val finishedAt: Long? = null,
    val recordingDurationMs: Int? = null,
    val analysisDurationMs: Int? = null,
    val signalStatus: String = "unknown",
    /** **失败或无有效指标为 null**——不把旧表的 -1 哨兵搬过来（CLAUDE.md 禁令 23） */
    val metricValue: Double? = null,
    /** 无有效评分为 null。**null 不等于未通过** */
    val passed: Boolean? = null,
    val errorCode: String? = null,
    /** 分析结果**首次成功渲染**的时间；仅拿到结果不算 */
    val resultDisplayedAt: Long? = null,
    val timeQuality: String = "valid",
    /** v8：走势跨度（半音）。只有 succeeded 才可能有值，**不填占位值** */
    val pitchSpanSemitones: Double? = null,
    val platform: String? = RecordSchema.PLATFORM,
) {
    /** `wire = true`：发给服务端的形状（时间为 ISO8601）；false：本机落盘（毫秒） */
    fun toMap(wire: Boolean): Map<String, Any?> {
        fun t(ms: Long?): Any? = if (wire) ms?.let(::isoTime) else ms
        return mapOf(
            "attemptID" to attemptID, "sessionID" to sessionID, "taskType" to taskType,
            "lexemeVersionID" to lexemeVersionID, "retryOfAttemptID" to retryOfAttemptID,
            "priorPracticeCount" to priorPracticeCount, "startedAt" to t(startedAt), "status" to status,
            "finishedAt" to t(finishedAt), "recordingDurationMs" to recordingDurationMs,
            "analysisDurationMs" to analysisDurationMs, "signalStatus" to signalStatus,
            "metricValue" to metricValue, "passed" to passed, "errorCode" to errorCode,
            "resultDisplayedAt" to t(resultDisplayedAt), "timeQuality" to timeQuality,
            "pitchSpanSemitones" to pitchSpanSemitones, "platform" to platform,
        )
    }

    companion object {
        const val FIXED_WORD = "fixed_word"
        const val FREE_TEXT = "free_text"
        const val SELF_TEST = "self_test"

        fun fromMap(o: Map<String, Any?>) = ResearchAttemptRecord(
            attemptID = o["attemptID"].str()!!, sessionID = o["sessionID"].str()!!,
            taskType = o["taskType"].str()!!, lexemeVersionID = o["lexemeVersionID"].str(),
            retryOfAttemptID = o["retryOfAttemptID"].str(), priorPracticeCount = o["priorPracticeCount"]?.i(),
            startedAt = o["startedAt"].long(), status = o["status"].str()!!,
            finishedAt = o["finishedAt"]?.long(), recordingDurationMs = o["recordingDurationMs"]?.i(),
            analysisDurationMs = o["analysisDurationMs"]?.i(),
            signalStatus = o["signalStatus"].str() ?: "unknown",
            metricValue = o["metricValue"]?.double(), passed = o["passed"].bool(),
            errorCode = o["errorCode"].str(), resultDisplayedAt = o["resultDisplayedAt"]?.long(),
            timeQuality = o["timeQuality"].str() ?: "valid",
            pitchSpanSemitones = o["pitchSpanSemitones"]?.double(), platform = o["platform"].str(),
        )
    }
}

/**
 * 尝试记录的采集入口。对应 Swift `ResearchAttemptLog`。
 *
 * 一次真实录音 = 一个新的 `attempt_id`。四种结局分别保存：有效结果、技术失败、用户取消、未知中断。
 * 后三种**没有成绩**——不是零分。进行中的尝试也落盘：App 在录音或分析途中被杀，
 * 下次启动时这条尝试按 `interrupted_unknown` 结账，而不是凭空消失。
 */
class ResearchAttemptLog internal constructor(
    private val store: ResearchStore,
    private val session: ResearchSession,
    private val clock: () -> Long,
    private val uptimeMs: () -> Long,
    private val onQueued: () -> Unit,
) {
    private var pendingList: List<ResearchAttemptRecord> = emptyList()
    private val inFlight = LinkedHashMap<String, ResearchAttemptRecord>()
    /** 单调时钟起点。不落盘——跨进程的时长本来就量不出来 */
    private val startUptime = HashMap<String, Long>()

    val pending: List<ResearchAttemptRecord> get() = synchronized(store.lock) { pendingList }

    /** 换账号（或启动）后重新加载。上次进程留下的进行中尝试一律是**未知中断** */
    internal fun reload() = synchronized(store.lock) {
        pendingList = decode(store.loadQueue(PENDING))
        val orphans = decode(store.loadQueue(IN_FLIGHT))
        inFlight.clear(); startUptime.clear()
        pendingList = pendingList + orphans.map {
            // 结束时间不知道，留空；时长同样量不出来
            it.copy(status = "interrupted_unknown", metricValue = null, passed = null,
                    resultDisplayedAt = null, pitchSpanSemitones = null, timeQuality = "unknown")
        }
        persist()
    }

    /**
     * 开始一次尝试（= 开始录音）。进入词页但没录音不调用本方法。
     * @return 是否真的开始记录（未在采集时为 false）
     */
    fun begin(attemptID: String, taskType: String, lexemeVersionID: String?, priorPracticeCount: Int?,
              retryOf: String? = null): Boolean = synchronized(store.lock) {
        val now = clock()
        if (!ResearchGate.shouldCollect(store.state, now)) return false
        inFlight[attemptID] = ResearchAttemptRecord(
            attemptID = attemptID, sessionID = session.sessionID, taskType = taskType,
            lexemeVersionID = lexemeVersionID, retryOfAttemptID = retryOf,
            priorPracticeCount = priorPracticeCount, startedAt = now, status = "recording",
        )
        startUptime[attemptID] = uptimeMs()
        persist()
        true
    }

    /** 该编号的尝试是否正在被记录（已开始、尚未结账） */
    fun isTracking(id: String): Boolean = synchronized(store.lock) { inFlight.containsKey(id) }

    /** 录音结束、开始分析 */
    fun markAnalyzing(id: String) = edit(id, flush = false) {
        it.copy(status = "analyzing", recordingDurationMs = elapsed(id))
    }

    /**
     * 评分成功。`metric` 是实际指标值，`passed` 是实际判定结果（含闸门，**不是**按阈值重算）。
     * 指标必须是非负有限数：NaN / Infinity 不是成绩，按分析失败处理。
     */
    fun markSucceeded(id: String, metric: Double, passed: Boolean, pitchSpanSemitones: Float? = null) {
        if (!metric.isFinite() || metric < 0) {
            markFailed(id, "analysis_failed", ResearchErrorCode.ANALYSIS_ENGINE_ERROR)
            return
        }
        edit(id, flush = false) {
            it.copy(status = "succeeded", finishedAt = clock(), analysisDurationMs = elapsed(id),
                    signalStatus = "usable", metricValue = metric, passed = passed,
                    pitchSpanSemitones = pitchSpanSemitones?.takeIf(Float::isFinite)?.toDouble())
        }
    }

    /** 技术失败。**metric 与 passed 保持 null**——不填零分替代（需求 R07） */
    fun markFailed(id: String, status: String, error: ResearchErrorCode) = edit(id, flush = true) {
        it.copy(status = status, finishedAt = clock(), signalStatus = "unusable", metricValue = null,
                passed = null, pitchSpanSemitones = null, errorCode = error.raw)
    }

    /** 用户主动取消（录音中切词、退出页面、取消自测）。不是失败，也没有成绩 */
    fun markCancelled(id: String) = edit(id, flush = true) {
        it.copy(status = "cancelled", finishedAt = clock(),
                recordingDurationMs = it.recordingDurationMs ?: elapsed(id), metricValue = null, passed = null)
    }

    /** 被系统打断（来电、切后台、麦克风被占用）而没能完成：确知没完成，不确知原因 */
    fun markInterrupted(id: String) = edit(id, flush = true) {
        it.copy(status = "interrupted_unknown", finishedAt = clock(), metricValue = null, passed = null)
    }

    /** 结果**实际渲染**到屏幕。只有这一步之后才算一次合格练习 */
    fun markResultDisplayed(id: String) = edit(id, flush = true) { it.copy(resultDisplayedAt = clock()) }

    /** 自测等不展示结果的路径：直接结账，不填 resultDisplayedAt */
    fun finishWithoutDisplay(id: String) = edit(id, flush = true) { it }

    internal fun clearPendingOnWithdrawal() = synchronized(store.lock) {
        pendingList = emptyList(); inFlight.clear(); startUptime.clear()
        persist()
    }

    internal fun remove(ids: Set<String>) = synchronized(store.lock) {
        if (ids.isEmpty()) return
        pendingList = pendingList.filter { it.attemptID !in ids }
        persist()
    }

    private fun edit(id: String, flush: Boolean, change: (ResearchAttemptRecord) -> ResearchAttemptRecord) {
        val queued = synchronized(store.lock) {
            val r = inFlight[id] ?: return
            val next = change(r)
            if (flush) {
                inFlight.remove(id); startUptime.remove(id)
                pendingList = pendingList + next
            } else inFlight[id] = next
            persist()
            flush
        }
        // 这次尝试已有定论：安排上传，不等下次打开 App
        if (queued) onQueued()
    }

    private fun elapsed(id: String): Int? = startUptime[id]?.let { maxOf(0, uptimeMs() - it).toInt() }

    private fun persist() {
        store.saveQueue(PENDING, if (pendingList.isEmpty()) null else toJson(pendingList.map { it.toMap(false) }))
        store.saveQueue(IN_FLIGHT, if (inFlight.isEmpty()) null else toJson(inFlight.values.map { it.toMap(false) }))
    }

    private fun decode(json: String?): List<ResearchAttemptRecord> = runCatching {
        (Json.parse(json ?: return emptyList()) as List<*>).map { ResearchAttemptRecord.fromMap(it.obj()) }
    }.getOrDefault(emptyList())

    private companion object {
        const val PENDING = "attempts"
        const val IN_FLIGHT = "attempts.inflight"
    }
}

/** 一条待上报的操作事件（字典 §8）。事件名是**白名单**，服务端按冻结版本校验 */
data class ResearchEvent(
    /** 主键，**离线上传幂等键**：同一事件重传复用同一 id */
    val eventID: String,
    val sessionID: String,
    val attemptID: String?,
    val lexemeVersionID: String?,
    val name: String,
    val occurredAt: Long,
    val sessionElapsedMs: Long?,
    val uiLanguage: String,
    val payload: Map<String, String>,
) {
    /** 上报时的字段名以服务端 `ResearchEventDTO` 为准：事件名是 `eventName`，不是 `name` */
    fun toMap(wire: Boolean): Map<String, Any?> = mapOf(
        "eventID" to eventID, "sessionID" to sessionID, "attemptID" to attemptID,
        "lexemeVersionID" to lexemeVersionID, "eventName" to name,
        "occurredAt" to (if (wire) isoTime(occurredAt) else occurredAt),
        "sessionElapsedMs" to sessionElapsedMs, "uiLanguage" to uiLanguage, "payload" to payload,
    )

    /** 按字典 §8 校验。**构造即校验**，不允许先落库再补检。返回不合格的原因；合格为 null */
    fun validationError(): String? {
        val allowed = ALLOWED_PAYLOAD_KEYS[name] ?: return "unknown_event:$name"
        if (name in REQUIRES_ATTEMPT && attemptID == null) return "missing_attempt_id"
        if (sessionElapsedMs != null && sessionElapsedMs < 0) return "negative_elapsed"
        payload.keys.firstOrNull { it !in allowed }?.let { return "payload_key_not_allowed:$it" }
        return null
    }

    companion object {
        const val TASK_OPENED = "task_opened"
        const val MODEL_AUDIO_STARTED = "model_audio_started"
        const val FEEDBACK_DISPLAYED = "feedback_displayed"
        const val FEEDBACK_MODE_CHANGED = "feedback_mode_changed"
        const val HISTORY_OPENED = "history_opened"
        const val OPERATION_ERROR = "operation_error"

        /** 各事件允许的 payload 字段。与服务端 `ALLOWED_PAYLOAD_KEYS` 相同（现场实测的事件 Android 不产生） */
        val ALLOWED_PAYLOAD_KEYS: Map<String, Set<String>> = mapOf(
            TASK_OPENED to setOf("task_type"),
            FEEDBACK_DISPLAYED to setOf("mode"),
            FEEDBACK_MODE_CHANGED to setOf("from_mode", "to_mode"),
            OPERATION_ERROR to setOf("stage", "error_code"),
            "crash_report_received" to setOf("crash_occurred_at"),
            MODEL_AUDIO_STARTED to emptySet(),
            "learner_audio_started" to emptySet(),
            HISTORY_OPENED to emptySet(),
        )
        val REQUIRES_ATTEMPT = setOf("learner_audio_started", FEEDBACK_DISPLAYED, FEEDBACK_MODE_CHANGED)

        /** 反馈呈现方式在研究库里的编码：static_color / pitch_curve（与 App 内部的 staticColor / dynamicF0 不同） */
        fun feedbackMode(styleRaw: String): String = if (styleRaw == "staticColor") "static_color" else "pitch_curve"

        fun fromMap(o: Map<String, Any?>) = ResearchEvent(
            eventID = o["eventID"].str()!!, sessionID = o["sessionID"].str()!!,
            attemptID = o["attemptID"].str(), lexemeVersionID = o["lexemeVersionID"].str(),
            name = o["eventName"].str()!!, occurredAt = o["occurredAt"].long(),
            sessionElapsedMs = o["sessionElapsedMs"]?.long(), uiLanguage = o["uiLanguage"].str()!!,
            payload = (o["payload"]?.obj() ?: emptyMap()).mapValues { it.value as String },
        )
    }
}

/**
 * 操作事件的采集入口。对应 Swift `ResearchEventLog`。
 *
 * 1. **门禁在写入前**——未纳入 / 不合资格 / 窗口外一律不产生研究事件。
 * 2. **事件即校验**——不合格就不入队，避免脏事件上报时被拒、变成静默丢失。
 * 3. **幂等键随事件生成**。4. **队列落盘、按账号隔离**。
 *
 * 事件只在**实际发生**时记（播放开始、反馈已显示），不用按钮点击或重绘代替（CLAUDE.md 禁令 26）。
 */
class ResearchEventLog internal constructor(
    private val store: ResearchStore,
    private val session: ResearchSession,
    private val clock: () -> Long,
    private val uiLanguage: () -> String,
    private val onQueued: () -> Unit,
) {
    private var pendingList: List<ResearchEvent> = emptyList()

    val pending: List<ResearchEvent> get() = synchronized(store.lock) { pendingList }

    internal fun reload() = synchronized(store.lock) {
        pendingList = runCatching {
            (Json.parse(store.loadQueue(QUEUE) ?: return@runCatching emptyList()) as List<*>)
                .map { ResearchEvent.fromMap(it.obj()) }
        }.getOrDefault(emptyList())
    }

    /** 记录一条事件。返回是否真的入队（未采集或校验失败为 false） */
    fun log(name: String, attemptID: String? = null, lexemeVersionID: String? = null,
            payload: Map<String, String> = emptyMap()): Boolean {
        synchronized(store.lock) {
            val now = clock()
            if (!ResearchGate.shouldCollect(store.state, now)) return false
            val event = ResearchEvent(
                eventID = UUID.randomUUID().toString(), sessionID = session.sessionID, attemptID = attemptID,
                lexemeVersionID = lexemeVersionID, name = name, occurredAt = now,
                sessionElapsedMs = session.elapsedMs,
                // 用户在 App 内选择并实际看到的界面语言，不是系统区域
                uiLanguage = uiLanguage(), payload = payload,
            )
            if (event.validationError() != null) return false
            pendingList = pendingList + event
            persist()
        }
        onQueued()
        return true
    }

    /** 退出研究：立即清空待上传队列（字典 §5） */
    internal fun clearPendingOnWithdrawal() = synchronized(store.lock) { pendingList = emptyList(); persist() }

    internal fun remove(ids: Set<String>) = synchronized(store.lock) {
        if (ids.isEmpty()) return
        pendingList = pendingList.filter { it.eventID !in ids }
        persist()
    }

    private fun persist() {
        store.saveQueue(QUEUE, if (pendingList.isEmpty()) null else toJson(pendingList.map { it.toMap(false) }))
    }

    private companion object { const val QUEUE = "events" }
}
