package joy.pinyintone.app.net

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str
import joy.pinyintone.core.json.toJson
import joy.pinyintone.core.research.ResearchApiException
import joy.pinyintone.core.research.ResearchTransport
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 后端接口的传输层：HttpURLConnection + core 里的 JSON 读写，不引任何网络库。
 * 对应 iOS `APIClient` 的请求部分；路径与字段名与 iOS 完全相同（两端进同一个后端）。
 *
 * 全部**阻塞**，调用方在后台线程用。地址来自 `BuildConfig.API_BASE_URL`：
 * 正式包固定是线上地址，本地验证用 `-Ppt.apiBaseUrl` 另打一份。
 */
class ApiClient(private val baseUrl: String) : ResearchTransport {

    class Response(val status: Int, val body: String, val retryAfterSeconds: Int?) {
        val isSuccess: Boolean get() = status in 200..299
        /** 服务端 `{"detail": "..."}` 里的说明（形如 `email_code_invalid：还可以再试 4 次`） */
        val detail: String? get() = runCatching { Json.parse(body).obj()["detail"].str() }.getOrNull()
        fun json(): Any? = Json.parse(body)
    }

    /** 发一个请求。没连上、超时抛 [IOException]；连上了就返回，状态码由调用方判断 */
    @Throws(IOException::class)
    fun call(method: String, path: String, query: Map<String, String> = emptyMap(), body: Any? = null,
             timeoutMs: Int = TIMEOUT_MS): Response =
        callRaw(method, path, body?.let(::toJson), query, timeoutMs)

    /** 同 [call]，请求体是已经写好的 JSON 文本 */
    @Throws(IOException::class)
    fun callRaw(method: String, path: String, jsonBody: String?, query: Map<String, String> = emptyMap(),
                timeoutMs: Int = TIMEOUT_MS): Response {
        val qs = if (query.isEmpty()) "" else query.entries.joinToString("&", "?") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val conn = URL("${baseUrl.trimEnd('/')}/${path.trimStart('/')}$qs").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                val bytes = jsonBody.toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return Response(status, text, conn.getHeaderField("Retry-After")?.toIntOrNull())
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 研究接口：把「传输失败」与「服务端明确拒绝」分开（[ResearchApiException]），
     * 上传队列据此决定是稍后重试还是放弃这条。
     */
    override fun request(method: String, path: String, query: Map<String, String>, body: Any?): Any? {
        val response = try {
            call(method, path, query, body)
        } catch (e: IOException) {
            throw ResearchApiException(status = null, cause = e)
        }
        if (!response.isSuccess) throw ResearchApiException(response.status, response.detail)
        return try {
            response.json()
        } catch (e: RuntimeException) {
            throw ResearchApiException(response.status, malformed = true, cause = e)
        }
    }

    private companion object {
        // Render 免费实例闲置会休眠，唤醒要几十秒
        const val TIMEOUT_MS = 30_000
    }
}
