package joy.pinyintone.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import joy.pinyintone.app.account.AccountRepository
import joy.pinyintone.app.data.AppDatabase
import joy.pinyintone.app.data.PrefsPracticeStore
import joy.pinyintone.app.data.RoomRecordSink
import joy.pinyintone.app.locale.AppLocale
import joy.pinyintone.app.net.ApiClient
import joy.pinyintone.app.research.PrefsResearchStorage
import joy.pinyintone.app.sync.SyncService
import joy.pinyintone.app.update.UpdateChecker
import joy.pinyintone.core.corpus.Corpus
import joy.pinyintone.core.practice.RecordContext
import joy.pinyintone.core.practice.SavedWords
import joy.pinyintone.core.research.ResearchCore
import joy.pinyintone.core.research.ResearchEnvironment
import joy.pinyintone.core.research.ResearchLexicon
import joy.pinyintone.core.research.ResearchMaterials
import joy.pinyintone.core.research.SurveyForm
import joy.pinyintone.core.research.SurveyUIStrings
import joy.pinyintone.core.text.PinyinTones
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** 进程级依赖。没有 DI 框架：零第三方依赖（CLAUDE.md 禁令 5） */
class PinyintoneApp : Application() {

    /** 落库、上传等不随页面消失的后台工作 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val prefs: SharedPreferences by lazy { getSharedPreferences("pinyintone", Context.MODE_PRIVATE) }

    private fun asset(name: String): String = assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }

    /** 两端共用的语料（构建时从 PinYintone/Resources/Corpus 复制进 assets） */
    val corpus: Corpus by lazy { Corpus.parse(asset("lexemes.json")) }

    val database: AppDatabase by lazy { AppDatabase.open(this) }

    val practiceStore by lazy { PrefsPracticeStore(prefs) }

    /** 启动时查一次新版本（失败静默） */
    val updates by lazy { UpdateChecker(practiceStore, appScope) }

    /** 后端接口。正式包固定是线上地址；本地验证用 -Ppt.apiBaseUrl 另打一份 */
    val api by lazy { ApiClient(BuildConfig.API_BASE_URL) }

    /** 本机登录的账号（邮箱验证码或 Google）。没登录时为空，先出语言选择与登录页 */
    val accounts by lazy {
        AccountRepository(prefs, api, deviceID).also { repo ->
            repo.onAccountChanged = { account, signedIn ->
                research.activate(account?.accountKey)
                if (signedIn) research.markSignedIn()
                researchVersion.value++
                if (account != null) appScope.launch { onForeground() }
            }
        }
    }

    /** 练习记录上行同步：只传当前账号自己的记录 */
    val sync by lazy { SyncService(database, api, appScope) { accounts.current?.accountKey } }

    /** 练习记录落库：每条记下产生它的账号；写完就安排上传 */
    val recordSink by lazy {
        RoomRecordSink(database, appScope, accountKey = { accounts.current?.accountKey },
                       onSaved = { sync.scheduleSoon() })
    }

    /** 收藏的词（本机便利清单，不上传） */
    val savedWords by lazy {
        SavedWords(load = { prefs.getString("pt_saved_words", null) },
                   save = { prefs.edit().putString("pt_saved_words", it).apply() },
                   transliterate = { word ->
                       val pinyin = joy.pinyintone.app.text.ChineseText.pinyin(word)
                       pinyin to PinyinTones.toneSequence(pinyin)
                   })
    }

    /**
     * 研究采集。没登录、没参加、不在采集窗口内时，所有写入都是空操作（门禁在 core 的 ResearchGate）。
     * 研究身份按账号，不按设备（CLAUDE.md 禁令 22）。
     */
    val research: ResearchCore by lazy {
        val forms = SurveyForm.FORM_KEYS.associateWith { SurveyForm.parse(asset("surveys/$it.json")) }
        ResearchCore(
            storage = PrefsResearchStorage(this),
            transport = api,
            materials = ResearchMaterials(forms, SurveyUIStrings(asset("surveys/survey_ui_v1.json")),
                                          ResearchLexicon(asset("research_lexicon.json"))),
            env = ResearchEnvironment(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString(),
                                      BuildConfig.RESEARCH_TEST_CLIENT),
            uiLanguage = { AppLocale.current(this) },
            deviceID = { accounts.current?.deviceID },
            ensureAccountRegistered = { accounts.ensureRegistered() },
        ).also { core ->
            core.requestFlush = ::scheduleResearchFlush
            core.store.onChange = { researchVersion.value++ }
            core.activate(accounts.current?.accountKey)
        }
    }

    /** 研究状态变了就加一（界面据此重读首页的研究入口、设置里的状态） */
    val researchVersion = MutableStateFlow(0)
    val researchChanges: StateFlow<Int> get() = researchVersion

    private var researchFlushJob: Job? = null
    private val main = Handler(Looper.getMainLooper())

    /** 研究记录入队后稍等片刻合成一批上传，不为每一条各发一次请求 */
    fun scheduleResearchFlush() {
        main.post {
            if (researchFlushJob?.isActive == true) return@post
            researchFlushJob = appScope.launch {
                delay(1_500)
                research.uploader.flush()
            }
        }
    }

    /**
     * 回到前台、启动、联网恢复时做的同步：补送账号资料、刷新研究配置、上传练习记录与研究数据。
     * 业务记录与研究数据分开上报：研究链路有独立的同意校验，一方失败不拖住另一方。
     */
    suspend fun onForeground() {
        if (accounts.current == null) return
        accounts.syncRegistrationIfNeeded()
        research.config.refresh()
        researchVersion.value++
        sync.syncAll()
        research.uploader.flush()
        researchVersion.value++
    }

    override fun onCreate() {
        super.onCreate()
        sync.watchConnectivity(this) { appScope.launch { onForeground() } }
    }

    /**
     * 写进旧业务表 `deviceID` 的本机编号（每次安装一个）。只用于旧表兼容与纳入请求，
     * **不是研究身份**——研究身份按账号（CLAUDE.md 禁令 22）。
     */
    val deviceID: String by lazy {
        prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE_ID, it).apply()
        }
    }

    val recordContext by lazy {
        RecordContext(deviceID = deviceID, appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }

    private companion object {
        const val KEY_DEVICE_ID = "device_id"
    }
}
