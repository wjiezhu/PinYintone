package joy.pinyintone.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import joy.pinyintone.app.audio.SyntheticMic
import joy.pinyintone.app.locale.AppLocale
import kotlinx.coroutines.launch
import joy.pinyintone.app.ui.onboarding.LanguagePickerScreen
import joy.pinyintone.app.ui.onboarding.LanguageScreen
import joy.pinyintone.app.ui.onboarding.LoginScreen
import joy.pinyintone.app.ui.practice.TonePracticeViewModel
import joy.pinyintone.app.ui.MainShell
import joy.pinyintone.app.ui.theme.PinyintoneTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * 这一阶段只有声调练习页、设置与诊断信息（登录、首页、上传同步、研究流程都还没做）。
 */
@OptIn(ExperimentalComposeUiApi::class)
class MainActivity : ComponentActivity() {

    private val practice: TonePracticeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // 调试构建与 r8check：adb shell am start -n joy.pinyintone/.MainActivity --es pt_mic tones|flat|silent
        // 用合成信号代替麦克风，在模拟器上走通整条链路。正式包（release）不读这个参数
        if (BuildConfig.SYNTHETIC_MIC_ALLOWED) {
            TonePracticeViewModel.syntheticKind = when (intent.getStringExtra("pt_mic")) {
                "tones" -> SyntheticMic.Kind.TONES
                "flat" -> SyntheticMic.Kind.FLAT
                "silent" -> SyntheticMic.Kind.SILENT
                else -> null
            }
            joy.pinyintone.app.ui.freetext.prefillForTesting = intent.getStringExtra("pt_text")
        }
        super.onCreate(savedInstanceState)
        val app = application as PinyintoneApp
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            // 回到前台：补送账号资料、刷新研究配置、上传没送出去的练习记录与研究数据（与 iOS 的 AppSync 相同）。
            // 研究会话：后台超过 30 分钟算新的一次（字典 §7 的操作定义）
            override fun onStart(owner: LifecycleOwner) {
                app.research.session.willEnterForeground()
                app.appScope.launch { app.onForeground() }
            }
            // 不在后台录音：切走时正在录的这一次如实记为中断；没传完的研究数据再传一次
            override fun onStop(owner: LifecycleOwner) {
                practice.onBackgrounded()
                app.research.session.didEnterBackground()
                app.scheduleResearchFlush()
            }
            // 从系统设置回来：重查麦克风权限与中文语音，不需要重启
            override fun onResume(owner: LifecycleOwner) = practice.onResumed(
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        })
        // 启动时查一次新版本；失败静默，不打扰练习
        (application as PinyintoneApp).updates.checkOnce()
        setContent {
            PinyintoneTheme {
                // testTag 当作 resource-id 暴露给 UI Automator：模拟器上的端到端检查按它找控件
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) { AppRoot() }
            }
        }
    }

    /** 界面语言是学习者在 App 里选的：把它套到这个 Activity 的资源上（换语言后重建 Activity 生效） */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    /**
     * 首次使用：选择界面语言 → 登录 → 直接进练习（需求 R02）。之后打开就是练习。
     * 参加研究是登录之后的自愿入口，不是进入 App 之前必须完成的步骤（CLAUDE.md 禁令 19）。
     */
    @Composable
    private fun AppRoot() {
        val app = application as PinyintoneApp
        val account by app.accounts.account.collectAsStateWithLifecycle()
        var languageChosen by remember { mutableStateOf(AppLocale.isChosen(this)) }
        var pickingLanguage by rememberSaveable { mutableStateOf(false) }

        fun choose(code: String) {
            val changed = AppLocale.current(this) != code || !AppLocale.isChosen(this)
            AppLocale.set(this, code)
            languageChosen = true
            pickingLanguage = false
            // 资源要换一套语言：重建 Activity。语言没变就不必
            if (changed) recreate()
        }

        when {
            !languageChosen -> LanguageScreen(onChosen = ::choose)
            account == null -> {
                if (pickingLanguage) {
                    BackHandler { pickingLanguage = false }
                    LanguagePickerScreen(onBack = { pickingLanguage = false }, onChosen = ::choose)
                } else {
                    LoginScreen(onChangeLanguage = { pickingLanguage = true })
                }
            }
            else -> MainShell(practice, onChooseLanguage = ::choose)
        }
    }
}
