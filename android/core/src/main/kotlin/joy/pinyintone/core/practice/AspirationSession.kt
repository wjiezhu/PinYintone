package joy.pinyintone.core.practice

import joy.pinyintone.core.audio.AspirationDetector
import joy.pinyintone.core.corpus.Corpus
import joy.pinyintone.core.corpus.Lexeme
import joy.pinyintone.core.corpus.LexemeCategory
import java.util.UUID

/**
 * 送气练习的判定规则。送气音要爆破，不送气音不要爆破，所以同一条通关线方向相反。
 * 对应 Swift `AspirationRule`。
 */
object AspirationRule {
    /** CLAUDE.md 锁定的触发率通关线 */
    const val THRESHOLD: Float = AspirationDetector.PASS_TRIGGER_RATE

    fun passes(aspirated: Boolean, peakRate: Float): Boolean =
        if (aspirated) peakRate >= THRESHOLD else peakRate < THRESHOLD
}

/** 一条送气记录（旧业务表 `aspiration_attempts`）。字段与 iOS 的 `AspirationAttemptDTO` 一一对应 */
data class AspirationRecord(
    val id: String,
    val deviceID: String,
    val classCode: String?,
    val role: String,
    /** 词的汉字（iOS 也是存汉字） */
    val targetWord: String,
    /** 录音内的**峰值**触发率（分母固定 6 片）——v7 起的口径 */
    val triggerRate: Double,
    /** 送气词：峰值 ≥ 0.6；不送气词：峰值 < 0.6（方向相反） */
    val passed: Boolean,
    val timestampMillis: Long,
    val phase: String?,
    val schemaVersion: Int,
    val appVersion: String,
    val platform: String = RecordSchema.PLATFORM,
    val synced: Boolean = false,
)

fun interface AspirationRecordSink { fun save(record: AspirationRecord) }

/**
 * 送气练习业务逻辑：学习者点开始 → 500 ms 底噪校准 → 600 ms 滑动窗口检测 → 学习者点停止 →
 * 按词的送气类型判定 → 保存记录。对应 Swift `AspirationViewModel`（平台无关部分）。
 *
 * 参数遵循 CLAUDE.md：阈值 = 底噪 + 15 dB，触发率通关线 0.6。进页面、换词都不开麦，只有点了开始才录。
 * 这里的「片」是 0.1 s（1600 采样 @ 16 kHz）的录音分片，由录音链路送进来。
 */
class AspirationSession(
    private val corpus: Corpus,
    private val cursor: Cursor,
    private val sink: AspirationRecordSink,
    private val context: RecordContext,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newID: () -> String = { UUID.randomUUID().toString() },
) {
    /** 送气词表的游标（冷启动续接） */
    interface Cursor { var aspirationCursor: Int }

    enum class Stage { IDLE, CALIBRATING, RECORDING, RESULT }

    /** 技术性失败。**不是发音成绩**（CLAUDE.md 禁令 9），只提示重录 */
    enum class Failure(val messageKey: String, val offersSettings: Boolean = false) {
        MICROPHONE_DENIED("tone_fail_mic_denied", offersSettings = true),
        MICROPHONE_UNAVAILABLE("tone_retry_mic_unavailable"),
        STOPPED_EARLY("aspiration_stopped_early"),
        NO_VOICE("tone_retry_no_voice"),
        INTERRUPTED("tone_fail_interrupted"),
    }

    var stage: Stage = Stage.IDLE; private set
    var lexeme: Lexeme? = null; private set
    /** 当前 600 ms 窗口的触发率 */
    var triggerRate: Float = 0f; private set
    /** 这次录音到目前为止的最高触发率。判定看它：爆破只有一瞬间，停止时窗口早已回落 */
    var peakRate: Float = 0f; private set
    /** 本次结果；还没有结果时为 null */
    var passed: Boolean? = null; private set
    var failure: Failure? = null; private set

    var onChange: (() -> Unit)? = null

    val isActive: Boolean get() = stage == Stage.CALIBRATING || stage == Stage.RECORDING
    /** 词的送气类型。语料里每个送气词条都有；缺失时按送气音处理 */
    val isAspirated: Boolean get() = lexeme?.aspirationTarget?.aspirated ?: true
    /** 显示的强度：录音中是当前值，停止后是这次的最高值（判定依据） */
    val displayRate: Float get() = if (stage == Stage.RESULT) peakRate else triggerRate

    private val detector = AspirationDetector()
    private val window = ArrayList<FloatArray>()
    private val calibration = ArrayList<FloatArray>()
    /** 录音里有没有听到声音。没有就是技术失败，也不能算成「不送气做对了」 */
    private var heardVoice = false

    private val pool: List<Lexeme> get() = corpus.orderedPool(LexemeCategory.ASPIRATION)

    // ---------- 词条 ----------

    fun loadNext() {
        if (isActive) return
        val words = pool
        if (words.isEmpty()) return
        val index = ((cursor.aspirationCursor % words.size) + words.size) % words.size
        cursor.aspirationCursor = index + 1
        lexeme = words[index]
        resetResult()
        failure = null
        stage = Stage.IDLE
        changed()
    }

    private fun resetResult() {
        triggerRate = 0f; peakRate = 0f; passed = null
        window.clear(); calibration.clear()
        heardVoice = false
    }

    // ---------- 开始 / 停止 ----------

    /** 点了开始、录音设备已起来之前调用。返回 false 表示现在不能开始 */
    fun begin(): Boolean {
        if (isActive || lexeme == null) return false
        resetResult()
        failure = null
        stage = Stage.CALIBRATING
        changed()
        return true
    }

    /** 录音设备起不来。必须给出可执行的提示（禁令 11） */
    fun onStartFailed(permissionDenied: Boolean) {
        stage = Stage.IDLE
        failure = if (permissionDenied) Failure.MICROPHONE_DENIED else Failure.MICROPHONE_UNAVAILABLE
        changed()
    }

    fun onPermissionDenied() {
        if (isActive) return
        failure = Failure.MICROPHONE_DENIED
        changed()
    }

    fun onPermissionGranted() {
        if (failure == Failure.MICROPHONE_DENIED) { failure = null; changed() }
    }

    /** 录音链路每送来一片（0.1 s，16 kHz 浮点样本）调用一次 */
    fun onChunk(chunk: FloatArray) {
        when (stage) {
            Stage.CALIBRATING -> {
                calibration.add(chunk)
                if (calibration.size >= AspirationDetector.CALIBRATION_CHUNKS) {
                    detector.calibrateBaseline(calibration)
                    stage = Stage.RECORDING
                    changed()
                }
            }
            Stage.RECORDING -> {
                if (detector.isAudible(chunk)) heardVoice = true
                window.add(chunk)
                if (window.size > AspirationDetector.WINDOW_CHUNKS) window.removeAt(0)
                // 分母固定为窗口的 6 片：刚开始只收到 1 片时，1/1 = 100% 会让任何一声都算通过
                triggerRate = detector.triggerRate(window) * window.size / AspirationDetector.WINDOW_CHUNKS
                peakRate = maxOf(peakRate, triggerRate)
                changed()
            }
            Stage.IDLE, Stage.RESULT -> Unit   // 停止之后才到的片不算
        }
    }

    /** 点了停止：判定并保存。校准没结束或没出声都不是成绩，只提示重录 */
    fun stopAndEvaluate() {
        if (!isActive) return
        val wasCalibrating = stage == Stage.CALIBRATING
        if (wasCalibrating || !heardVoice) {
            stage = Stage.IDLE
            failure = if (wasCalibrating) Failure.STOPPED_EARLY else Failure.NO_VOICE
            changed()
            return
        }
        val result = AspirationRule.passes(isAspirated, peakRate)
        passed = result
        stage = Stage.RESULT
        lexeme?.let { lex ->
            sink.save(AspirationRecord(
                id = newID(), deviceID = context.deviceID, classCode = null, role = context.role,
                targetWord = lex.hanzi, triggerRate = peakRate.toDouble(), passed = result,
                timestampMillis = clock(), phase = TrainingPhase.TRAINING.rawValue,
                schemaVersion = RecordSchema.VERSION, appVersion = context.appVersion,
            ))
        }
        changed()
    }

    /** 离开页面或切到后台：录音中就放弃这一次，不判定、不留记录 */
    fun abandon(interrupted: Boolean = false) {
        if (!isActive) return
        stage = Stage.IDLE
        if (interrupted) failure = Failure.INTERRUPTED
        changed()
    }

    private fun changed() { onChange?.invoke() }
}
