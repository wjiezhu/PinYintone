package joy.pinyintone.core.research

/**
 * 研究埋点的**唯一入口门禁**。对应 Swift `ResearchGate.swift`。
 *
 * 所有 `research_*` 写入都必须先问这里，而不是先写下来等服务端或导出时再筛（字典 §1）。
 *
 * 两道门要分清（需求 R04）：
 * - [shouldCollect]：能不能**产生新的**研究数据。要求此刻在采集窗口内。
 * - [canUpload]：能不能**补传已经合法产生的**数据。不看窗口——
 *   窗口内产生、窗口关闭后才联网的记录照样要传，窗口关闭不清队列。
 */
object ResearchGate {

    /**
     * 当前是否应当产生研究记录。缺一不可：服务端已确认纳入、端侧资格为 eligible、持有研究身份、
     * 此刻处于纳入所用配置的采集窗口内。「已同意但尚未纳入」不算（禁令 20）。
     */
    fun shouldCollect(state: ResearchState, now: Long): Boolean {
        if (state.participation != ResearchState.Participation.ENROLLED) return false
        if (state.eligibilityOutcome != ResearchEligibility.Outcome.Eligible) return false
        if (!state.hasIdentity) return false
        val window = state.window ?: return false   // 窗口未知则不采集，不猜测
        return window.contains(now)
    }

    /** 是否可以上传已产生的研究数据。退出后一律不行（由退出指令先行） */
    fun canUpload(state: ResearchState): Boolean =
        state.participation == ResearchState.Participation.ENROLLED && state.hasIdentity &&
            state.pendingWithdrawal == null

    /** 采集窗口，**左闭右开**：起点纳入、终点排除（字典 §3） */
    data class CollectionWindow(val start: Long, val end: Long) {
        fun contains(t: Long): Boolean = t >= start && t < end
    }
}
