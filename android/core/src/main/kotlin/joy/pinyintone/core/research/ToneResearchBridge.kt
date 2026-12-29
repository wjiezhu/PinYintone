package joy.pinyintone.core.research

import joy.pinyintone.core.audio.ToneScorer
import joy.pinyintone.core.corpus.Lexeme
import joy.pinyintone.core.practice.FeedbackStyle
import joy.pinyintone.core.practice.TonePracticeSession
import java.util.UUID

/**
 * 把声调练习里**实际发生**的事记进研究日志。对应 Swift `ToneTrainingViewModel` 里调
 * `ResearchAttemptLog` / `ResearchEventLog` / `SurveyCenter` 的那些地方。
 *
 * 这里不做任何判断「该不该采集」——每次写入都由日志自己过门禁（[ResearchGate]）。
 * 没参加研究、不在窗口内时，下面的调用全部是空操作，一条研究日志都不会产生（CLAUDE.md 禁令 20）。
 */
class ToneResearchBridge(private val research: ResearchCore) : TonePracticeSession.Observer {

    /** 本次尝试的研究编号（一次开始录音 = 一个新编号） */
    var currentAttemptID: String? = null
        private set
    /** 同一个词上一次尝试的编号：重录时关联上（`retry_of_attempt_id`） */
    private var previousAttemptID: String? = null
    private var currentLexemeID: String? = null
    private val displayedAttemptIDs = HashSet<String>()

    private fun versionID(lexemeID: String?): String? = research.materials.lexicon.versionID(lexemeID)

    private fun taskType(mode: TonePracticeSession.Mode): String =
        if (mode == TonePracticeSession.Mode.SELF_TEST) ResearchAttemptRecord.SELF_TEST
        else ResearchAttemptRecord.FIXED_WORD

    override fun wordLoaded(lexeme: Lexeme, mode: TonePracticeSession.Mode) {
        research.events.log(ResearchEvent.TASK_OPENED, lexemeVersionID = versionID(lexeme.id),
                            payload = mapOf("task_type" to taskType(mode)))
        if (currentLexemeID != lexeme.id) previousAttemptID = null
        currentLexemeID = lexeme.id
    }

    override fun recordingBegan(lexeme: Lexeme, mode: TonePracticeSession.Mode, priorAttempts: Int) {
        val id = UUID.randomUUID().toString()
        currentAttemptID = id
        // 前置问卷的时间定位以它为基准；对所有已登录账号都记，不限研究参与者
        research.surveys.markPracticeStarted()
        research.attempts.begin(
            attemptID = id, taskType = taskType(mode), lexemeVersionID = versionID(lexeme.id),
            // 自测时记该词此前练过几次（本机计数：这是「本机已知的既往练习次数」）
            priorPracticeCount = if (mode == TonePracticeSession.Mode.SELF_TEST) priorAttempts else null,
            retryOf = previousAttemptID)
        previousAttemptID = id
    }

    override fun recordingStartFailed(permissionDenied: Boolean) {
        val id = currentAttemptID ?: return
        research.attempts.markFailed(id, "recording_failed",
            if (permissionDenied) ResearchErrorCode.PERMISSION_DENIED else ResearchErrorCode.SIGNAL_UNUSABLE)
    }

    override fun permissionDenied(lexeme: Lexeme) {
        research.events.log(ResearchEvent.OPERATION_ERROR, lexemeVersionID = versionID(lexeme.id),
                            payload = mapOf("stage" to "recording",
                                            "error_code" to ResearchErrorCode.PERMISSION_DENIED.raw))
    }

    override fun recordingCancelled() { currentAttemptID?.let(research.attempts::markCancelled) }

    override fun recordingInterrupted() { currentAttemptID?.let(research.attempts::markInterrupted) }

    override fun analysisStarted() { currentAttemptID?.let(research.attempts::markAnalyzing) }

    override fun technicalFailure(analysisError: Boolean) {
        val id = currentAttemptID ?: return
        // 新表的 metric / passed 保持 NULL，**不填零分替代**
        research.attempts.markFailed(id, "analysis_failed",
            if (analysisError) ResearchErrorCode.ANALYSIS_ENGINE_ERROR else ResearchErrorCode.NO_SIGNAL)
    }

    override fun scored(result: ToneScorer.Outcome.Scored, mode: TonePracticeSession.Mode) {
        val id = currentAttemptID ?: return
        research.attempts.markSucceeded(id, metric = result.dtwScore.toDouble(), passed = result.passed,
                                        pitchSpanSemitones = result.pitchSpanSemitones)
        // 自测不呈现结果：直接结账，不填 resultDisplayedAt（服务端也拒收自测带的显示时间）
        if (mode == TonePracticeSession.Mode.SELF_TEST) research.attempts.finishWithoutDisplay(id)
    }

    /**
     * 结果**已经呈现在屏幕上**。由结果视图出现时调用，不是在算出结果时（禁令 26）。
     * 这一步才完成三件事：给尝试记下结果显示时间、记 `feedback_displayed`、累计一次合格练习。
     * 按尝试编号去重——重组、旋转屏幕都不会重复计。
     */
    fun feedbackDidAppear(style: FeedbackStyle) {
        val id = currentAttemptID ?: return
        if (!displayedAttemptIDs.add(id)) return
        val tracked = research.attempts.isTracking(id)
        research.attempts.markResultDisplayed(id)
        if (!tracked) return
        research.events.log(ResearchEvent.FEEDBACK_DISPLAYED, attemptID = id,
                            lexemeVersionID = versionID(currentLexemeID),
                            payload = mapOf("mode" to ResearchEvent.feedbackMode(style.rawValue)))
        // 不要求通过：低分的有效结果照样计次
        research.surveys.recordQualifyingAttempt(id, ResearchAttemptRecord.FIXED_WORD, resultDisplayed = true)
    }

    /**
     * 反馈模式切换。只在用户**实际切换**时调用。字典规定本事件 `attempt_id` 必填，
     * 所以首次录音之前的切换按字典只能不记（与 iOS 相同的已知缺口，不偷偷传 null 绕过校验）。
     */
    fun feedbackModeChanged(from: FeedbackStyle, to: FeedbackStyle) {
        val id = currentAttemptID ?: return
        if (from == to) return
        research.events.log(ResearchEvent.FEEDBACK_MODE_CHANGED, attemptID = id,
                            lexemeVersionID = versionID(currentLexemeID),
                            payload = mapOf("from_mode" to ResearchEvent.feedbackMode(from.rawValue),
                                            "to_mode" to ResearchEvent.feedbackMode(to.rawValue)))
    }

    /** 示范**实际开始发声**（TTS 引擎的 onStart 回调），不是点击 */
    fun modelAudioStarted() {
        research.events.log(ResearchEvent.MODEL_AUDIO_STARTED, lexemeVersionID = versionID(currentLexemeID))
    }

    /** 示范没能播放出来 */
    fun playbackFailed() {
        research.events.log(ResearchEvent.OPERATION_ERROR, lexemeVersionID = versionID(currentLexemeID),
                            payload = mapOf("stage" to "playback",
                                            "error_code" to ResearchErrorCode.PLAYBACK_ERROR.raw))
    }
}
