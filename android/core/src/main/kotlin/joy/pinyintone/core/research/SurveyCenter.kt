package joy.pinyintone.core.research

import java.util.UUID

/**
 * 问卷的邀请、草稿、提交与计数（需求 R05、字典 §10）。对应 Swift `SurveyCenter.swift`。
 *
 * 一份问卷从头到尾是**同一个实例**：邀请时生成编号并拍下快照，之后「稍后填写」「继续填写」
 * 「提交」「上传重试」都作用在这一个实例上。
 *
 * 合格练习的计数口径（研究者已确认）：
 * - **只算「分析成功且结果已实际显示」的固定词条练习**；**不要求评分通过**；同词重录可累计；
 * - **自由文本、自测、技术失败不计入**。按 `attempt_id` 去重。
 */
class SurveyCenter internal constructor(
    private val store: ResearchStore,
    private val forms: Map<String, SurveyForm>,
    private val clock: () -> Long,
    private val uiLanguage: () -> String,
    private val defaultPostTriggerCount: () -> Int,
    private val onChanged: () -> Unit,
) {
    // ---------- 练习起点与合格计数 ----------

    /** 记下新版中首次开始练习的时间（只记第一次）。对**所有已登录账号**都记，不限研究参与者 */
    fun markPracticeStarted() {
        store.update { if (it.firstPracticeStartedAt == null) it.copy(firstPracticeStartedAt = clock()) else it }
    }

    val qualifyingCount: Int get() = store.state.qualifyingCount

    /** 使用后问卷的触发次数。纳入时随身份一起记下，离线也能正确计数 */
    val threshold: Int get() = store.state.postTriggerCount ?: defaultPostTriggerCount()

    /**
     * 记一次合格练习。返回是否**恰好**在本次达到邀请条件。达到条件只是把「该邀请了」记下来，
     * **不在这里弹问卷**：用户这时正在看刚出来的反馈（见 [consumePostInvitationIfDue]）。
     */
    fun recordQualifyingAttempt(attemptID: String, taskType: String, resultDisplayed: Boolean): Boolean {
        if (taskType != ResearchAttemptRecord.FIXED_WORD || !resultDisplayed) return false
        var reached = false
        val limit = threshold
        store.update { s ->
            if (!ResearchGate.shouldCollect(s, clock()) || attemptID in s.countedAttemptIDs) return@update s
            val count = s.qualifyingCount + 1
            // 只自动邀请一次：已有使用后问卷实例（不论什么状态）就不再触发
            val due = count >= limit && s.surveys[POST_KEY] == null && !s.postInvitationDue
            reached = due
            s.copy(countedAttemptIDs = s.countedAttemptIDs + attemptID, qualifyingCount = count,
                   postInvitationDue = s.postInvitationDue || due)
        }
        return reached
    }

    val isPostInvitationDue: Boolean get() = store.state.postInvitationDue

    /** 用户结束了当前这次反馈（换词、再练、离开页面）——现在可以邀请了 */
    fun consumePostInvitationIfDue(): SurveyRecord? {
        if (!store.state.postInvitationDue) return null
        val record = invite(POST_KEY)
        store.update { it.copy(postInvitationDue = false) }
        return record
    }

    // ---------- 邀请 ----------

    /**
     * 为某份问卷建立实例（已存在则原样返回）。邀请是新的研究数据，须在采集中。
     * 快照在此刻定下：时间、当时的合格次数、当时的界面语言、表单与译文版本。
     */
    fun invite(formKey: String): SurveyRecord? {
        var result: SurveyRecord? = null
        val created = store.update { s ->
            s.surveys[formKey]?.let { result = it; return@update s }
            val now = clock()
            val form = forms[formKey]
            if (form == null || !ResearchGate.shouldCollect(s, now)) return@update s
            val record = SurveyRecord(
                instanceID = UUID.randomUUID().toString(), formKey = formKey,
                formVersion = form.formVersion, translationVersion = form.translationVersion,
                language = uiLanguage(), invitedAt = now,
                // 背景与前置问卷邀请时合格次数为 0，不事后用新增次数覆盖（字典 §10）
                qualifyingAttemptsAtInvite = if (formKey == POST_KEY) s.qualifyingCount else 0,
                status = SurveyRecord.Status.INVITED,
            )
            result = record
            s.copy(surveys = s.surveys + (formKey to record), surveyBannerDismissed = false)
        }
        if (created) onChanged()
        return result
    }

    fun record(formKey: String): SurveyRecord? = store.state.surveys[formKey]

    // ---------- 作答 ----------

    private fun edit(formKey: String, schedule: Boolean, change: (ResearchState, SurveyRecord) -> SurveyRecord) {
        val changed = store.update { s ->
            val r = s.surveys[formKey] ?: return@update s
            if (r.status.isFinal) return@update s
            s.copy(surveys = s.surveys + (formKey to change(s, r)))
        }
        if (changed && schedule) onChanged()
    }

    /** 保存草稿。每次作答变化都调用：返回、切后台、重启都不丢 */
    fun saveDraft(formKey: String, draft: SurveyDraft) = edit(formKey, schedule = false) { _, r ->
        r.copy(draft = draft, startedAt = r.startedAt ?: clock())
    }

    /** 「稍后填写」。保留草稿；之后可从首页或设置恢复 */
    fun deferSurvey(formKey: String) = edit(formKey, schedule = true) { _, r ->
        r.copy(status = SurveyRecord.Status.DEFERRED)
    }

    /** 「不填写」。明确拒绝——与「稍后填写」和「跳过某题」都不是一回事 */
    fun decline(formKey: String) = edit(formKey, schedule = true) { s, r ->
        val now = clock()
        r.copy(status = SurveyRecord.Status.DECLINED, submittedAt = now,
               timingClass = timingClass(formKey, now, s), answers = emptyList(), draft = null)
    }

    /** 提交。答案先落在本机，由上传队列可靠送达；服务端确认前**不算已提交**（禁令 21） */
    fun submit(formKey: String, answers: List<SurveyAnswer>) = edit(formKey, schedule = true) { s, r ->
        val now = clock()
        r.copy(status = status(answers), submittedAt = now, startedAt = r.startedAt ?: now,
               timingClass = timingClass(formKey, now, s), answers = answers, draft = null)
    }

    // ---------- 上传状态 ----------

    /**
     * 上传得到服务端确认后对账。`sent` 是这次发出去的状态，`server` 是服务端此刻保存的状态。
     * 服务端已是**最终状态**而本机不是（同一账号在另一台设备上已经填完）：以服务端为准。
     */
    internal fun reconcile(formKey: String, sent: SurveyRecord.Status, server: SurveyRecord.Status?) {
        store.update { s ->
            val r = s.surveys[formKey] ?: return@update s
            val next = if (server != null && server.isFinal && !r.status.isFinal) {
                r.copy(status = server, syncedStatus = server, draft = null)
            } else r.copy(syncedStatus = sent)
            s.copy(surveys = s.surveys + (formKey to next))
        }
    }

    internal fun markRejected(formKey: String, reason: String) {
        store.update { s ->
            val r = s.surveys[formKey] ?: return@update s
            s.copy(surveys = s.surveys + (formKey to r.copy(rejectedReason = reason)))
        }
    }

    /** 首页那条提示被用户关掉。问卷本身仍可从设置进入 */
    fun dismissBanner() { store.update { it.copy(surveyBannerDismissed = true) } }

    /** 退出研究时清空全部问卷状态与计数 */
    internal fun reset() {
        store.update {
            it.copy(surveys = emptyMap(), qualifyingCount = 0, countedAttemptIDs = emptyList(),
                    postInvitationDue = false, surveyBannerDismissed = false)
        }
    }

    companion object {
        const val BACKGROUND_KEY = "background_v1"
        const val PRE_KEY = "tone_needs_v1"
        const val POST_KEY = "usability_short_v1"

        /** 全部有答 = complete；有题未答或跳过 = partial；一题都没答 = declined */
        fun status(answers: List<SurveyAnswer>): SurveyRecord.Status {
            val any = answers.any { it.state == SurveyAnswer.State.ANSWERED }
            val all = answers.isNotEmpty() && answers.all { it.state == SurveyAnswer.State.ANSWERED }
            return if (!any) SurveyRecord.Status.DECLINED
                   else if (all) SurveyRecord.Status.COMPLETE else SurveyRecord.Status.PARTIAL
        }

        /**
         * 问卷的时间定位（字典 §10）。**只看发生时间**：前置问卷在首次练习开始之前完成的是练习前调查；
         * 之后才完成的是 late_pre。何时上传、何时到达服务端都不改变这个分类。
         */
        fun timingClass(formKey: String, completedAt: Long, state: ResearchState): String = when (formKey) {
            BACKGROUND_KEY -> "background"
            POST_KEY -> "after_practice"
            else -> {
                val first = state.firstPracticeStartedAt
                if (first != null && first <= completedAt) "late_pre" else "before_first_attempt"
            }
        }

        /** 可以继续填写的问卷（已邀请或稍后填写）。背景表不在此列——它属于纳入流程 */
        fun resumable(state: ResearchState): List<SurveyRecord> =
            listOf(PRE_KEY, POST_KEY).mapNotNull { state.surveys[it] }.filter { it.isResumable }

        /** 有待上传变更的问卷，背景表排最前（它是服务端判定资格的依据） */
        fun recordsNeedingUpload(state: ResearchState): List<SurveyRecord> =
            listOf(BACKGROUND_KEY, PRE_KEY, POST_KEY).mapNotNull { state.surveys[it] }
                .filter { !it.isSynced && it.rejectedReason == null }
    }
}

/**
 * 学习者看到的问卷状态。**服务端确认后才是「已提交」**——只存在本机的，如实说
 * 「已保存，等待联网提交」（CLAUDE.md 禁令 21）。
 */
enum class SurveyDisplayStatus(val localizationKey: String) {
    INVITED("survey_status_invited"), DEFERRED("survey_status_deferred"), DECLINED("survey_status_declined"),
    SAVED_WAITING_FOR_NETWORK("survey_status_saved_pending"), SUBMITTED("survey_status_submitted"),
    NOT_ACCEPTED("survey_status_not_accepted");

    companion object {
        fun of(r: SurveyRecord): SurveyDisplayStatus = when {
            r.rejectedReason != null -> NOT_ACCEPTED
            r.status == SurveyRecord.Status.INVITED -> INVITED
            r.status == SurveyRecord.Status.DEFERRED -> DEFERRED
            r.status == SurveyRecord.Status.DECLINED -> DECLINED
            else -> if (r.isSynced) SUBMITTED else SAVED_WAITING_FOR_NETWORK
        }
    }
}
