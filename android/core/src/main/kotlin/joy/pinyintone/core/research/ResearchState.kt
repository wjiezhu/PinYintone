package joy.pinyintone.core.research

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.bool
import joy.pinyintone.core.json.i
import joy.pinyintone.core.json.long
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str
import joy.pinyintone.core.json.strings
import joy.pinyintone.core.json.toJson

/**
 * 一个账号在本机的全部研究状态（需求 R02 / R05 / R08）。对应 Swift `ResearchState.swift`。
 *
 * 整份状态**按账号保存**：换账号时研究身份、同意、问卷草稿、计数都不带过去（CLAUDE.md 禁令 22）。
 * 时间一律是毫秒时间戳（UTC）；上报时转 ISO8601。
 */
data class ResearchState(
    val participation: Participation = Participation.NOT_ASKED,

    // 同意（用户**实际看到**的版本与界面语言，随纳入上报）
    val consentVersion: String? = null,
    val consentLanguage: String? = null,
    val consentAt: Long? = null,

    /** eligible / pending / excluded:<原因>。持久化——只放内存的话重启后已纳入的人不再产生研究数据 */
    val eligibility: String? = null,

    // 研究身份（服务端发回，本机只缓存）
    val participantID: String? = null,
    val manifestID: String? = null,
    val studyID: String? = null,
    /** 纳入所用配置的采集窗口快照。离线时据此判断是否仍在采集期内 */
    val windowStart: Long? = null,
    val windowEnd: Long? = null,

    /** 已同意、已判合格、但纳入请求还没成功时暂存的背景答卷。**只存在本机** */
    val pendingBackground: SurveyOutcome? = null,
    /** 背景表作答中的草稿（纳入之前，背景表还不是研究库里的问卷实例） */
    val backgroundDraft: SurveyDraft? = null,
    val backgroundStartedAt: Long? = null,
    val backgroundLanguage: String? = null,

    /** 离线退出时留下的最小指令。联网后**先**同步它，之后不再上传任何研究内容 */
    val pendingWithdrawal: PendingWithdrawal? = null,

    /** 按 formKey 保存的问卷实例。每份问卷只有一个实例，从邀请到提交始终是它 */
    val surveys: Map<String, SurveyRecord> = emptyMap(),
    /** 累计合格练习次数与已计入的尝试编号（按 attempt_id 去重） */
    val qualifyingCount: Int = 0,
    val countedAttemptIDs: List<String> = emptyList(),
    /** 新版中首次开始练习的时间：前置问卷是「练习前」还是 late_pre，以完成时间相对它的先后为准 */
    val firstPracticeStartedAt: Long? = null,
    val surveyBannerDismissed: Boolean = false,
    /** 已达到使用后问卷的邀请条件，但还没展示给用户（等他结束当前反馈再邀请） */
    val postInvitationDue: Boolean = false,
    val postTriggerCount: Int? = null,

    /** 这份参与状态属于哪一轮研究（study_id） */
    val roundStudyID: String? = null,
    /** 刚登录、还没弹过参加研究的说明。弹一次就清掉；关掉不算同意 */
    val signupConsentDue: Boolean = false,
) {
    /** 参与状态。本地同意**不等于**已参加——服务端确认纳入之前不产生任何研究日志（禁令 20） */
    enum class Participation(val raw: String) {
        NOT_ASKED("notAsked"),
        DECLINED("declined"),
        /** 已同意，但尚未纳入：背景表没答完，或纳入请求还没成功 */
        CONSENTED_PENDING("consentedPending"),
        /** 已同意，但端侧判定不符合条件或无法判定 */
        INELIGIBLE("ineligible"),
        /** 服务端已确认纳入 */
        ENROLLED("enrolled"),
        WITHDRAWN("withdrawn");

        companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: NOT_ASKED }
    }

    data class PendingWithdrawal(
        val participantID: String, val consentVersion: String, val language: String, val occurredAt: Long,
    )

    val eligibilityOutcome: ResearchEligibility.Outcome get() = ResearchEligibility.Outcome.fromStorage(eligibility)

    val window: ResearchGate.CollectionWindow? get() {
        val s = windowStart ?: return null
        val e = windowEnd ?: return null
        return ResearchGate.CollectionWindow(s, e)
    }

    /** 是否持有可用于上传的研究身份 */
    val hasIdentity: Boolean get() = participantID != null && manifestID != null

    /** 背景表是否已被**服务端确认**收到。未确认前尝试与事件先留在本机 */
    val backgroundAcked: Boolean get() = surveys[SurveyCenter.BACKGROUND_KEY]?.isSynced == true

    // ---------- 落盘 ----------

    fun toJsonString(): String = toJson(mapOf(
        "participation" to participation.raw,
        "consentVersion" to consentVersion, "consentLanguage" to consentLanguage, "consentAt" to consentAt,
        "eligibility" to eligibility,
        "participantID" to participantID, "manifestID" to manifestID, "studyID" to studyID,
        "windowStart" to windowStart, "windowEnd" to windowEnd,
        "pendingBackground" to pendingBackground?.toMap(),
        "backgroundDraft" to backgroundDraft?.toMap(),
        "backgroundStartedAt" to backgroundStartedAt, "backgroundLanguage" to backgroundLanguage,
        "pendingWithdrawal" to pendingWithdrawal?.let {
            mapOf("participantID" to it.participantID, "consentVersion" to it.consentVersion,
                  "language" to it.language, "occurredAt" to it.occurredAt)
        },
        "surveys" to surveys.mapValues { it.value.toMap() },
        "qualifyingCount" to qualifyingCount, "countedAttemptIDs" to countedAttemptIDs,
        "firstPracticeStartedAt" to firstPracticeStartedAt,
        "surveyBannerDismissed" to surveyBannerDismissed, "postInvitationDue" to postInvitationDue,
        "postTriggerCount" to postTriggerCount, "roundStudyID" to roundStudyID,
        "signupConsentDue" to signupConsentDue,
    ))

    companion object {
        fun fromJsonString(text: String): ResearchState? = runCatching {
            val o = Json.parse(text).obj()
            ResearchState(
                participation = Participation.of(o["participation"].str()),
                consentVersion = o["consentVersion"].str(), consentLanguage = o["consentLanguage"].str(),
                consentAt = o["consentAt"]?.long(),
                eligibility = o["eligibility"].str(),
                participantID = o["participantID"].str(), manifestID = o["manifestID"].str(),
                studyID = o["studyID"].str(),
                windowStart = o["windowStart"]?.long(), windowEnd = o["windowEnd"]?.long(),
                pendingBackground = o["pendingBackground"]?.let { SurveyOutcome.fromMap(it.obj()) },
                backgroundDraft = o["backgroundDraft"]?.let { SurveyDraft.fromMap(it.obj()) },
                backgroundStartedAt = o["backgroundStartedAt"]?.long(),
                backgroundLanguage = o["backgroundLanguage"].str(),
                pendingWithdrawal = o["pendingWithdrawal"]?.obj()?.let {
                    PendingWithdrawal(it["participantID"].str()!!, it["consentVersion"].str()!!,
                                      it["language"].str()!!, it["occurredAt"].long())
                },
                surveys = (o["surveys"]?.obj() ?: emptyMap()).mapValues { SurveyRecord.fromMap(it.value.obj()) },
                qualifyingCount = o["qualifyingCount"]?.i() ?: 0,
                countedAttemptIDs = o["countedAttemptIDs"].strings(),
                firstPracticeStartedAt = o["firstPracticeStartedAt"]?.long(),
                surveyBannerDismissed = o["surveyBannerDismissed"].bool() ?: false,
                postInvitationDue = o["postInvitationDue"].bool() ?: false,
                postTriggerCount = o["postTriggerCount"]?.i(),
                roundStudyID = o["roundStudyID"].str(),
                signupConsentDue = o["signupConsentDue"].bool() ?: false,
            )
        }.getOrNull()
    }
}

/**
 * 一份问卷实例在本机的状态。邀请发生时就把快照定下来——邀请时间、当时的合格次数、当时的界面语言、
 * 表单与译文版本——之后重试上传**不得**用上传时的当前值替代（需求 R05 末）。
 */
data class SurveyRecord(
    /** 稳定的实例编号，也是上传的幂等键。从邀请到最终提交始终不变 */
    val instanceID: String,
    val formKey: String,
    val formVersion: String,
    val translationVersion: String,
    /** 邀请时用户实际看到的界面语言。恢复草稿时仍用它显示 */
    val language: String,
    val invitedAt: Long,
    val qualifyingAttemptsAtInvite: Int,
    val status: Status,
    val startedAt: Long? = null,
    val submittedAt: Long? = null,
    /** 最终提交时按**发生时间**定下的时间定位；提交前为 null */
    val timingClass: String? = null,
    /** 最终答案。上传成功前一直留在本机 */
    val answers: List<SurveyAnswer> = emptyList(),
    val draft: SurveyDraft? = null,
    /** 服务端已确认到哪个状态。与 [status] 不同即表示还有待上传的变更 */
    val syncedStatus: Status? = null,
    /** 服务端明确拒收（例如窗口已关闭）。不再重试，也不显示为「已提交」 */
    val rejectedReason: String? = null,
) {
    enum class Status(val raw: String) {
        INVITED("invited"), DEFERRED("deferred"), DECLINED("declined"), PARTIAL("partial"), COMPLETE("complete");

        /** 用户已主动结束这份问卷。之后不再邀请、不再修改 */
        val isFinal: Boolean get() = this == DECLINED || this == PARTIAL || this == COMPLETE
        val isSubmitted: Boolean get() = this == PARTIAL || this == COMPLETE

        companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } }
    }

    val isSynced: Boolean get() = syncedStatus == status
    /** 还能继续填：已邀请或稍后填写，且未被服务端拒收 */
    val isResumable: Boolean get() = !status.isFinal && rejectedReason == null

    fun toMap(): Map<String, Any?> = mapOf(
        "instanceID" to instanceID, "formKey" to formKey, "formVersion" to formVersion,
        "translationVersion" to translationVersion, "language" to language, "invitedAt" to invitedAt,
        "qualifyingAttemptsAtInvite" to qualifyingAttemptsAtInvite, "status" to status.raw,
        "startedAt" to startedAt, "submittedAt" to submittedAt, "timingClass" to timingClass,
        "answers" to answers.map { it.toMap() }, "draft" to draft?.toMap(),
        "syncedStatus" to syncedStatus?.raw, "rejectedReason" to rejectedReason,
    )

    companion object {
        fun fromMap(o: Map<String, Any?>) = SurveyRecord(
            instanceID = o["instanceID"].str()!!, formKey = o["formKey"].str()!!,
            formVersion = o["formVersion"].str()!!, translationVersion = o["translationVersion"].str()!!,
            language = o["language"].str()!!, invitedAt = o["invitedAt"].long(),
            qualifyingAttemptsAtInvite = o["qualifyingAttemptsAtInvite"]?.i() ?: 0,
            status = Status.of(o["status"].str()) ?: Status.INVITED,
            startedAt = o["startedAt"]?.long(), submittedAt = o["submittedAt"]?.long(),
            timingClass = o["timingClass"].str(),
            answers = (o["answers"] as? List<*>).orEmpty().map { SurveyAnswer.fromMap(it.obj()) },
            draft = o["draft"]?.let { SurveyDraft.fromMap(it.obj()) },
            syncedStatus = Status.of(o["syncedStatus"].str()), rejectedReason = o["rejectedReason"].str(),
        )
    }
}

/** 问卷作答草稿 */
data class SurveyDraft(
    val index: Int = 0,
    val selections: Map<String, List<String>> = emptyMap(),
    val texts: Map<String, String> = emptyMap(),
    val skipped: List<String> = emptyList(),
    val answeredAt: Map<String, Long> = emptyMap(),
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "index" to index, "selections" to selections, "texts" to texts, "skipped" to skipped,
        "answeredAt" to answeredAt,
    )

    companion object {
        fun fromMap(o: Map<String, Any?>) = SurveyDraft(
            index = o["index"]?.i() ?: 0,
            selections = (o["selections"]?.obj() ?: emptyMap()).mapValues { it.value.strings() },
            texts = (o["texts"]?.obj() ?: emptyMap()).mapValues { it.value as String },
            skipped = o["skipped"].strings(),
            answeredAt = (o["answeredAt"]?.obj() ?: emptyMap()).mapValues { it.value.long() },
        )
    }
}

/**
 * 一题的作答。三种状态必须区分（字典 §11）：answered / skipped / not_answered。
 * 不能用空值推断「没有问题」——跳过与「没遇到问题」是不同的意思。
 */
data class SurveyAnswer(
    val questionID: String,
    val state: State,
    /** 已回答的选项码；未答为 null。**禁止存显示标签代替选项码** */
    val optionCodes: List<String>?,
    val textValue: String?,
    val answeredAt: Long?,
) {
    enum class State(val raw: String) {
        ANSWERED("answered"), SKIPPED("skipped"), NOT_ANSWERED("not_answered");
        companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: NOT_ANSWERED }
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "questionID" to questionID, "state" to state.raw, "optionCodes" to optionCodes,
        "textValue" to textValue, "answeredAt" to answeredAt,
    )

    companion object {
        fun fromMap(o: Map<String, Any?>) = SurveyAnswer(
            questionID = o["questionID"].str()!!, state = State.of(o["state"].str()),
            optionCodes = (o["optionCodes"] as? List<*>)?.map { it as String },
            textValue = o["textValue"].str(), answeredAt = o["answeredAt"]?.long(),
        )
    }
}

/** 一份问卷的作答结果。对应 Swift `SurveyOutcome` */
data class SurveyOutcome(
    val formKey: String,
    val formVersion: String,
    val translationVersion: String,
    val language: String,
    val answers: List<SurveyAnswer>,
    /** 完全不填 = declined；有部分未答 = partial；全部有答 = complete */
    val status: String,
    val startedAt: Long?,
    val submittedAt: Long?,
) {
    private fun codes(qid: String): List<String>? =
        answers.firstOrNull { it.questionID == qid && it.state == SurveyAnswer.State.ANSWERED }?.optionCodes

    /** B01。`prefer_not` 与跳过都返回 null——**不猜测**，资格判定会落到 pending */
    val isAdult: Boolean? get() = when (codes("B01")?.firstOrNull()) {
        "adult" -> true
        "minor" -> false
        else -> null
    }

    /** B02。ISO 3166-1 alpha-2；prefer_not 视为未提供 */
    val nationalities: Set<String>? get() {
        val c = codes("B02") ?: return null
        if (c.contains("prefer_not") || c.isEmpty()) return null
        return c.toSet()
    }

    /** B03，自报课程阶段，**不等同于考试水平** */
    val courseStage: String? get() = codes("B03")?.firstOrNull()

    fun toMap(): Map<String, Any?> = mapOf(
        "formKey" to formKey, "formVersion" to formVersion, "translationVersion" to translationVersion,
        "language" to language, "answers" to answers.map { it.toMap() }, "status" to status,
        "startedAt" to startedAt, "submittedAt" to submittedAt,
    )

    companion object {
        fun fromMap(o: Map<String, Any?>) = SurveyOutcome(
            formKey = o["formKey"].str()!!, formVersion = o["formVersion"].str()!!,
            translationVersion = o["translationVersion"].str()!!, language = o["language"].str()!!,
            answers = (o["answers"] as? List<*>).orEmpty().map { SurveyAnswer.fromMap(it.obj()) },
            status = o["status"].str() ?: "partial",
            startedAt = o["startedAt"]?.long(), submittedAt = o["submittedAt"]?.long(),
        )
    }
}
