package joy.pinyintone.app.account

import android.content.SharedPreferences
import joy.pinyintone.app.net.ApiClient
import joy.pinyintone.core.account.Account
import joy.pinyintone.core.account.LoginException
import joy.pinyintone.core.account.emailLoginBody
import joy.pinyintone.core.account.googleIdentityOf
import joy.pinyintone.core.account.normalizeEmail
import joy.pinyintone.core.json.i
import joy.pinyintone.core.json.obj
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.Locale

/**
 * 本机账号：登录、补送资料、改名、退出、删除。对应 iOS `UserManager`（学生部分）。
 *
 * 登录身份由**服务端**验证：邮箱登录验验证码，Google 登录验 ID token。服务端确认之前本机没有账号——
 * 与 iOS 的 Apple 登录不同（那边系统已经验证了身份，可以先进首页再补送）。
 *
 * 带网络请求的方法全部**阻塞**，调用方在后台线程用。
 */
class AccountRepository(
    private val prefs: SharedPreferences,
    private val api: ApiClient,
    /** 写进旧业务表 `deviceID` 的本机编号（每次安装一个） */
    private val deviceID: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _account = MutableStateFlow(prefs.getString(KEY_ACCOUNT, null)?.let(Account::fromJsonString))
    val account: StateFlow<Account?> = _account

    val current: Account? get() = _account.value

    /** 账号变了（登录、退出、删除）。研究状态、上传队列据此切换。在调用登录 / 退出的线程上回调 */
    var onAccountChanged: ((Account?, signedIn: Boolean) -> Unit)? = null

    class CodeTicket(val expiresInSeconds: Int, val resendAfterSeconds: Int)

    /** 给邮箱发 6 位验证码。不管这个邮箱有没有注册过，服务端的回答都一样 */
    @Throws(LoginException::class)
    fun requestEmailCode(email: String): CodeTicket {
        val response = post("student/email/request-code", mapOf("email" to normalizeEmail(email)))
        val o = runCatching { response.json().obj() }.getOrNull()
        return CodeTicket(o?.get("expiresInSeconds")?.i() ?: 600, o?.get("resendAfterSeconds")?.i() ?: 60)
    }

    /** 用邮箱验证码登录。成功后本机才有账号 */
    @Throws(LoginException::class)
    fun loginWithEmail(email: String, code: String, nickname: String?, spokenLanguages: List<String>) {
        val native = systemLanguage()
        post("student/email/login",
             emailLoginBody(email, code, deviceID, nickname.clean(), native, spokenLanguages))
        signIn(Account(
            provider = Account.EMAIL, accountKey = Account.emailAccountKey(email), deviceID = deviceID,
            nickname = nickname.clean(), spokenLanguages = spokenLanguages, nativeLanguage = native,
            displayEmail = normalizeEmail(email), signedInAt = clock()))
    }

    /**
     * 用 Google ID token 登录（Credential Manager 拿到的）。服务端验签并以其中的用户号为准；
     * 这里读出 `sub` 只为了在本机区分账号。
     */
    @Throws(LoginException::class)
    fun loginWithGoogle(idToken: String, nickname: String?, spokenLanguages: List<String>) {
        val (subject, email) = googleIdentityOf(idToken) ?: throw LoginException("identity_token_invalid")
        val account = Account(
            provider = Account.GOOGLE, accountKey = Account.googleAccountKey(subject), deviceID = deviceID,
            nickname = nickname.clean(), spokenLanguages = spokenLanguages, nativeLanguage = systemLanguage(),
            displayEmail = email, signedInAt = clock())
        post("student/register", account.registrationBody(identityToken = idToken))
        signIn(account)
    }

    private fun signIn(account: Account) {
        save(account)
        // 服务端刚刚确认过这份资料
        prefs.edit().putString(KEY_REGISTERED, account.registrationFingerprint).apply()
        _account.value = account
        onAccountChanged?.invoke(account, true)
    }

    /**
     * 资料改了（改名）但还没送到后端的，补送一次。不带凭证：服务端认这台设备之前已验证过的同一身份。
     * 失败不抛——下次回到前台再试。
     */
    fun syncRegistrationIfNeeded() {
        val account = current ?: return
        if (prefs.getString(KEY_REGISTERED, null) == account.registrationFingerprint) return
        pushRegistration(account)
    }

    /** 纳入研究之前调用：确保服务端有这个账号（纳入接口按它去重）。失败不抛 */
    fun ensureRegistered() {
        current?.let(::pushRegistration)
    }

    private fun pushRegistration(account: Account) {
        val ok = runCatching { api.call("POST", "student/register", body = account.registrationBody()).isSuccess }
            .getOrDefault(false)
        if (ok) prefs.edit().putString(KEY_REGISTERED, account.registrationFingerprint).apply()
    }

    /** 修改显示名。留空 = 不填名字。后端不可达时本机已改好，回到前台时补送 */
    fun updateNickname(newName: String?) {
        val account = current ?: return
        val resolved = newName.clean()
        if (resolved == account.nickname) return
        val next = account.copy(nickname = resolved)
        save(next)
        _account.value = next
        pushRegistration(next)
    }

    /**
     * 退出登录 / 切换账号：清掉本机账号，回到登录页。不清语言偏好。
     * 这个账号的研究状态、待传队列、练习记录都留在它自己名下，等它重新登录时接着用；
     * 下一个登录的人看不到也用不到（CLAUDE.md 禁令 22）。
     */
    fun logout() {
        prefs.edit().remove(KEY_ACCOUNT).remove(KEY_REGISTERED).apply()
        _account.value = null
        onAccountChanged?.invoke(null, false)
    }

    /**
     * 删除账号：先删服务端，成功后才清本机——失败时抛错，不给人「已删除」的错觉。
     * 也是研究伦理上的「撤回同意」通道：服务端同时把该账号记为退出研究。
     * @param purgeLocal 服务端删除成功后清掉这个账号在本机的练习记录与研究状态
     */
    @Throws(LoginException::class)
    fun deleteAccount(purgeLocal: (Account) -> Unit) {
        val account = current ?: return
        val response = try {
            api.call("DELETE", "student/account", query = mapOf("deviceID" to account.deviceID))
        } catch (e: IOException) {
            throw LoginException(LoginException.NETWORK, cause = e)
        }
        if (!response.isSuccess) throw LoginException(LoginException.codeOf(response.detail, response.status))
        purgeLocal(account)
        prefs.edit().remove(KEY_ACCOUNT).remove(KEY_REGISTERED).apply()
        _account.value = null
        onAccountChanged?.invoke(null, false)
    }

    private fun post(path: String, body: Map<String, Any?>): ApiClient.Response {
        val response = try {
            api.call("POST", path, body = body)
        } catch (e: IOException) {
            throw LoginException(LoginException.NETWORK, cause = e)
        }
        if (!response.isSuccess) {
            throw LoginException(LoginException.codeOf(response.detail, response.status),
                                 response.retryAfterSeconds)
        }
        return response
    }

    private fun save(account: Account) {
        prefs.edit().putString(KEY_ACCOUNT, account.toJsonString()).apply()
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    /** 登录时的**系统**语言码（旧字段 `nativeLanguage`，与 iOS 的 `Locale.current` 相同口径） */
    private fun systemLanguage(): String? =
        android.content.res.Resources.getSystem().configuration.locales[0].language.takeIf { it.isNotEmpty() }
            ?: Locale.getDefault().language

    private companion object {
        const val KEY_ACCOUNT = "pt_account"
        /** 已送达后端的那份资料的指纹 */
        const val KEY_REGISTERED = "pt_registered_profile"
    }
}
