package joy.pinyintone.app.research

import android.content.Context
import joy.pinyintone.core.research.ResearchStorage

/**
 * 研究状态与待传队列的落盘：每个账号的存储域是一个独立的 SharedPreferences 文件
 * （文件名是账号键的哈希，不含邮箱或 Google 用户号本身）。
 */
class PrefsResearchStorage(private val context: Context) : ResearchStorage {

    private fun prefs(domain: String) = context.getSharedPreferences(domain, Context.MODE_PRIVATE)

    override fun read(domain: String, key: String): String? = prefs(domain).getString(key, null)

    override fun write(domain: String, key: String, value: String?) {
        // commit 而不是 apply：待传队列与同意状态不能因为进程被杀而丢
        prefs(domain).edit().apply { if (value == null) remove(key) else putString(key, value) }.commit()
    }

    override fun clearDomain(domain: String) {
        prefs(domain).edit().clear().commit()
        context.deleteSharedPreferences(domain)
    }
}
