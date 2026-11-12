package joy.pinyintone.app.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import joy.pinyintone.app.data.AppDatabase
import joy.pinyintone.app.net.ApiClient
import joy.pinyintone.core.json.toJson
import joy.pinyintone.core.sync.SyncPayloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * 练习记录上行同步（`POST /api/sync/session | aspiration | freetext`）。对应 iOS `SyncService`。
 *
 * - **只传当前登录账号自己的记录**：登录之前产生的（accountKey 为空）永远不传，
 *   也不会算到后来登录的人名下；换了账号，上一个人没传完的留在本机，等他回来再传。
 * - 练完立刻异步上报；失败保持 `synced = false`，回到前台、联网恢复、下次启动时重试。
 * - 学生不绑定班级：`classCode` 恒为 null，进「未绑定班级」池（CLAUDE.md 禁令 4）。
 * - 研究数据走另一条通道（`ResearchUploader`），有独立的同意校验，一方失败不拖住另一方。
 */
class SyncService(
    private val db: AppDatabase,
    private val api: ApiClient,
    private val scope: CoroutineScope,
    private val accountKey: () -> String?,
) {
    private val mutex = Mutex()
    private var pending: Job? = null

    /** 记录刚落库：稍等片刻合成一批再传（同一次练习前后脚会落好几条） */
    fun scheduleSoon() {
        if (pending?.isActive == true) return
        pending = scope.launch {
            delay(1_500)
            syncAll()
        }
    }

    fun syncNow() { scope.launch { syncAll() } }

    /** 依次同步三类记录。返回本次送达的条数 */
    suspend fun syncAll(): Int = mutex.withLock {
        val owner = accountKey() ?: return 0
        var sent = 0
        // 声调记录
        val tone = db.records().unsynced(owner)
        val toneDone = tone.filter { post("api/sync/session", it.toRecord().toDtoJson()) }.map { it.id }
        if (toneDone.isNotEmpty()) db.records().markSynced(toneDone)
        sent += toneDone.size
        // 送气记录
        val asp = db.aspirations().unsynced(owner)
        val aspDone = asp.filter { post("api/sync/aspiration", toJson(SyncPayloads.aspiration(it.toRecord()))) }
            .map { it.id }
        if (aspDone.isNotEmpty()) db.aspirations().markSynced(aspDone)
        sent += aspDone.size
        // 自由文本记录
        val free = db.freeTexts().unsynced(owner)
        val freeDone = free.filter { post("api/sync/freetext", toJson(SyncPayloads.freeText(it.toRecord()))) }
            .map { it.id }
        if (freeDone.isNotEmpty()) db.freeTexts().markSynced(freeDone)
        sent += freeDone.size
        sent
    }

    /** 发一条。成功（后端返回 2xx）才算送达；其余保留，下次重试 */
    private fun post(path: String, json: String): Boolean = try {
        api.callRaw("POST", path, json).isSuccess
    } catch (e: IOException) {
        false
    }

    /** 联网恢复时补传（只在「从不通变成通」时触发一次） */
    fun watchConnectivity(context: Context, onOnline: () -> Unit) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { onOnline() }
            })
        }
    }

    /** 当前账号还有没有没传上去的练习记录（设置页显示用） */
    suspend fun pendingCount(): Int {
        val owner = accountKey() ?: return 0
        return db.records().unsynced(owner).size + db.aspirations().unsynced(owner).size +
            db.freeTexts().unsynced(owner).size
    }
}
