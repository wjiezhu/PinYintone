package joy.pinyintone.core.research

/**
 * 研究接口的传输层。App 里用 HttpURLConnection 实现；测试里用假的。
 * 请求体与返回值都是 JSON 值（Map / List / String / 数字…），编解码在 core 里做，
 * 这样「发出去的字段名对不对」可以在 JVM 测试里逐字段核对。
 */
interface ResearchTransport {
    /** 发一个请求，返回解析后的 JSON。失败抛 [ResearchApiException]。**阻塞**，不要在主线程调 */
    fun request(method: String, path: String, query: Map<String, String> = emptyMap(), body: Any? = null): Any?
}

/** 研究接口的错误。区分「稍后重试有意义」与「重试也没用」。对应 Swift `ResearchAPIError` */
class ResearchApiException(
    /** HTTP 状态码；没连上、超时为 null */
    val status: Int?,
    /** 服务端给的 detail（形如 `no_active_consent：说明`） */
    val detail: String? = null,
    /** 响应解不出来（不是传输问题，重试也没用） */
    val malformed: Boolean = false,
    cause: Throwable? = null,
) : Exception(detail ?: "research api error ($status)", cause) {

    /**
     * 稍后原样重试是否可能成功：传输失败、5xx、超时与限流可以重试；
     * 其余 4xx 是服务端对**这份数据**的明确拒绝，重试只会得到同样的回答。
     */
    val isRetryable: Boolean get() = when {
        malformed -> false
        status == null -> true
        else -> status >= 500 || status == 408 || status == 429
    }

    /** 服务端拒绝时给出的机读原因（`detail` 冒号前的部分），如 `no_active_consent` */
    val reasonCode: String? get() = detail?.split('：', ':')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}
