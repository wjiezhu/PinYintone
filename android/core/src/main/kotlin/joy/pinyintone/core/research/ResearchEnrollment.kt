package joy.pinyintone.core.research

import joy.pinyintone.core.json.bool
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str
import joy.pinyintone.core.research.ResearchState.Participation as P
import java.util.UUID

/**
 * 参加与退出研究的状态迁移（需求 R01 / R02 / R08）。对应 Swift `ResearchEnrollment.swift` 与
 * `ResearchConsent.swift` 的状态迁移部分。
 *
 * 顺序不可调换：
 * 1. **先有业务账号**。没有账号就不进入研究流程。
 * 2. **同意**。只记在本机，状态是「已同意待纳入」，**不等于已参加**（禁令 20）。
 * 3. **背景表**，端侧判资格。不符合或关键题没答的人到此为止：不纳入、不上传任何东西，
 *    背景答案当场清掉，照常使用 App。
 * 4. **服务端纳入确认**。成功后才是「已参与」，才开始产生研究日志。失败（断网、超时）不回滚同意、
 *    不丢背景答案，可以重试，也可以先去练习。
 * 5. **背景表可靠提交**，走问卷上传队列。6. **首次练习前问卷邀请**。
 */
class ResearchEnrollment internal constructor(
    private val store: ResearchStore,
    private val config: ResearchConfig,
    private val transport: ResearchTransport,
    private val surveys: SurveyCenter,
    private val env: ResearchEnvironment,
    private val clock: () -> Long,
    private val uiLanguage: () -> String,
    /** 写进 `internalUserID` 的业务账号键（设备档案编号）；未登录为 null */
    private val deviceID: () -> String?,
    /** 账号可能只建在了本机（登录后离线）。纳入要求服务端有这个账号，先补送一次；失败不抛 */
    private val ensureAccountRegistered: () -> Unit,
    private val clearQueues: () -> Unit,
    private val scheduleFlush: () -> Unit,
) {
    sealed class EnrollError : Exception() {
        /** 当前不开放参加（没有匹配的配置、不在采集窗口内） */
        object NotOpen : EnrollError()
        object NoAccount : EnrollError()
        /** 流程状态不对（没同意、没有待提交的背景表） */
        object NotReady : EnrollError()
        /** 网络问题，可重试 */
        object Network : EnrollError()
        /** 服务端明确不接受（已退出过、窗口已关等），重试无用 */
        data class Refused(val reason: String) : EnrollError()
    }

    // ---------- 同意 ----------

    /** 现在应当给用户看的同意文本版本：配置下发的版本（本构建携带才算） */
    val consentTextVersion: String get() =
        config.available?.consentVersion?.takeIf { it in ResearchConsentText.SUPPORTED_VERSIONS }
            ?: ResearchConsentText.FIELD_SESSION

    /** 用户主动同意。记录其**实际看到**的文本版本与 App 内界面语言（不是系统区域） */
    fun grantConsent(shownVersion: String) {
        store.update {
            it.copy(participation = P.CONSENTED_PENDING, roundStudyID = config.available?.studyID,
                    consentVersion = shownVersion, consentLanguage = uiLanguage(), consentAt = clock(),
                    eligibility = null, pendingBackground = null)
        }
    }

    /** 明确拒绝。本地记住即可，**不创建研究参与者**。之后不自动再问 */
    fun declineConsent() {
        store.update {
            it.copy(participation = P.DECLINED, roundStudyID = config.available?.studyID,
                    consentVersion = null, consentLanguage = null, consentAt = null, eligibility = null,
                    pendingBackground = null, backgroundDraft = null, backgroundStartedAt = null,
                    backgroundLanguage = null, surveys = it.surveys - SurveyCenter.BACKGROUND_KEY)
        }
    }

    /**
     * 重新开始参加流程。只用于「关键题当时没答、所以没法判定」的人主动回来重填——
     * 已明确判为不符合的不走这里。
     */
    fun restart() {
        store.update {
            if (it.participation != P.INELIGIBLE || it.eligibility != "pending") it
            else it.copy(participation = P.NOT_ASKED, eligibility = null, consentVersion = null,
                         consentLanguage = null, consentAt = null)
        }
    }

    // ---------- 入口是否可见 ----------

    /** 研究入口此刻是否应当对这位用户可见：已登录、有匹配且在窗口内的配置、状态允许邀请 */
    fun canJoinNow(now: Long = clock()): Boolean =
        store.accountKey != null && config.isOpen(now) && canOfferInvitation(store.state)

    /** 登录后要不要弹参加研究的说明。只问一次；调用后清掉标记，之后入口在首页与设置里 */
    fun consumeSignupConsent(): Boolean {
        val s = store.state
        if (!s.signupConsentDue || s.participation != P.NOT_ASKED || !canJoinNow()) return false
        store.update { it.copy(signupConsentDue = false) }
        return true
    }

    /** 是否处在「已判合格、等待纳入成功」的状态（界面据此显示重试入口） */
    val isAwaitingEnrollment: Boolean get() = store.state.let {
        it.participation == P.CONSENTED_PENDING &&
            it.eligibilityOutcome == ResearchEligibility.Outcome.Eligible && it.pendingBackground != null
    }

    // ---------- 背景表与纳入 ----------

    /**
     * 背景表答完。端侧判资格；合格则去服务端纳入。**阻塞**（有网络请求）。
     * @return 资格判定结果。`Eligible` 表示已成功纳入。
     * @throws EnrollError 仅在**已判合格但纳入没成功**时抛。此时答卷已保存，可调 [retryEnrollment]。
     */
    fun submitBackground(outcome: SurveyOutcome): ResearchEligibility.Outcome {
        if (store.state.participation != P.CONSENTED_PENDING) throw EnrollError.NotReady
        val spec = config.available?.eligibilitySpec ?: throw EnrollError.NotOpen
        val eligibility = ResearchEligibility.evaluate(spec, outcome, consentGranted = true)

        if (eligibility != ResearchEligibility.Outcome.Eligible) {
            // 不符合条件，或关键题没答所以无法判定：不纳入，不猜。
            // 背景答案只在端侧用于这一次判定，用完即清，不进研究库。
            store.update {
                it.copy(participation = P.INELIGIBLE, eligibility = eligibility.storageValue,
                        pendingBackground = null, backgroundDraft = null, backgroundStartedAt = null,
                        backgroundLanguage = null, surveys = it.surveys - SurveyCenter.BACKGROUND_KEY)
            }
            return eligibility
        }
        // 合格：先把答卷连同原始时间存下来，再去纳入。纳入失败也不会丢。
        store.update { it.copy(eligibility = eligibility.storageValue, pendingBackground = outcome) }
        enroll()
        return ResearchEligibility.Outcome.Eligible
    }

    /** 纳入请求之前失败过，现在重试。服务端幂等：重试不会多出一位参与者。**阻塞** */
    fun retryEnrollment() {
        if (!isAwaitingEnrollment) throw EnrollError.NotReady
        enroll()
    }

    private fun enroll() {
        val account = store.accountKey ?: throw EnrollError.NoAccount
        val device = deviceID() ?: throw EnrollError.NoAccount
        val manifest = config.available?.takeIf { config.isOpen() } ?: throw EnrollError.NotOpen
        val s = store.state
        val outcome = s.pendingBackground ?: throw EnrollError.NotReady
        val consentAt = s.consentAt ?: throw EnrollError.NotReady
        val language = s.consentLanguage ?: throw EnrollError.NotReady

        runCatching { ensureAccountRegistered() }

        val response = try {
            transport.request("POST", "research/enroll", body = mapOf(
                "internalUserID" to device,
                "manifestID" to manifest.manifestID,
                "consentVersion" to (s.consentVersion ?: consentTextVersion),
                "consentLanguage" to language,
                "consentOccurredAt" to isoTime(consentAt),
                "eligibilityStatus" to "eligible",
                "eligibilityVersion" to manifest.eligibilityVersion,
                // 本工程未实现旧库查询：如实报 unknown，不写成 new
                "priorUseStatus" to PriorUse.UNKNOWN.status,
                "priorUseEvidence" to PriorUse.UNKNOWN.evidence,
                "isTest" to (env.isTestClient || manifest.isTest),
                // 安装包直接分发，不经应用商店（旧后端不认识这个字段，会忽略）
                "distributionChannel" to "direct_apk",
            )).obj()
        } catch (e: ResearchApiException) {
            throw if (e.isRetryable) EnrollError.Network else EnrollError.Refused(e.reasonCode ?: "refused")
        } catch (e: RuntimeException) {
            throw EnrollError.Network
        }
        val participantID = response["participantID"].str() ?: throw EnrollError.Network
        val studyID = response["studyID"].str() ?: manifest.studyID
        // 等待期间换了账号：这个研究编号不属于现在登录的人，丢弃
        if (store.accountKey != account) throw EnrollError.NoAccount

        val now = clock()
        store.update {
            it.copy(
                participation = P.ENROLLED, participantID = participantID, manifestID = manifest.manifestID,
                studyID = studyID, windowStart = manifest.collectionStartAt, windowEnd = manifest.collectionEndAt,
                postTriggerCount = manifest.postTriggerCount, roundStudyID = studyID,
                // 背景表进入可靠上传队列，带着**作答时**的时间与语言
                surveys = it.surveys + (SurveyCenter.BACKGROUND_KEY to SurveyRecord(
                    instanceID = UUID.randomUUID().toString(), formKey = outcome.formKey,
                    formVersion = outcome.formVersion, translationVersion = outcome.translationVersion,
                    language = outcome.language,
                    invitedAt = outcome.startedAt ?: outcome.submittedAt ?: now,
                    qualifyingAttemptsAtInvite = 0, status = SurveyCenter.status(outcome.answers),
                    startedAt = outcome.startedAt, submittedAt = outcome.submittedAt ?: now,
                    timingClass = "background", answers = outcome.answers)),
                pendingBackground = null,
            )
        }
        // 首次练习前问卷：纳入成功即邀请（一次）。此前是否已经练过，由提交时的时间定位如实反映（late_pre）
        surveys.invite(SurveyCenter.PRE_KEY)
        scheduleFlush()
        @Suppress("UNUSED_VARIABLE") val alreadyEnrolled = response["alreadyEnrolled"].bool()
    }

    // ---------- 退出 ----------

    /**
     * 退出研究。**立即**在端侧停止采集并清空全部待传研究内容，不等服务端。只留下一条最小的退出指令：
     * 联网后先同步它，之后不再上传任何东西。退出 ≠ 删除账号：业务学习记录照常保留。
     */
    fun withdraw() {
        val s = store.state
        val pending = s.participantID?.let {
            ResearchState.PendingWithdrawal(it, s.consentVersion ?: consentTextVersion, uiLanguage(), clock())
        }
        stopLocally(P.WITHDRAWN)
        store.update { it.copy(pendingWithdrawal = pending) }
        scheduleFlush()
    }

    /** 端侧停止采集并清空研究内容。[withdraw] 与「服务端已停收」两条路径共用 */
    internal fun stopLocally(participation: ResearchState.Participation) {
        clearQueues()
        surveys.reset()
        store.update {
            it.copy(participation = participation, participantID = null, manifestID = null, studyID = null,
                    windowStart = null, windowEnd = null, pendingBackground = null, backgroundDraft = null,
                    backgroundStartedAt = null, backgroundLanguage = null,
                    eligibility = if (participation == P.INELIGIBLE) "excluded:other" else null)
        }
    }

    companion object {
        /** 是否可以向用户展示研究邀请。已参与、已退出、已判不符合者不再邀请 */
        fun canOfferInvitation(state: ResearchState): Boolean = when (state.participation) {
            ResearchState.Participation.NOT_ASKED, ResearchState.Participation.DECLINED,
            ResearchState.Participation.CONSENTED_PENDING -> true
            else -> false
        }
    }
}
