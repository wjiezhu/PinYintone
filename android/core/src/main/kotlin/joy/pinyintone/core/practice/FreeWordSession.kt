package joy.pinyintone.core.practice

import joy.pinyintone.core.audio.DTWAnalyzer
import joy.pinyintone.core.audio.F0Extractor
import joy.pinyintone.core.audio.FeedbackGrade
import joy.pinyintone.core.audio.ToneContour
import joy.pinyintone.core.audio.ToneContourSpanGate
import joy.pinyintone.core.audio.ToneScorer
import joy.pinyintone.core.research.ResearchAttemptRecord
import joy.pinyintone.core.research.ResearchCore
import joy.pinyintone.core.research.ResearchErrorCode
import joy.pinyintone.core.research.ResearchEvent
import java.util.UUID

/** 一条自由文本记录（旧业务表 `freetext_records`）。字段与 iOS 的 `FreeTextRecordDTO` 一一对应 */
data class FreeTextRecord(
    val id: String,
    val deviceID: String,
    val classCode: String?,
    val role: String,
    /** 学习者输入的整段原文（旧业务表字段；研究表**不存**原文） */
    val originalText: String,
    val tokenizedWord: String,
    val pinyin: String,
    val toneSequence: List<Int>,
    /** 原始 Hz 序列（含 0 无声帧） */
    val f0Track: FloatArray,
    /** 录音时长（秒） */
    val duration: Double,
    val timestampMillis: Long,
    val phase: String?,
    val schemaVersion: Int,
    val appVersion: String,
    val platform: String = RecordSchema.PLATFORM,
    val synced: Boolean = false,
)

fun interface FreeTextRecordSink { fun save(record: FreeTextRecord) }

/**
 * 关卡 3（自由文本）逐词练习的业务逻辑。对应 Swift `FreeWordPracticeViewModel`（平台无关部分）。
 *
 * 评分与 iOS 同口径：clean → 有声帧数检查 → 带下限的归一化 → 与参照做 DTW → **走势幅度闸门**
 * （含二 / 三 / 四声的词读平即不通关；闸门喂 clean 后的原始 Hz，CLAUDE.md 禁令 15）。
 * 关卡 3 没有平调词走向闸门——iOS 那边也没有。
 *
 * 与 iOS 的一处不同：参照线用**理想轮廓**，不用系统 TTS 合成（各厂商的 TTS 语音不同，拿它提参照
 * 会让同一个词在不同手机上有不同的通关标准；这是 Android 端已定的方案）。
 * 声调由文本**自动推定**（系统的汉字转拼音），未经教师核对。
 */
class FreeWordSession(
    private val sink: FreeTextRecordSink,
    private val context: RecordContext,
    private val research: ResearchCore? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newID: () -> String = { UUID.randomUUID().toString() },
) {
    /** 技术性失败。**没有成绩**（禁令 9），只提示重录 */
    enum class Failure(val messageKey: String, val offersSettings: Boolean = false) {
        MICROPHONE_DENIED("tone_fail_mic_denied", offersSettings = true),
        MICROPHONE_UNAVAILABLE("tone_retry_mic_unavailable"),
        NO_VOICE("tone_retry_no_voice"),
        INTERRUPTED("tone_fail_interrupted"),
    }

    /** 本次结果：百分制分数、是否通过、是否被走势幅度闸门拦下 */
    data class Feedback(val dtwScore: Float, val grade: String, val flatContour: Boolean, val score: Int) {
        val passed: Boolean get() = grade != FeedbackGrade.FAIL.rawValue
    }

    var word: String = ""; private set
    var pinyin: String = ""; private set
    var tones: List<Int> = emptyList(); private set
    /** 理想声调轮廓（归一化） */
    var reference: FloatArray = FloatArray(0); private set
    /** 学习者曲线（归一化） */
    var learnerCurve: FloatArray = FloatArray(0); private set
    var isRecording: Boolean = false; private set
    var feedback: Feedback? = null; private set
    var failure: Failure? = null; private set

    var onChange: (() -> Unit)? = null

    /** 学习者输入的整段原文（旧业务表的 originalText 字段） */
    var originalText: String = ""

    private val f0 = F0Extractor()
    private val dtw = DTWAnalyzer()
    private var accumulated = FloatArray(1024)
    private var count = 0
    private var recordingStart = 0L
    private var attemptID: String? = null

    /** 切换到某个词：定下声调与理想形状（不录音） */
    fun prepare(word: String, pinyin: String, tones: List<Int>) {
        if (isRecording) return
        this.word = word
        this.pinyin = pinyin
        this.tones = tones
        reference = f0.normalize(ToneContour.ideal(tones))
        learnerCurve = FloatArray(0)
        count = 0
        feedback = null
        failure = null
        changed()
    }

    /** 开始一次录音。返回 false 表示现在不能录（没有词） */
    fun beginRecording(): Boolean {
        if (isRecording || word.isEmpty()) return false
        count = 0
        learnerCurve = FloatArray(0)
        feedback = null
        failure = null
        recordingStart = clock()
        // 一次尝试 = 一次开始录音。自由文本**不带词条编号、不存用户原文**（字典 §7）
        val id = UUID.randomUUID().toString()
        attemptID = id
        research?.surveys?.markPracticeStarted()
        research?.attempts?.begin(id, ResearchAttemptRecord.FREE_TEXT, lexemeVersionID = null,
                                  priorPracticeCount = null)
        isRecording = true
        changed()
        return true
    }

    /** 录音设备没能启动。**不得静默**（禁令 11） */
    fun onStartFailed(permissionDenied: Boolean) {
        if (!isRecording) return
        isRecording = false
        failure = if (permissionDenied) Failure.MICROPHONE_DENIED else Failure.MICROPHONE_UNAVAILABLE
        val code = if (permissionDenied) ResearchErrorCode.PERMISSION_DENIED else ResearchErrorCode.SIGNAL_UNUSABLE
        attemptID?.let { id ->
            research?.attempts?.markFailed(id, "recording_failed", code)
            research?.events?.log(ResearchEvent.OPERATION_ERROR, attemptID = id,
                                  payload = mapOf("stage" to "recording", "error_code" to code.raw))
        }
        changed()
    }

    fun onPermissionDenied() {
        if (isRecording) return
        failure = Failure.MICROPHONE_DENIED
        changed()
    }

    fun onPermissionGranted() {
        if (failure == Failure.MICROPHONE_DENIED) { failure = null; changed() }
    }

    /** 录音线程算出的逐帧 F0（Hz，含 0 无声帧） */
    fun onF0Frames(hz: FloatArray) {
        if (!isRecording) return
        if (count + hz.size > accumulated.size) {
            accumulated = accumulated.copyOf(maxOf(accumulated.size * 2, count + hz.size))
        }
        hz.copyInto(accumulated, count)
        count += hz.size
    }

    /** 刷新实时曲线（app 节流调用）。clean：八度纠错 + 去尖峰，避免曲线出现 2× 跳变毛刺 */
    fun refreshLiveCurve() {
        if (!isRecording) return
        learnerCurve = f0.normalize(f0.clean(accumulated.copyOf(count)))
        changed()
    }

    /** 点第二下：停止并评分（app 先停设备） */
    fun stopAndEvaluate() {
        if (!isRecording) return
        isRecording = false
        val raw = accumulated.copyOf(count)
        count = 0
        val cleaned = f0.clean(raw)
        val id = attemptID
        id?.let { research?.attempts?.markAnalyzing(it) }

        // 有声帧过少：技术性失败，不生成发音成绩（禁令 9）。研究表的 metric / passed 保持 NULL
        val voiced = cleaned.count { it != 0f }
        if (voiced < ToneScorer.MIN_VOICED_FRAMES) {
            learnerCurve = FloatArray(0)
            failure = Failure.NO_VOICE
            id?.let { research?.attempts?.markFailed(it, "analysis_failed", ResearchErrorCode.NO_SIGNAL) }
            changed()
            return
        }

        val normalized = f0.normalize(cleaned)
        learnerCurve = normalized
        val score = dtw.distance(reference, normalized)
        // 走势幅度闸门（与关卡 2 同一道）。**必须**喂原始 Hz 的 cleaned
        val flat = ToneContourSpanGate.fails(cleaned, tones)
        val span = ToneContourSpanGate.spanSemitones(cleaned)
        val grade = if (flat) FeedbackGrade.FAIL else dtw.grade(score)
        feedback = Feedback(score, grade.rawValue, flat, FeedbackScore.of(score, flat))
        id?.let {
            research?.attempts?.markSucceeded(it, score.toDouble(), grade != FeedbackGrade.FAIL, span)
            // 结果随即渲染；但自由文本**不计入**使用后问卷的次数
            research?.attempts?.markResultDisplayed(it)
        }
        sink.save(FreeTextRecord(
            id = newID(), deviceID = context.deviceID, classCode = null, role = context.role,
            originalText = originalText.ifEmpty { word }, tokenizedWord = word, pinyin = pinyin,
            toneSequence = tones, f0Track = raw,
            duration = (clock() - recordingStart) / 1000.0, timestampMillis = clock(),
            phase = TrainingPhase.TRAINING.rawValue, schemaVersion = RecordSchema.VERSION,
            appVersion = context.appVersion,
        ))
        changed()
    }

    /** 离开页面、换词：放弃这次录音。没有成绩、不落记录 */
    fun cancelRecording() {
        if (!isRecording) return
        isRecording = false
        count = 0
        learnerCurve = FloatArray(0)
        attemptID?.let { research?.attempts?.markCancelled(it) }
        changed()
    }

    /** 被系统打断（来电、切到后台、麦克风被占用） */
    fun onInterrupted() {
        if (!isRecording) return
        isRecording = false
        count = 0
        learnerCurve = FloatArray(0)
        failure = Failure.INTERRUPTED
        attemptID?.let { research?.attempts?.markInterrupted(it) }
        changed()
    }

    private fun changed() { onChange?.invoke() }
}
