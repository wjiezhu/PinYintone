package joy.pinyintone.core.practice

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.i
import joy.pinyintone.core.json.ints
import joy.pinyintone.core.json.long
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str
import joy.pinyintone.core.json.toJson
import java.util.UUID

/** 用户收藏的练习词条（本机的个人便利清单，不参与云端同步）。对应 Swift `SavedWord` */
data class SavedWord(
    val id: String,
    val word: String,
    val pinyin: String,
    val tones: List<Int>,
    val savedAt: Long,
    /** 历史最佳百分制得分（形成性反馈，不是能力等级） */
    val bestScore: Int? = null,
    val practiceCount: Int = 0,
    val lastPracticedAt: Long? = null,
)

/**
 * 收藏词条的本机存储。新收藏置顶，自动去重。对应 Swift `SavedWordsStore`。
 * @param load / save 读写一段 JSON 文本（App 里是 SharedPreferences）
 */
class SavedWords(
    private val load: () -> String?,
    private val save: (String) -> Unit,
    /** 汉字 → (拼音, 声调)。App 里用系统的汉字转拼音 */
    private val transliterate: (String) -> Pair<String, List<Int>>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var words: List<SavedWord> = decode(load())
        private set

    var onChange: (() -> Unit)? = null

    fun contains(word: String): Boolean = words.any { it.word == word.trim() }

    fun add(word: String) {
        val trimmed = word.trim()
        if (trimmed.isEmpty() || contains(trimmed)) return
        val (pinyin, tones) = transliterate(trimmed)
        words = listOf(SavedWord(UUID.randomUUID().toString(), trimmed, pinyin, tones, clock())) + words
        persist()
    }

    fun remove(word: String) {
        words = words.filter { it.word != word.trim() }
        persist()
    }

    /** 收藏 / 取消收藏切换 */
    fun toggle(word: String) { if (contains(word)) remove(word) else add(word) }

    /** 记录一次练习成绩（仅对已收藏的词生效）：更新最佳分、次数、时间 */
    fun recordPractice(word: String, score: Int) {
        val key = word.trim()
        if (words.none { it.word == key }) return
        words = words.map {
            if (it.word != key) it
            else it.copy(bestScore = maxOf(it.bestScore ?: 0, score), practiceCount = it.practiceCount + 1,
                         lastPracticedAt = clock())
        }
        persist()
    }

    private fun persist() {
        save(toJson(words.map {
            mapOf("id" to it.id, "word" to it.word, "pinyin" to it.pinyin, "tones" to it.tones,
                  "savedAt" to it.savedAt, "bestScore" to it.bestScore, "practiceCount" to it.practiceCount,
                  "lastPracticedAt" to it.lastPracticedAt)
        }))
        onChange?.invoke()
    }

    private fun decode(json: String?): List<SavedWord> = runCatching {
        (Json.parse(json ?: return emptyList()) as List<*>).map { raw ->
            val o = raw.obj()
            SavedWord(o["id"].str()!!, o["word"].str()!!, o["pinyin"].str() ?: "", o["tones"].ints(),
                      o["savedAt"].long(), o["bestScore"]?.i(), o["practiceCount"]?.i() ?: 0,
                      o["lastPracticedAt"]?.long())
        }
    }.getOrDefault(emptyList())
}
