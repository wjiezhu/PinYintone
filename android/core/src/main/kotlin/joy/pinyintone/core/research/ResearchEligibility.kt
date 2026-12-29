package joy.pinyintone.core.research

/**
 * 研究资格判定（字段字典 §1「数据边界」、§4、§14）。对应 Swift `ResearchEligibility.swift`。
 *
 * **端侧筛选是硬要求**：仅符合条件并明确同意者写入研究库，后台不得先收集再在导出时过滤。
 * 不符合条件或不同意的用户**正常使用全部功能**，只是不产生研究记录。
 *
 * 规则来自**配置**（服务端 manifest 的 `eligibility_spec`，随当前配置下发）。服务端没有下发规则
 * 正文时（旧后端只给版本号），按版本号查 [KNOWN_SPECS]——与服务端
 * `seed_manifest.ELIGIBILITY_SPECS` 一一对应；版本不认识就不开放参加研究，**不猜一个规则**。
 */
object ResearchEligibility {

    /**
     * 纳入规则。`nationalityAny` 为空 = 不限国籍（国籍题照常作答、照常上传，只是不参与判定）。
     * **不看新旧用户**：使用历史如实记 unknown，不为了通过检查写成 new。
     */
    data class Spec(
        val adultRequired: Boolean = true,
        val nationalityAny: Set<String> = emptySet(),
        val courseStageAny: Set<String> = emptySet(),
    ) {
        companion object {
            /** 解析服务端的 `eligibility_spec`（snake_case）；形状不对返回 null */
            fun fromMap(o: Map<String, Any?>?): Spec? {
                o ?: return null
                val stages = (o["course_stage_any"] as? List<*>)?.filterIsInstance<String>() ?: return null
                val nationalities = (o["nationality_any"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                return Spec(
                    adultRequired = o["adult_required"] as? Boolean ?: true,
                    nationalityAny = nationalities.toSet(), courseStageAny = stages.toSet(),
                )
            }
        }
    }

    private val HSK_1_3 = setOf("hsk1", "hsk2", "hsk3")

    /**
     * 本构建认识的规则版本。
     * - eligibility-2.0：成年、国籍含 MA、课程 hsk1–3（第一轮）。
     * - eligibility-3.0：现场实测轮，**不限国籍**（研究者 2026-10-28 决定）。
     */
    val KNOWN_SPECS: Map<String, Spec> = mapOf(
        "eligibility-2.0" to Spec(true, setOf("MA"), HSK_1_3),
        "eligibility-3.0" to Spec(true, emptySet(), HSK_1_3),
    )

    /** 不合格原因，对应 `research_participants.exclusion_reason` */
    enum class Exclusion(val raw: String) {
        AGE("age"), NATIONALITY("nationality"), COURSE_STAGE("course_stage"),
        WITHDRAWN("withdrawn"), DUPLICATE("duplicate"), OTHER("other");

        companion object { fun of(raw: String) = entries.firstOrNull { it.raw == raw } }
    }

    /** 判定结果。`Pending` 表示背景表尚未作答，**不是**不合格——缺失不推定满足，也不推定不满足 */
    sealed class Outcome {
        object Eligible : Outcome()
        data class Excluded(val reason: Exclusion) : Outcome()
        object Pending : Outcome()

        /** 持久化与上报用的编码：eligible / pending / excluded:<原因> */
        val storageValue: String get() = when (this) {
            Eligible -> "eligible"
            Pending -> "pending"
            is Excluded -> "excluded:${reason.raw}"
        }

        companion object {
            fun fromStorage(raw: String?): Outcome = when {
                raw == "eligible" -> Eligible
                raw != null && raw.startsWith("excluded:") ->
                    Exclusion.of(raw.removePrefix("excluded:"))?.let { Excluded(it) } ?: Pending
                else -> Pending
            }
        }
    }

    /**
     * 背景表答案的端侧判定。
     * @param isAdult B01 是否选了 `adult`。`minor` / `prefer_not` / 跳过均不纳入
     * @param nationalities B02 选中的 ISO 国家码（`prefer_not` 视为 null）
     * @param courseStage B03 选中的课程阶段码
     * @param consentGranted 是否**当前**持有有效研究同意
     */
    fun evaluate(spec: Spec, isAdult: Boolean?, nationalities: Set<String>?, courseStage: String?,
                 consentGranted: Boolean): Outcome {
        // 同意是前提：未同意不进入研究库，但这不是「不合格」（字典 §5：拒绝时不必创建参与者）
        if (!consentGranted) return Outcome.Pending
        // 背景表未答完 → pending，等答完再判，不猜测。不限国籍时国籍题没答也不影响判定
        if (courseStage == null) return Outcome.Pending
        if (spec.adultRequired && isAdult == null) return Outcome.Pending
        if (spec.nationalityAny.isNotEmpty() && nationalities == null) return Outcome.Pending

        if (spec.adultRequired && isAdult != true) return Outcome.Excluded(Exclusion.AGE)
        if (spec.nationalityAny.isNotEmpty() && nationalities!!.none { it in spec.nationalityAny }) {
            return Outcome.Excluded(Exclusion.NATIONALITY)
        }
        if (courseStage !in spec.courseStageAny) return Outcome.Excluded(Exclusion.COURSE_STAGE)
        return Outcome.Eligible
    }

    /** 由背景答卷判定。关键题没答、选了「不愿回答」→ pending，**不推定符合** */
    fun evaluate(spec: Spec, background: SurveyOutcome, consentGranted: Boolean): Outcome =
        evaluate(spec, background.isAdult, background.nationalities, background.courseStage, consentGranted)
}

/**
 * 新旧用户判定（字典 §4）。本工程没有实现旧库查询，所以实际上报的恒为 unknown / insufficient。
 * 它**不影响纳入**，只是如实说明「不知道」。
 */
data class PriorUse(val status: String, val evidence: String) {
    companion object { val UNKNOWN = PriorUse("unknown", "insufficient") }
}
