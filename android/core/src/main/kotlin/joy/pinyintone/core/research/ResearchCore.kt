package joy.pinyintone.core.research

import java.util.UUID

/**
 * 研究采集的总装：把状态、门禁、问卷、尝试与事件日志、配置、纳入与上传接在一起。
 * iOS 那边是一组单例（`ResearchStore.shared` 等）；这里是一个对象，测试里可以整套换成假的。
 *
 * 平台相关的东西全部从外面给：落盘（[ResearchStorage]）、网络（[ResearchTransport]）、时钟、
 * 界面语言、账号。**评分与采样参数不在这里**。
 */
class ResearchCore(
    storage: ResearchStorage,
    private val transport: ResearchTransport,
    val materials: ResearchMaterials,
    val env: ResearchEnvironment,
    /** 用户在 App 内选择并实际看到的界面语言（zh / en / fr / ar / es / it），不是系统区域 */
    private val uiLanguage: () -> String,
    /** 写进纳入请求 `internalUserID` 的设备档案编号；未登录为 null */
    deviceID: () -> String?,
    /** 纳入前把本机账号补送到服务端一次；失败不抛 */
    ensureAccountRegistered: () -> Unit,
    val clock: () -> Long = System::currentTimeMillis,
    uptimeMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** 有新内容入队时调用（App 里稍等片刻合成一批，再在后台线程调 [ResearchUploader.flush]） */
    @Volatile var requestFlush: (() -> Unit)? = null

    private fun flushSoon() { requestFlush?.invoke() }

    val store = ResearchStore(storage)
    val session = ResearchSession(uptimeMs)
    val attempts = ResearchAttemptLog(store, session, clock, uptimeMs, ::flushSoon)
    val events = ResearchEventLog(store, session, clock, uiLanguage, ::flushSoon)
    val config: ResearchConfig = ResearchConfig(storage, store, transport, materials, env, clock) {
        attempts.pending.isEmpty() && events.pending.isEmpty()
    }
    val surveys = SurveyCenter(store, materials.forms, clock, uiLanguage, { config.postTriggerCount }, ::flushSoon)
    val enrollment = ResearchEnrollment(
        store, config, transport, surveys, env, clock, uiLanguage, deviceID, ensureAccountRegistered,
        clearQueues = { events.clearPendingOnWithdrawal(); attempts.clearPendingOnWithdrawal() },
        scheduleFlush = ::flushSoon,
    )
    val uploader = ResearchUploader(store, transport, surveys, attempts, events, enrollment::stopLocally)

    init {
        // 各队列各自持有内存副本；换账号后必须重新从该账号的存储域加载，
        // 否则上一个账号的待传记录会被当成当前账号的发出去
        store.onAccountSwitched = { attempts.reload(); events.reload() }
    }

    val state: ResearchState get() = store.state

    /** 当前是否应当产生研究记录 */
    fun shouldCollect(): Boolean = ResearchGate.shouldCollect(store.state, clock())

    /** 登录、退出登录、换账号时调用。null = 未登录 */
    fun activate(accountKey: String?) = store.activate(accountKey)

    /** 刚登录：标记「该弹一次参加研究的说明了」。已经答复过的账号（换机、重新登录）不再问 */
    fun markSignedIn() {
        store.update {
            if (it.participation == ResearchState.Participation.NOT_ASKED) it.copy(signupConsentDue = true) else it
        }
    }

    /** 还有没有没传完的研究内容（设置页据此显示「立即同步」） */
    val hasUnsyncedData: Boolean get() =
        SurveyCenter.recordsNeedingUpload(store.state).isNotEmpty() ||
            attempts.pending.isNotEmpty() || events.pending.isNotEmpty()

    // ---------- 报告问题 ----------

    private var pendingIssue: Pair<String, String>? = null

    /**
     * 报告问题，写进研究库。只在正在采集时可用（调用方先问 [shouldCollect]；不在采集时走邮件，
     * 不假装反馈已进研究库）。同样的内容重试时复用同一个 report_id。**阻塞**。
     */
    fun submitIssue(category: String, detail: String?) {
        val s = store.state
        val pid = s.participantID ?: return
        val mid = s.manifestID ?: return
        if (!shouldCollect()) return
        val key = "$category|${detail.orEmpty()}"
        val reportID = pendingIssue?.takeIf { it.first == key }?.second
            ?: UUID.randomUUID().toString().also { pendingIssue = key to it }
        transport.request("POST", "research/issues", body = mapOf(
            "reportID" to reportID, "participantID" to pid, "manifestID" to mid,
            "submittedAt" to isoTime(clock()), "category" to category, "detail" to detail))
        pendingIssue = null
    }

    companion object {
        val ISSUE_CATEGORIES = listOf("cannot_find_action", "recording_failed", "analysis_failed",
                                      "app_crashed", "unclear_feedback", "other")
    }
}
