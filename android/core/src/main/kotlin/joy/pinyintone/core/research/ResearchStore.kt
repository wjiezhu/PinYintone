package joy.pinyintone.core.research

import java.security.MessageDigest

/**
 * 研究状态与待传队列在本机的落盘位置。每个账号一个独立的存储域（domain），
 * 域名不含账号标识本身。App 里是按域名分开的 SharedPreferences 文件。
 */
interface ResearchStorage {
    fun read(domain: String, key: String): String?
    /** value 为 null = 删除这个键 */
    fun write(domain: String, key: String, value: String?)
    fun clearDomain(domain: String)
}

/**
 * 研究状态与待传队列的**按账号**持久化（需求 R05 / R07 / R08）。对应 Swift `ResearchStore.swift`。
 *
 * 当前没有登录账号时，存储域为空且**只读为空**——没有账号就没有研究状态，也不采集。
 * 上一个账号的状态与待传队列**留在它自己的存储域里**，不清除也不带走（CLAUDE.md 禁令 22）。
 *
 * 线程：所有读写都在 [lock] 下进行（界面线程改草稿、后台线程落上传回执会同时发生）。
 */
class ResearchStore(private val storage: ResearchStorage) {

    val lock = Any()

    @Volatile var state = ResearchState()
        private set

    /** 当前账号的存储键；未登录为 null */
    @Volatile var accountKey: String? = null
        private set

    private var domain: String? = null

    /** 状态变化后通知界面（在调用方线程上，锁外） */
    var onChange: (() -> Unit)? = null

    /** 换账号后各队列重新加载（由 [ResearchCore] 接上） */
    internal var onAccountSwitched: (() -> Unit)? = null

    /** 本账号研究数据在本机的存储域名。未登录为 null */
    val storageDomain: String? get() = domain

    /** 切到某个账号的研究状态。null = 未登录，没有研究状态 */
    fun activate(accountKey: String?) {
        synchronized(lock) {
            this.accountKey = accountKey
            if (accountKey == null) {
                domain = null
                state = ResearchState()
            } else {
                val name = domainName(accountKey)
                domain = name
                state = storage.read(name, KEY_STATE)?.let(ResearchState::fromJsonString) ?: ResearchState()
            }
            onAccountSwitched?.invoke()
        }
        onChange?.invoke()
    }

    /** 修改状态并落盘。没有账号时不做任何事。返回是否有变化 */
    fun update(mutate: (ResearchState) -> ResearchState): Boolean {
        val changed = synchronized(lock) {
            val d = domain ?: return false
            val next = mutate(state)
            if (next == state) return false
            state = next
            storage.write(d, KEY_STATE, next.toJsonString())
            true
        }
        if (changed) onChange?.invoke()
        return changed
    }

    /** 删除账号时抹掉该账号在本机的全部研究状态与队列 */
    fun purgeCurrentAccount() {
        synchronized(lock) { domain?.let(storage::clearDomain) }
        activate(null)
    }

    // ---------- 队列 ----------

    fun loadQueue(name: String): String? = synchronized(lock) { domain?.let { storage.read(it, "queue.$name") } }

    fun saveQueue(name: String, json: String?) {
        synchronized(lock) { domain?.let { storage.write(it, "queue.$name", json) } }
    }

    /** 被服务端明确拒收、不再重试的记录条数。不丢计数：调试与验收时要能看见 */
    fun addDeadLetters(count: Int, queue: String) {
        if (count <= 0) return
        synchronized(lock) {
            val d = domain ?: return
            val key = "dead.$queue"
            storage.write(d, key, ((storage.read(d, key)?.toIntOrNull() ?: 0) + count).toString())
        }
    }

    fun deadLetterCount(queue: String): Int =
        synchronized(lock) { domain?.let { storage.read(it, "dead.$queue")?.toIntOrNull() } ?: 0 }

    companion object {
        private const val KEY_STATE = "state"

        /** 存储域名不含账号标识本身：邮箱、Google 用户号不该出现在文件名里 */
        fun domainName(accountKey: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(accountKey.toByteArray(Charsets.UTF_8))
            return "pt.research." + digest.take(12).joinToString("") { "%02x".format(it) }
        }
    }
}
