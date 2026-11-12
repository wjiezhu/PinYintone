package joy.pinyintone.core.text

import java.text.Normalizer

/**
 * 从带声调符号的拼音里取声调序列（1–4，轻声 = 5）。对应 Swift `PinyinConverter.toneSequence`。
 *
 * 汉字 → 拼音这一步在各平台用系统自带的转写（iOS：CFStringTransform；Android：ICU Transliterator，
 * API 29+），不在这里；这里只做与平台无关的「拼音 → 声调」。
 */
object PinyinTones {

    /** "jīn tiān" → [1, 1]。按空白分音节 */
    fun toneSequence(pinyin: String): List<Int> =
        pinyin.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map(::toneOf)

    /**
     * 单个音节的声调：看分解后的组合符号。
     * ˉ U+0304 = 1 / ´ U+0301 = 2 / ˇ U+030C = 3 / ` U+0300 = 4 / 没有 = 5（轻声）
     */
    fun toneOf(syllable: String): Int {
        for (ch in Normalizer.normalize(syllable, Normalizer.Form.NFD)) {
            when (ch.code) {
                0x0304 -> return 1
                0x0301 -> return 2
                0x030C -> return 3
                0x0300 -> return 4
            }
        }
        return 5
    }

    /**
     * 过滤分词结果：去掉空白与纯标点的片段（对应 Swift `ChineseTokenizer` 的过滤条件）。
     * 分词本身用系统的 BreakIterator，在 App 里。
     */
    fun keepWordTokens(tokens: List<String>): List<String> =
        tokens.map { it.trim() }.filter { t -> t.isNotEmpty() && t.any { Character.isLetterOrDigit(it) } }
}
