package joy.pinyintone.app.text

import android.icu.text.BreakIterator
import android.icu.text.Transliterator
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import joy.pinyintone.core.text.PinyinTones
import java.util.Locale

/**
 * 中文分词与汉字转拼音：只用系统自带的 ICU（零第三方 NLP 库，CLAUDE.md 禁令 5）。
 * 对应 iOS 的 `ChineseTokenizer`（NLTokenizer）与 `PinyinConverter`（CFStringTransform）。
 *
 * 汉字转拼音的 `Transliterator` 是 Android 10（API 29）才有的，所以**自由文本关卡只在 Android 10+ 提供**；
 * 更早的系统上首页那一格打开后说明原因（[isSupported]）。
 */
object ChineseText {

    /** 这台手机能不能做自由文本练习 */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** 「今天天气很好」→ ["今天", "天气", "很", "好"]（去掉空白与纯标点） */
    fun tokenize(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val it = BreakIterator.getWordInstance(Locale.SIMPLIFIED_CHINESE)
        it.setText(text)
        val out = ArrayList<String>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            out.add(text.substring(start, end))
            start = end
            end = it.next()
        }
        return PinyinTones.keepWordTokens(out)
    }

    /** 汉字转带声调拼音，音节间以空格分开：「今天」→ "jīn tiān"。Android 10 以下返回空串 */
    fun pinyin(hanzi: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ""
        return transliterator().transliterate(hanzi).trim().replace(Regex("\\s+"), " ")
    }

    private var cached: Transliterator? = null

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun transliterator(): Transliterator =
        cached ?: Transliterator.getInstance("Han-Latin").also { cached = it }

    /** 声调序列（1–4，轻声 = 5） */
    fun tones(hanzi: String): List<Int> = PinyinTones.toneSequence(pinyin(hanzi))
}
