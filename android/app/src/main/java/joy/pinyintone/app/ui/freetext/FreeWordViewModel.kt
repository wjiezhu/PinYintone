package joy.pinyintone.app.ui.freetext

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import joy.pinyintone.app.BuildConfig
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.audio.AudioRecorder
import joy.pinyintone.app.audio.MicSource
import joy.pinyintone.app.audio.SamplePlayer
import joy.pinyintone.app.audio.SyntheticMic
import joy.pinyintone.app.text.ChineseText
import joy.pinyintone.app.ui.practice.TonePracticeViewModel
import joy.pinyintone.core.practice.FreeWordSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 自由文本逐词练习的 ViewModel：core 的 [FreeWordSession] + 录音设备 + 示范朗读。
 * 对应 iOS `FreeWordPracticeViewModel`。
 */
class FreeWordViewModel(app: Application) : AndroidViewModel(app) {

    private val deps = app as PinyintoneApp
    val session = FreeWordSession(deps.recordSink, deps.recordContext, deps.research)
    val player = SamplePlayer(app)
    private val recorder: MicSource = TonePracticeViewModel.syntheticKind
        ?.takeIf { BuildConfig.SYNTHETIC_MIC_ALLOWED }
        ?.let { kind -> SyntheticMic(kind) { session.tones } }
        ?: AudioRecorder(app)
    private var lastCurveRefresh = 0L

    private val _tick = MutableStateFlow(0)
    val tick: StateFlow<Int> = _tick

    init {
        session.onChange = { _tick.value++ }
    }

    /** 切到某个词：声调由文本自动推定（系统的汉字转拼音），未经教师核对 */
    fun prepare(word: String) {
        if (session.isRecording) return
        player.stop()
        val pinyin = ChineseText.pinyin(word)
        session.prepare(word, pinyin, joy.pinyintone.core.text.PinyinTones.toneSequence(pinyin))
    }

    fun toggleRecording() {
        if (session.isRecording) {
            recorder.stop()
            session.stopAndEvaluate()
            session.feedback?.let { deps.savedWords.recordPractice(session.word, it.score) }
            return
        }
        player.stop()   // 示范与录音互斥
        if (!session.beginRecording()) return
        lastCurveRefresh = 0L
        try {
            recorder.start(object : AudioRecorder.Listener {
                override fun onF0(hz: FloatArray) {
                    session.onF0Frames(hz)
                    // 实时曲线节流（≈12 fps）
                    val now = SystemClock.uptimeMillis()
                    if (now - lastCurveRefresh >= 80) { lastCurveRefresh = now; session.refreshLiveCurve() }
                }
                override fun onInterrupted() {
                    recorder.stop()
                    session.onInterrupted()
                }
            })
        } catch (e: AudioRecorder.StartException) {
            session.onStartFailed(e.permissionDenied)
        }
    }

    fun toggleSample() {
        if (session.isRecording) return
        if (player.playing.value) player.stop() else player.speak(session.word)
    }

    fun onPermissionDenied() = session.onPermissionDenied()
    fun onPermissionGranted() = session.onPermissionGranted()

    /** 离开页面、切到后台：录音中就放弃这一次 */
    fun leave(interrupted: Boolean = false) {
        if (session.isRecording) {
            recorder.stop()
            if (interrupted) session.onInterrupted() else session.cancelRecording()
        }
        player.stop()
    }

    override fun onCleared() {
        leave()
        player.shutdown()
    }
}
