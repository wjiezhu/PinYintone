package joy.pinyintone.app.locale

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * App 内选择的界面语言。对应 iOS `LocalizationManager`。
 *
 * 语言是学习者**在 App 里选的**，不是系统区域：研究记录里的语言（同意文本、问卷、事件）都取这里的值。
 * 不引 AppCompat：在 Activity 的 `attachBaseContext` 里把所选语言套到资源上，换语言后重建 Activity。
 */
object AppLocale {

    /** 受支持的语言（代码 → 用它自己的文字写的名字）。顺序与 iOS 相同 */
    val SUPPORTED: List<Pair<String, String>> = listOf(
        "fr" to "Français", "zh" to "中文", "en" to "English", "ar" to "العربية",
        "es" to "Español", "it" to "Italiano",
    )

    private const val PREFS = "pinyintone"
    // 键名沿用 iOS 的 UserDefaults 键
    private const val KEY_LANGUAGE = "pt_app_language"
    private const val KEY_CHOSEN = "pt_language_chosen"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 当前界面语言代码（zh / en / fr / ar / es / it）。没选过时取系统首选语言，不在支持之列就用法语 */
    fun current(context: Context): String =
        prefs(context).getString(KEY_LANGUAGE, null)?.takeIf { code -> SUPPORTED.any { it.first == code } }
            ?: systemDefault(context)

    private fun systemDefault(context: Context): String {
        // 系统语言要从未被我们改写过的配置里取
        val system = android.content.res.Resources.getSystem().configuration.locales[0].language
        return if (SUPPORTED.any { it.first == system }) system else "fr"
    }

    /** 首次使用是否已经选过语言（没选过先出语言选择页） */
    fun isChosen(context: Context): Boolean = prefs(context).getBoolean(KEY_CHOSEN, false)

    /** 选定语言。调用方随后重建 Activity 让它生效 */
    fun set(context: Context, code: String) {
        if (SUPPORTED.none { it.first == code }) return
        prefs(context).edit().putString(KEY_LANGUAGE, code).putBoolean(KEY_CHOSEN, true).apply()
    }

    fun locale(code: String): Locale = when (code) {
        "zh" -> Locale.SIMPLIFIED_CHINESE
        else -> Locale(code)
    }

    /** 在 `attachBaseContext` 里调用：返回资源已换成所选语言的 Context */
    fun wrap(base: Context): Context {
        val locale = locale(current(base))
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
