package joy.pinyintone.app.ui.onboarding

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.R
import joy.pinyintone.app.account.GoogleSignIn
import joy.pinyintone.app.locale.AppLocale
import joy.pinyintone.app.ui.common.BackTopBar
import joy.pinyintone.app.ui.common.BrandWordmark
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.ltr
import joy.pinyintone.app.ui.common.EntryRow
import joy.pinyintone.app.ui.common.Footnote
import joy.pinyintone.app.ui.common.GroupTitle
import joy.pinyintone.app.ui.common.PlainButton
import joy.pinyintone.app.ui.common.PrimaryButton
import joy.pinyintone.app.ui.common.SecondaryButton
import joy.pinyintone.app.ui.practice.SectionTitle
import joy.pinyintone.app.ui.practice.StatusKind
import joy.pinyintone.app.ui.practice.StatusLabel
import joy.pinyintone.app.ui.theme.Pt
import joy.pinyintone.core.account.LoginException
import joy.pinyintone.core.account.SpokenLanguage
import joy.pinyintone.core.account.isPlausibleEmail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首次使用的第一步：选择界面语言（需求 R02：选语言 → 登录 → 直接进练习）。对应 iOS `OnboardingFlowView`。
 *
 * 这里刻意不做两件事：**不申请麦克风权限**（首次实际录音前再申请，那时用途说明能用他看得懂的语言呈现）；
 * **不邀请参加研究**（先有账号、先能练习；参加研究是登录之后的自愿入口）。
 */
@Composable
fun LanguageScreen(onChosen: (String) -> Unit) {
    val c = Pt.colors
    Column(
        Modifier.fillMaxSize().background(c.background).systemBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.pageMargin).padding(bottom = Dimens.xl),
        verticalArrangement = Arrangement.spacedBy(Dimens.xl),
    ) {
        BrandWordmark(Modifier.padding(top = Dimens.xl))
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
            SectionTitle(stringResource(R.string.onboarding_language_title))
            LanguageChoiceList(current = null, onChosen = onChosen)
        }
    }
}

/**
 * 界面语言，各一行。每种语言用它自己的文字写名字——看不懂当前界面语言的人也认得出自己的那一行。
 * @param current 要标出的当前语言；首次选择时为 null（那时还没有「当前」可言）
 */
@Composable
fun LanguageChoiceList(current: String?, onChosen: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
        for ((code, label) in AppLocale.SUPPORTED) {
            val selected = current == code
            EntryRow(label, onClick = { onChosen(code) }, selected = selected,
                     trailing = if (selected) Icons.Filled.Check else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                     modifier = Modifier.semantics { this.selected = selected }, tag = "language.$code")
        }
    }
}

/** 登录前、或在设置里改界面语言（选错了语言的人不该被困在看不懂的页面上） */
@Composable
fun LanguagePickerScreen(onBack: () -> Unit, onChosen: (String) -> Unit) {
    val context = LocalContext.current
    Scaffold(containerColor = Pt.colors.background,
             topBar = { BackTopBar(stringResource(R.string.settings_language), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                   .padding(horizontal = Dimens.pageMargin, vertical = Dimens.l)) {
            LanguageChoiceList(current = AppLocale.current(context), onChosen = onChosen)
        }
    }
}

/**
 * 登录。对应 iOS `StudentSignupView`，登录方式换成 Android 上可用的两种：
 * - **Google**：只在这台手机有 Google Play 服务、且构建时给了 client id 时出现；
 * - **邮箱验证码**：所有手机都能用（中国大陆的手机多半没有 Google 服务）。
 *
 * 名字可选；会说的语言多选（母语迁移分析用）。登录身份由服务端验证，服务端确认后才进首页。
 * 登录不等于参加研究——研究是登录之后首页与设置里的自愿入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginScreen(onChangeLanguage: () -> Unit) {
    val c = Pt.colors
    val context = LocalContext.current
    val app = context.applicationContext as PinyintoneApp
    val scope = rememberCoroutineScope()

    var nickname by rememberSaveable { mutableStateOf("") }
    var languages by rememberSaveable { mutableStateOf(listOf<String>()) }
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    /** 验证码已发到这个邮箱（进入「输入验证码」这一步） */
    var codeSentTo by rememberSaveable { mutableStateOf<String?>(null) }
    var resendIn by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val googleAvailable = remember { GoogleSignIn.isAvailable(context) }

    // 重发倒计时
    LaunchedEffect(resendIn > 0) {
        while (resendIn > 0) { delay(1000); resendIn -= 1 }
    }

    fun fail(e: LoginException) {
        error = context.getString(loginErrorMessage(e.code), e.retryAfterSeconds ?: 60)
        if (e.code == "email_code_cooldown") resendIn = e.retryAfterSeconds ?: 60
        // 验证码过期或试错太多：只能重新获取
        if (e.code == "email_code_expired" || e.code == "email_code_attempts_exceeded") code = ""
    }

    fun sendCode() {
        if (!isPlausibleEmail(email)) { error = context.getString(R.string.login_err_email_invalid); return }
        error = null
        busy = true
        scope.launch {
            try {
                val ticket = withContext(Dispatchers.IO) { app.accounts.requestEmailCode(email) }
                codeSentTo = email.trim()
                code = ""
                resendIn = ticket.resendAfterSeconds
            } catch (e: LoginException) {
                fail(e)
                // 60 秒内重复点：上一个验证码仍然有效，直接进输入这一步
                if (e.code == "email_code_cooldown" && codeSentTo == null) codeSentTo = email.trim()
            }
            busy = false
        }
    }

    fun verify() {
        val target = codeSentTo ?: return
        error = null
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { app.accounts.loginWithEmail(target, code, nickname, languages) }
            } catch (e: LoginException) {
                fail(e)
            }
            busy = false
        }
    }

    fun google() {
        val activity = context as? Activity ?: return
        error = null
        busy = true
        scope.launch {
            when (val result = GoogleSignIn.signIn(activity)) {
                is GoogleSignIn.Result.Token -> try {
                    withContext(Dispatchers.IO) { app.accounts.loginWithGoogle(result.idToken, nickname, languages) }
                } catch (e: LoginException) {
                    fail(e)
                }
                // 用户自己关掉了选择框：不算错误，停在本页
                GoogleSignIn.Result.Cancelled -> Unit
                GoogleSignIn.Result.Failed -> error = context.getString(R.string.login_err_google)
            }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(c.background).systemBarsPadding().imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.pageMargin).padding(bottom = Dimens.xl),
        verticalArrangement = Arrangement.spacedBy(Dimens.xl),
    ) {
        BrandWordmark(Modifier.padding(top = Dimens.xl))
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
            SectionTitle(stringResource(R.string.login_title))
            Text(stringResource(R.string.login_subtitle), color = c.textSecondary,
                 style = MaterialTheme.typography.bodyLarge)
        }

        Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
            GroupTitle(stringResource(R.string.login_nickname_label))
            OutlinedTextField(nickname, { nickname = it.take(60) }, Modifier.fillMaxWidth().testTag("login.nickname"),
                              placeholder = { Text(stringResource(R.string.signup_nickname_hint)) },
                              singleLine = true, enabled = !busy,
                              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
        }

        Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
            GroupTitle(stringResource(R.string.signup_languages_label))
            // 自适应换行的多选标签。不放国旗——语言不等于国家
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.s),
                    verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                for (lang in SpokenLanguage.DISPLAY_ORDER) {
                    val selected = lang.raw in languages
                    LanguageChip(stringResource(spokenLanguageLabel(lang)), selected, enabled = !busy) {
                        languages = if (selected) languages - lang.raw else languages + lang.raw
                    }
                }
            }
        }

        error?.let { StatusLabel(StatusKind.WARNING, it) }

        if (googleAvailable && codeSentTo == null) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                SecondaryButton(stringResource(R.string.login_google), ::google, enabled = !busy, tag = "login.google")
                Footnote(stringResource(R.string.login_or_email))
            }
        }

        val sentTo = codeSentTo
        if (sentTo == null) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                GroupTitle(stringResource(R.string.login_email_label))
                OutlinedTextField(email, { email = it.take(254) }, Modifier.fillMaxWidth().testTag("login.email"),
                                  placeholder = { Text("name@example.com") }, singleLine = true, enabled = !busy,
                                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email,
                                                                    imeAction = ImeAction.Done))
                Footnote(stringResource(R.string.login_email_note))
                PrimaryButton(stringResource(R.string.login_send_code), ::sendCode, enabled = email.isNotBlank(),
                              busy = busy, tag = "login.sendCode")
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                Text(stringResource(R.string.login_code_sent, ltr(sentTo)), color = c.textPrimary,
                     style = MaterialTheme.typography.bodyLarge)
                GroupTitle(stringResource(R.string.login_code_label))
                OutlinedTextField(code, { v -> code = v.filter(Char::isDigit).take(6) },
                                  Modifier.fillMaxWidth().testTag("login.code"), singleLine = true, enabled = !busy,
                                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword,
                                                                    imeAction = ImeAction.Done))
                PrimaryButton(stringResource(R.string.login_verify), ::verify, enabled = code.length == 6,
                              busy = busy, tag = "login.verify")
                if (resendIn > 0) {
                    Footnote(stringResource(R.string.login_resend_in, resendIn))
                } else {
                    PlainButton(stringResource(R.string.login_resend), ::sendCode, enabled = !busy, tag = "login.resend")
                }
                PlainButton(stringResource(R.string.login_change_email),
                            { codeSentTo = null; code = ""; error = null }, enabled = !busy,
                            tag = "login.changeEmail")
            }
        }

        PlainButton(stringResource(R.string.settings_language), onChangeLanguage, enabled = !busy,
                    tag = "login.language")
    }
}

/** 多选标签：选中用描边 + 对勾表示，不单靠颜色 */
@Composable
private fun LanguageChip(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = Pt.colors
    val shape = RoundedCornerShape(Dimens.radius)
    Row(
        Modifier.heightIn(min = Dimens.minTap).clip(shape)
            .background(if (selected) c.sageSurface else c.surface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) c.primary else c.border, shape)
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = Dimens.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
    ) {
        if (selected) Icon(Icons.Filled.Check, null, tint = c.primary)
        Text(text, color = if (selected) c.primary else c.textPrimary,
             fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
             style = MaterialTheme.typography.bodyMedium)
    }
}

private fun spokenLanguageLabel(lang: SpokenLanguage): Int = when (lang) {
    SpokenLanguage.DARIJA -> R.string.lang_darija
    SpokenLanguage.FRENCH -> R.string.lang_french
    SpokenLanguage.ARABIC -> R.string.lang_arabic
    SpokenLanguage.AMAZIGH -> R.string.lang_amazigh
    SpokenLanguage.ENGLISH -> R.string.lang_english
    SpokenLanguage.SPANISH -> R.string.lang_spanish
    SpokenLanguage.ITALIAN -> R.string.lang_italian
    SpokenLanguage.OTHER -> R.string.lang_other
}

/** 服务端的机读原因 → 一句看得懂、说明下一步的话（不把接口报错原样给人看） */
private fun loginErrorMessage(code: String): Int = when (code) {
    "email_invalid" -> R.string.login_err_email_invalid
    "email_code_format", "email_code_invalid" -> R.string.login_err_code_invalid
    "email_code_expired", "email_code_attempts_exceeded", "email_login_required" -> R.string.login_err_code_expired
    "email_code_cooldown" -> R.string.login_err_cooldown
    "email_code_rate_limited" -> R.string.login_err_rate_limited
    // 服务端还没配好发信（503 email_not_configured）：如实说「邮箱登录暂时不可用」
    "email_not_configured", "http_503" -> R.string.login_err_email_unavailable
    "email_send_failed" -> R.string.login_err_send_failed
    "identity_token_required", "identity_token_invalid", "identity_token_expired", "identity_token_audience",
    "identity_subject_mismatch", "identity_not_configured", "identity_provider_unavailable",
    "unsupported_provider" -> R.string.login_err_google
    LoginException.NETWORK -> R.string.login_err_network
    else -> R.string.login_err_generic
}
