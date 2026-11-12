package joy.pinyintone.core.research

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.bool
import joy.pinyintone.core.json.i
import joy.pinyintone.core.json.long
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str
import joy.pinyintone.core.json.toJson

/** 构建与测试账户识别（需求 §7：测试数据必须 is_test=true，正式导出默认排除） */
data class ResearchEnvironment(
    val appVersion: String,
    val buildNumber: String,
    /** 调试构建一律是测试数据；正式包为 false */
    val isTestClient: Boolean,
)

/** 本构建实际携带的研究材料（与 iOS 共用同一份文件，构建时复制进 assets） */
class ResearchMaterials(
    val forms: Map<String, SurveyForm>,
    val uiStrings: SurveyUIStrings,
    val lexicon: ResearchLexicon,
)

/**
 * 知情同意文本的版本。**文案有任何改动都必须换新版本号**，并重新冻结研究配置。
 * 文字本身在两端共用的 Localizable.strings 里（`consent_*`）。
 *
 * Android 这一阶段只携带 `consent-1.1`（不上传录音）。写明上传录音的 `consent-2.0` **不支持**：
 * Android 没有录音上传，拿着「会上传录音」的同意书去采集，同意内容与实际行为就对不上。
 */
object ResearchConsentText {
    const val FIELD_SESSION = "consent-1.1"

    /** 参与者可以联系的微信号（汉语问题、学习资料），与 iOS `ResearchConsent.wechatID` 相同 */
    const val WECHAT_ID = "herecomes_zhuozhuo"
    val SUPPORTED_VERSIONS = setOf(FIELD_SESSION)

    /** 依次显示的段落（标题键, 正文键），与 iOS `ResearchConsent.Text.sections` 相同 */
    val SECTIONS = listOf(
        "consent_purpose_title" to "consent_purpose_body",
        "consent_data_title" to "consent_data_body",
        "consent_use_title" to "consent_use_body",
        "consent_benefit_title" to "consent_benefit_body",
        "consent_withdraw_title" to "consent_withdraw_body",
    )
}

/**
 * 研究配置的本地缓存与**兼容性自检**（需求 R03）。对应 Swift `ResearchConfig.swift`。
 *
 * `manifestID` 由服务端下发，客户端不硬编码。取不到配置、配置过期、或配置绑定的材料与本机实际携带的
 * 不一致时，研究路径**关闭**——不邀请、不纳入。普通练习完全不受影响，学习者也看不到任何配置层面的报错。
 */
class ResearchConfig internal constructor(
    private val storage: ResearchStorage,
    private val store: ResearchStore,
    private val transport: ResearchTransport,
    private val materials: ResearchMaterials,
    private val env: ResearchEnvironment,
    private val clock: () -> Long,
    private val pendingUploadsEmpty: () -> Boolean,
) {
    data class Manifest(
        val manifestID: String,
        val studyID: String,
        val collectionStartAt: Long,
        val collectionEndAt: Long,
        val postTriggerCount: Int,
        val consentVersion: String,
        val isTest: Boolean,
        val eligibilityVersion: String,
        /** 纳入规则正文：服务端下发的优先，没有下发时按版本号取本构建认识的那一份 */
        val eligibilitySpec: ResearchEligibility.Spec,
    ) {
        val window: ResearchGate.CollectionWindow get() = ResearchGate.CollectionWindow(collectionStartAt, collectionEndAt)

        fun toJsonString(): String = toJson(mapOf(
            "manifestID" to manifestID, "studyID" to studyID, "collectionStartAt" to collectionStartAt,
            "collectionEndAt" to collectionEndAt, "postTriggerCount" to postTriggerCount,
            "consentVersion" to consentVersion, "isTest" to isTest, "eligibilityVersion" to eligibilityVersion,
            "eligibilitySpec" to mapOf(
                "adult_required" to eligibilitySpec.adultRequired,
                "nationality_any" to eligibilitySpec.nationalityAny.sorted(),
                "course_stage_any" to eligibilitySpec.courseStageAny.sorted()),
        ))

        companion object {
            fun fromJsonString(text: String): Manifest? = runCatching {
                val o = Json.parse(text).obj()
                Manifest(o["manifestID"].str()!!, o["studyID"].str()!!, o["collectionStartAt"].long(),
                         o["collectionEndAt"].long(), o["postTriggerCount"]?.i() ?: 5,
                         o["consentVersion"].str()!!, o["isTest"].bool() ?: false,
                         o["eligibilityVersion"].str()!!,
                         ResearchEligibility.Spec.fromMap(o["eligibilitySpec"].obj())!!)
            }.getOrNull()
        }
    }

    /** 可用于**新纳入**的配置。null = 当前不开放参加研究 */
    @Volatile var available: Manifest? =
        storage.read(GLOBAL_DOMAIN, KEY_MANIFEST)?.let(Manifest::fromJsonString)
            ?.takeIf { clock() < it.collectionEndAt }
        private set

    /** 最近一次刷新为什么没拿到可用配置（诊断用，不给学习者看） */
    @Volatile var lastProblem: String? = null
        private set

    /** 使用后问卷的触发次数。配置不可用时用研究者已确认的默认值 5 */
    val postTriggerCount: Int get() = available?.postTriggerCount ?: 5

    /** 当前是否开放参加研究：有与本机匹配的配置，且此刻在其采集窗口内 */
    fun isOpen(now: Long = clock()): Boolean = available?.window?.contains(now) == true

    /**
     * 联网刷新。**阻塞**。
     * - 服务端明确回答「没有匹配的配置」（404）：清掉缓存，研究路径关闭。
     * - 网络失败：保留缓存（过期的缓存仍会被 [isOpen] 按时间挡住）。
     * - 下发的配置与本机材料不匹配，或解不出来：视同没有配置。
     */
    fun refresh() {
        val raw = try {
            transport.request("GET", "research/manifest/active", mapOf(
                "appVersion" to env.appVersion, "build" to env.buildNumber,
                "test" to env.isTestClient.toString()))
        } catch (e: ResearchApiException) {
            if (e.status == 404) { lastProblem = "no_manifest"; set(null) }
            else if (!e.isRetryable) { lastProblem = "http_${e.status}"; set(null) }
            else lastProblem = "network"
            return
        }
        val parsed = runCatching { parse(raw.obj()) }.getOrNull()
        if (parsed == null) { lastProblem = "undecodable"; set(null); return }
        val (manifest, reason) = parsed
        if (manifest == null) { lastProblem = reason; set(null); return }
        lastProblem = null
        set(manifest)
        rollOverToNewStudyIfNeeded(manifest.studyID)
        syncEnrolledWindow(manifest)
    }

    /** 解析并自检。返回 (可用配置, null) 或 (null, 不一致的原因) */
    internal fun parse(o: Map<String, Any?>): Pair<Manifest?, String?> {
        val start = parseIsoTime(o["collectionStartAt"].str()!!)
        val end = parseIsoTime(o["collectionEndAt"].str()!!)
        val consent = o["consentVersion"].str()!!
        val isTest = o["isTest"].bool() ?: false
        val eligibilityVersion = o["eligibilityVersion"].str()
        // 规则正文以配置下发的为准；旧后端只给版本号时，按版本号取本构建认识的那一份
        val spec = ResearchEligibility.Spec.fromMap(o["eligibilitySpec"] as? Map<String, Any?>)
            ?: eligibilityVersion?.let { ResearchEligibility.KNOWN_SPECS[it] }

        val reason: String? = when {
            end <= start -> "window"
            consent !in ResearchConsentText.SUPPORTED_VERSIONS -> "consent_version"
            // Android 不上传录音：收录音的配置不是为它准备的
            o["audioUpload"].bool() == true -> "audio_upload_unsupported"
            eligibilityVersion == null || spec == null -> "eligibility_version"
            o["lexiconVersion"].str().let { it != null && it != materials.lexicon.lexiconVersion } -> "lexicon_version"
            o["appVersion"].str().let { it != null && it != env.appVersion } -> "app_version"
            isTest && !env.isTestClient -> "test_manifest"
            else -> surveyFormMismatch(o["surveyForms"] as? Map<*, *>)
        }
        if (reason != null) return null to reason
        return Manifest(
            manifestID = o["manifestID"].str()!!, studyID = o["studyID"].str()!!,
            collectionStartAt = start, collectionEndAt = end,
            postTriggerCount = o["postTriggerCount"]?.i() ?: 5, consentVersion = consent, isTest = isTest,
            eligibilityVersion = eligibilityVersion!!, eligibilitySpec = spec!!,
        ) to null
    }

    private fun surveyFormMismatch(bound: Map<*, *>?): String? {
        bound ?: return null
        for (key in SurveyForm.FORM_KEYS) {
            val spec = bound[key] as? Map<*, *>
            val form = materials.forms[key]
            if (spec == null || form == null || spec["form_version"] != form.formVersion ||
                spec["translation_version"] != form.translationVersion) return "survey_form:$key"
        }
        return null
    }

    /**
     * 研究开了新的一轮（新的 study_id）：上一轮的参与状态不再挡住新一轮的邀请。
     * 只在上一轮的东西都已送达之后才翻篇。
     */
    private fun rollOverToNewStudyIfNeeded(studyID: String) {
        store.update { s ->
            if (s.participation == ResearchState.Participation.NOT_ASKED || s.roundStudyID == studyID) return@update s
            val drained = s.pendingWithdrawal == null && pendingUploadsEmpty() &&
                SurveyCenter.recordsNeedingUpload(s).isEmpty()
            if (drained) ResearchState() else s
        }
    }

    /** 已纳入者：若下发的仍是其纳入所用的那份配置，同步窗口快照 */
    private fun syncEnrolledWindow(m: Manifest) {
        store.update { s ->
            if (s.participation != ResearchState.Participation.ENROLLED || s.manifestID != m.manifestID) s
            else s.copy(windowStart = m.collectionStartAt, windowEnd = m.collectionEndAt)
        }
    }

    private fun set(m: Manifest?) {
        available = m
        storage.write(GLOBAL_DOMAIN, KEY_MANIFEST, m?.toJsonString())
        store.onChange?.invoke()
    }

    /** 仅供测试：直接设置可用配置 */
    internal fun setAvailableForTesting(m: Manifest?) = set(m)

    companion object {
        /** 配置缓存不属于任何账号 */
        const val GLOBAL_DOMAIN = "pt.research.global"
        private const val KEY_MANIFEST = "manifest"
    }
}
