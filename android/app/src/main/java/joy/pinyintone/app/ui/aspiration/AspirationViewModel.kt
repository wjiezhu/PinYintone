package joy.pinyintone.app.ui.aspiration

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import joy.pinyintone.app.BuildConfig
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.audio.AudioRecorder
import joy.pinyintone.app.audio.MicSource
import joy.pinyintone.app.audio.SyntheticMic
import joy.pinyintone.app.ui.practice.TonePracticeViewModel
import joy.pinyintone.core.practice.AspirationSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 送气练习页的 ViewModel：把 core 的 [AspirationSession]（校准、检测、判定、记录）接上录音设备。
 * 对应 iOS `AspirationViewModel`。补充练习，不进入本轮研究的声调主分析（iOS 同样不写研究表）。
 */
class AspirationViewModel(app: Application) : AndroidViewModel(app) {

    private val deps = app as PinyintoneApp
    val session = AspirationSession(deps.corpus, deps.practiceStore, deps.recordSink, deps.recordContext)
    private val recorder: MicSource = TonePracticeViewModel.syntheticKind
        ?.takeIf { BuildConfig.SYNTHETIC_MIC_ALLOWED }
        ?.let { kind -> SyntheticMic(kind) { listOf(1) } }
        ?: AudioRecorder(app)

    /** 每次状态变化加一，界面据此重读 [session] */
    private val _tick = MutableStateFlow(0)
    val tick: StateFlow<Int> = _tick

    init {
        session.onChange = { _tick.value++ }
        session.loadNext()
    }

    /** 点录音键：没在录就开始，在录就停止（全 App 统一「点一下开始、点一下停止」） */
    fun toggle() {
        if (session.isActive) {
            recorder.stop()
            session.stopAndEvaluate()
            return
        }
        if (!session.begin()) return
        try {
            recorder.start(object : AudioRecorder.Listener {
                override fun onF0(hz: FloatArray) {}
                override fun onChunk(samples: FloatArray) = session.onChunk(samples)
                override fun onInterrupted() {
                    recorder.stop()
                    session.abandon(interrupted = true)
                }
            })
        } catch (e: AudioRecorder.StartException) {
            // 禁令 11：录音启动失败必须给出可执行重录提示
            session.onStartFailed(e.permissionDenied)
        }
    }

    fun next() { if (!session.isActive) session.loadNext() }

    fun onPermissionDenied() = session.onPermissionDenied()
    fun onPermissionGranted() = session.onPermissionGranted()

    /** 离开页面或切到后台：录音中就放弃这一次，不判定、不留记录 */
    fun leave(interrupted: Boolean = false) {
        if (session.isActive) {
            recorder.stop()
            session.abandon(interrupted)
        }
    }

    override fun onCleared() { leave() }
}
