package joy.pinyintone.core.practice

/**
 * 学习记录页的一行（需求 U05）。声调练习、自测、自由文本三种来源统一成同一个形状。
 * 对应 Swift `HistoryEntry`。
 *
 * 这是**练习日志**，不是能力报告：不算平均分、不画趋势、不比较首次与末次（CLAUDE.md「结果解释边界」）。
 */
data class HistoryEntry(
    val id: String,
    val title: String,
    val timestampMillis: Long,
    val kind: Kind,
    val status: Status,
) {
    enum class Kind(val labelKey: String) {
        FIXED_WORD("history_kind_fixed"), FREE_TEXT("history_kind_free"), SELF_TEST("history_kind_self_test"),
    }

    enum class Status(val labelKey: String) {
        /** 本次通过 */
        PASSED("result_passed"),
        /** 本次未通过。措辞是「再练」，不是评级 */
        NOT_PASSED("result_not_passed"),
        /** 已完成录音，没有评价（自测、自由文本） */
        RECORDED("history_status_recorded"),
        /** 技术原因没录成。**没有成绩** */
        TECHNICAL_FAILURE("history_status_technical"),
    }

    companion object {
        /**
         * 由一条声调记录生成。技术失败按 `resultStatus` 识别，**不看分数**——它的分数是 -1 哨兵，不是成绩。
         * 自测只显示「已录」：自测本来就不给评价，记录页也不补给（禁令 6）。
         */
        fun of(r: TrainingRecord, hanzi: (String) -> String): HistoryEntry {
            // 自测，以及历史上的前测 / 后测，都是不给评价的测试类记录
            val assessment = r.phase == TrainingPhase.SELF_TEST.rawValue || r.phase == "pretest" || r.phase == "posttest"
            val status = when {
                r.resultStatus == "technical_retry" -> Status.TECHNICAL_FAILURE
                assessment -> Status.RECORDED
                r.grade == "fail" -> Status.NOT_PASSED
                else -> Status.PASSED
            }
            return HistoryEntry(r.id, hanzi(r.lexemeID), r.timestampMillis,
                                if (assessment) Kind.SELF_TEST else Kind.FIXED_WORD, status)
        }

        fun of(r: FreeTextRecord) =
            HistoryEntry(r.id, r.tokenizedWord, r.timestampMillis, Kind.FREE_TEXT, Status.RECORDED)

        /** 合并两种来源，最近的在前 */
        fun merge(tone: List<TrainingRecord>, free: List<FreeTextRecord>, hanzi: (String) -> String) =
            (tone.map { of(it, hanzi) } + free.map(::of)).sortedByDescending { it.timestampMillis }
    }
}
