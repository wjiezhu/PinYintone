package joy.pinyintone.app.account

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import joy.pinyintone.app.BuildConfig

/**
 * Google 登录（Credential Manager）。只在两件事都成立时可用：
 * - 构建时给了 Web client id（`-Ppt.googleServerClientId`）；
 * - 这台手机有可用的 Google Play 服务（中国大陆的手机多半没有）。
 * 不可用时登录页不显示 Google 按钮，邮箱验证码登录对所有手机都可用。
 *
 * ID token 只交给后端验签；后端的 `GOOGLE_CLIENT_IDS` 里要有同一个 Web client id。
 */
object GoogleSignIn {

    sealed class Result {
        data class Token(val idToken: String) : Result()
        /** 用户自己关掉了选择账号的框：不算错误，停在登录页 */
        object Cancelled : Result()
        object Failed : Result()
    }

    fun isAvailable(context: Context): Boolean =
        BuildConfig.GOOGLE_SERVER_CLIENT_ID.isNotEmpty() && hasPlayServices(context)

    /** 有没有启用着的 Google Play 服务。只查系统里装没装、启没启用，不为此引 play-services-base */
    private fun hasPlayServices(context: Context): Boolean = runCatching {
        context.packageManager.getApplicationInfo("com.google.android.gms", 0).enabled
    }.getOrDefault(false)

    /** 弹出 Google 的选择账号框，拿 ID token。在界面协程里调（挂起，不阻塞） */
    suspend fun signIn(activity: Activity): Result {
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_SERVER_CLIENT_ID).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(activity).getCredential(activity, request).credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                Result.Token(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else Result.Failed
        } catch (e: GetCredentialCancellationException) {
            Result.Cancelled
        } catch (e: GetCredentialException) {
            Result.Failed
        } catch (e: RuntimeException) {
            // 解析凭证失败等
            Result.Failed
        }
    }
}
