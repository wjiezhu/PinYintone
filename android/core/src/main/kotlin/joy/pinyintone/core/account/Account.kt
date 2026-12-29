package joy.pinyintone.core.account

import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.long
import joy.pinyintone.core.json.obj
import joy.pinyintone.core.json.str
import joy.pinyintone.core.json.strings
import joy.pinyintone.core.json.toJson
import java.security.MessageDigest
import java.util.Base64

/**
 * 本机登录的学生账号。对应 Swift `UserProfile`（学生部分；Android 这一版没有教师端）。
 *
 * 登录身份 = (登录方式, 该方式下的用户号)，由**服务端**验证：邮箱登录验验证码，Google 登录验 ID token。
 * 本机只记「现在登录的是谁」，用来把研究状态与待传记录按账号分开（CLAUDE.md 禁令 22）。
 */
data class Account(
    /** "email" / "google" */
    val provider: String,
    /**
     * 本机用来区分账号的键：`email:<规范化邮箱的 SHA-256>` 或 `google:<sub>`。
     * 研究状态的存储域、练习记录的归属都按它分。**不是设备号**。
     */
    val accountKey: String,
    /** 写进旧业务表 `deviceID` 的本机编号（每次安装一个）。只用于旧表兼容与纳入请求 */
    val deviceID: String,
    val nickname: String?,
    /** 会说的语言（`SpokenLanguage` 的原始值，多选）。母语迁移分析用 */
    val spokenLanguages: List<String>,
    /** 登录时的系统语言码（旧字段，保留兼容） */
    val nativeLanguage: String?,
    /** 邮箱登录时用来显示在设置里的邮箱；Google 登录为该账号的邮箱（有的话）。只存本机 */
    val displayEmail: String?,
    val signedInAt: Long,
) {
    fun toJsonString(): String = toJson(mapOf(
        "provider" to provider, "accountKey" to accountKey, "deviceID" to deviceID, "nickname" to nickname,
        "spokenLanguages" to spokenLanguages, "nativeLanguage" to nativeLanguage,
        "displayEmail" to displayEmail, "signedInAt" to signedInAt,
    ))

    /** 后端关心的字段变了才需要重送（改名、改语言） */
    val registrationFingerprint: String get() =
        listOf(deviceID, accountKey, nickname.orEmpty(), spokenLanguages.joinToString(","),
               nativeLanguage.orEmpty()).joinToString("|")

    /**
     * 补送 / 改名用的 `/student/register` 请求体：不带凭证。服务端只认这台设备之前已用同一身份
     * 验证过的登录（见 backend `identity.py`）。
     */
    fun registrationBody(identityToken: String? = null): Map<String, Any?> = mapOf(
        "deviceID" to deviceID, "role" to "student", "provider" to provider,
        "identityToken" to identityToken, "nickname" to nickname,
        "nativeLanguage" to nativeLanguage, "spokenLanguages" to spokenLanguages,
    )

    companion object {
        const val EMAIL = "email"
        const val GOOGLE = "google"

        fun fromJsonString(text: String): Account? = runCatching {
            val o = Json.parse(text).obj()
            Account(o["provider"].str()!!, o["accountKey"].str()!!, o["deviceID"].str()!!,
                    o["nickname"].str(), o["spokenLanguages"].strings(), o["nativeLanguage"].str(),
                    o["displayEmail"].str(), o["signedInAt"]?.long() ?: 0)
        }.getOrNull()

        /** 邮箱登录的本机账号键。规范化与服务端相同：去首尾空格、转小写，不做别的 */
        fun emailAccountKey(email: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(normalizeEmail(email).toByteArray())
            return "email:" + digest.joinToString("") { "%02x".format(it) }
        }

        fun googleAccountKey(subject: String): String = "google:$subject"
    }
}

/** 邮箱格式的端侧检查：与服务端 `email_login.normalize_email` 相同的规则，先拦掉明显写错的 */
fun normalizeEmail(raw: String): String = raw.trim().lowercase()

private val EMAIL_RE = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

fun isPlausibleEmail(raw: String): Boolean {
    val email = normalizeEmail(raw)
    return email.length <= 254 && EMAIL_RE.matches(email)
}

/** `/student/email/login` 的请求体 */
fun emailLoginBody(email: String, code: String, deviceID: String, nickname: String?,
                   nativeLanguage: String?, spokenLanguages: List<String>): Map<String, Any?> = mapOf(
    "email" to normalizeEmail(email), "code" to code.trim(), "deviceID" to deviceID, "role" to "student",
    "nickname" to nickname, "nativeLanguage" to nativeLanguage, "spokenLanguages" to spokenLanguages,
)

/**
 * 登录接口的失败。`code` 是服务端 detail 冒号前的机读原因（如 `email_code_invalid`）；
 * 没连上服务器时为 [NETWORK]。界面按它给一句看得懂、说明下一步的话。
 */
class LoginException(val code: String, val retryAfterSeconds: Int? = null, cause: Throwable? = null) :
    Exception(code, cause) {
    companion object {
        const val NETWORK = "network"

        /** 从服务端的 detail（`<code>：<说明>`）取机读原因 */
        fun codeOf(detail: String?, status: Int): String =
            detail?.split('：', ':')?.firstOrNull()?.trim()?.takeIf { it.matches(Regex("[a-z_]+")) }
                ?: "http_$status"
    }
}

/** 学习者会说的语言（多选）。原始值随注册上报，与 iOS `SpokenLanguage` 相同，**勿改已有值** */
enum class SpokenLanguage(val raw: String) {
    DARIJA("darija"), FRENCH("french"), ARABIC("arabic"), AMAZIGH("amazigh"),
    ENGLISH("english"), SPANISH("spanish"), ITALIAN("italian"), OTHER("other");

    /** 界面文字的键（两端共用的 Localizable.strings） */
    val localizationKey: String get() = "lang_$raw"

    companion object {
        /** 展示顺序：摩洛哥学习者的常见语言优先（与 iOS `displayOrder` 相同） */
        val DISPLAY_ORDER = listOf(DARIJA, FRENCH, ARABIC, AMAZIGH, ENGLISH, SPANISH, ITALIAN, OTHER)
    }
}

/**
 * 从 Google ID token（JWT）里取 `sub` 与 `email`，**只用来在本机区分账号**。
 * 这里不验签——验签在服务端做，服务端只认它自己验出来的用户号。
 */
fun googleIdentityOf(idToken: String): Pair<String, String?>? = runCatching {
    val payload = idToken.split('.')[1]
    val json = String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8)
    val o = Json.parse(json).obj()
    o["sub"].str()!! to o["email"].str()
}.getOrNull()
