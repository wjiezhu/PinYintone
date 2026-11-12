package joy.pinyintone.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import joy.pinyintone.app.BuildConfig
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.R
import joy.pinyintone.app.locale.AppLocale
import joy.pinyintone.app.ui.Route
import joy.pinyintone.app.ui.common.ActionRow
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.ltr
import joy.pinyintone.app.ui.common.Footnote
import joy.pinyintone.app.ui.common.GroupTitle
import joy.pinyintone.app.ui.common.GroupedCard
import joy.pinyintone.app.ui.common.ValueRow
import joy.pinyintone.app.ui.practice.TonePracticeViewModel
import joy.pinyintone.app.ui.theme.Pt
import joy.pinyintone.core.account.LoginException
import joy.pinyintone.core.practice.FeedbackStyle
import joy.pinyintone.core.research.ResearchConsentText
import joy.pinyintone.core.research.ResearchState.Participation
import joy.pinyintone.core.research.SurveyCenter
import joy.pinyintone.core.research.SurveyDisplayStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置（需求 U06）。对应 iOS `SettingsView`，按块组织：账号 · 语言与反馈 · 研究参与 · 帮助与问题反馈 · 账号操作。
 * 「退出研究」与「删除账号」是两件事，分在两块里，各有各的确认。Android 另有「诊断信息」（试用排查用）。
 */
@Composable
fun SettingsScreen(vm: TonePracticeViewModel, onOpen: (Route) -> Unit) {
    val c = Pt.colors
    val context = LocalContext.current
    val app = context.applicationContext as PinyintoneApp
    val scope = rememberCoroutineScope()
    val account by app.accounts.account.collectAsStateWithLifecycle()
    val style by vm.style.collectAsStateWithLifecycle()
    // 读出状态值：界面随之重组（用 `by` 委托而不读，就不会订阅）
    @Suppress("UNUSED_VARIABLE") val researchTick = app.researchChanges.collectAsStateWithLifecycle().value

    var nickname by rememberSaveable(account?.accountKey) { mutableStateOf(account?.nickname.orEmpty()) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deleteFailed by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    var wechatCopied by remember { mutableStateOf(false) }

    val research = app.research
    val state = research.state

    Column(
        Modifier.fillMaxSize().background(c.secondaryBackground).statusBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = Dimens.pageMargin)
            .padding(top = Dimens.l, bottom = Dimens.xl),
        verticalArrangement = Arrangement.spacedBy(Dimens.xl),
    ) {
        Text(stringResource(R.string.settings_title), Modifier.semantics { heading() },
             style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)

        // ---- 账号 ----
        Group(stringResource(R.string.settings_account)) {
            GroupedCard(rows = buildList {
                add { ValueRow(stringResource(R.string.settings_role), stringResource(R.string.role_student_short)) }
                // 显示名可改：姓名本就是可选信息。留空 = 不填名字
                add {
                    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.minTap), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.settings_nickname), color = c.textPrimary)
                        TextField(nickname, { nickname = it.take(60) }, Modifier.weight(1f).testTag("settings.nickname"),
                                  placeholder = { Text(stringResource(R.string.signup_nickname_hint),
                                                       Modifier.fillMaxWidth(), textAlign = TextAlign.End) },
                                  singleLine = true,
                                  textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.End),
                                  colors = TextFieldDefaults.colors(
                                      focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
                                      focusedIndicatorColor = c.primary, unfocusedIndicatorColor = c.surface),
                                  keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                  keyboardActions = KeyboardActions(onDone = {
                                      val name = nickname
                                      scope.launch(Dispatchers.IO) { app.accounts.updateNickname(name) }
                                  }))
                    }
                }
                account?.displayEmail?.let { email -> add { ValueRow(stringResource(R.string.settings_email), ltr(email)) } }
            })
        }

        // ---- 语言与反馈 ----
        Group(stringResource(R.string.settings_language)) {
            GroupedCard(rows = listOf {
                val current = AppLocale.SUPPORTED.firstOrNull { it.first == AppLocale.current(context) }?.second.orEmpty()
                ActionRow("${stringResource(R.string.settings_language)} · $current", Icons.Filled.Person,
                          { onOpen(Route.LanguagePicker) }, tag = "settings.language", chevron = true)
            })
        }
        Group(stringResource(R.string.settings_feedback_style), footer = stringResource(R.string.settings_feedback_style_footer)) {
            GroupedCard(rows = listOf(FeedbackStyle.DYNAMIC_F0 to R.string.condition_dynamicF0,
                                      FeedbackStyle.STATIC_COLOR to R.string.condition_staticColor).map { (s, label) ->
                {
                    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.minTap)
                            .selectable(selected = style == s, role = Role.RadioButton) { vm.setStyle(s) },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = style == s, onClick = null)
                        Text(stringResource(label), Modifier.padding(start = Dimens.m), color = c.textPrimary)
                    }
                }
            })
        }

        // ---- 研究参与 ----
        // 当前状态 + 该状态下能做的事。只说学习者需要知道的，不出现配置编号、接口错误之类的技术细节
        Group(stringResource(R.string.research_section), footer = stringResource(R.string.research_section_footer)) {
            val statusKey = when (state.participation) {
                Participation.NOT_ASKED, Participation.DECLINED ->
                    if (research.config.isOpen()) R.string.research_status_not_joined else R.string.research_status_closed
                Participation.CONSENTED_PENDING -> R.string.research_status_consented
                Participation.INELIGIBLE -> R.string.research_status_ineligible
                // 服务端确认纳入了，但背景表还没送达：如实显示「待提交」
                Participation.ENROLLED -> if (state.backgroundAcked) R.string.research_status_enrolled
                                          else R.string.research_status_pending
                Participation.WITHDRAWN -> if (state.pendingWithdrawal == null) R.string.research_status_withdrawn
                                           else R.string.research_status_withdrawn_pending
            }
            GroupedCard(rows = buildList {
                add { ValueRow(stringResource(R.string.research_status), stringResource(statusKey), "settings.researchStatus") }
                when (state.participation) {
                    Participation.NOT_ASKED, Participation.DECLINED, Participation.CONSENTED_PENDING ->
                        if (research.enrollment.canJoinNow()) add {
                            ActionRow(stringResource(if (state.participation == Participation.CONSENTED_PENDING)
                                                         R.string.research_resume else R.string.research_join),
                                      Icons.Filled.Person, { onOpen(Route.ResearchFlow) }, tag = "settings.researchJoin",
                                      chevron = true)
                        }
                    // 关键题当时没答、所以没法判定的人，可以主动回来重新填
                    Participation.INELIGIBLE -> if (state.eligibility == "pending" && research.config.isOpen()) add {
                        ActionRow(stringResource(R.string.research_rejoin), Icons.Filled.Refresh, {
                            research.enrollment.restart(); onOpen(Route.ResearchFlow)
                        }, tag = "settings.researchRejoin")
                    }
                    Participation.ENROLLED -> {
                        for (key in listOf(SurveyCenter.PRE_KEY, SurveyCenter.POST_KEY)) {
                            val record = state.surveys[key] ?: continue
                            val status = SurveyDisplayStatus.of(record)
                            val openable = record.isResumable || status == SurveyDisplayStatus.SAVED_WAITING_FOR_NETWORK
                            add {
                                ActionRow("${stringResource(if (key == SurveyCenter.PRE_KEY) R.string.survey_pre_name
                                                            else R.string.survey_post_name)} · ${stringResource(surveyStatus(status))}",
                                          if (status == SurveyDisplayStatus.SAVED_WAITING_FOR_NETWORK) Icons.Filled.Warning
                                          else Icons.Filled.Info,
                                          { if (openable) onOpen(Route.Survey(key)) }, tag = "settings.survey.$key",
                                          chevron = openable)
                            }
                        }
                        if (research.hasUnsyncedData) add {
                            ActionRow(stringResource(R.string.research_sync_now), Icons.Filled.Refresh, {
                                syncing = true
                                scope.launch {
                                    withContext(Dispatchers.IO) { research.uploader.flush() }
                                    app.researchVersion.value++
                                    syncing = false
                                }
                            }, tag = "settings.researchSync", busy = syncing)
                        }
                        add {
                            ActionRow(stringResource(if (wechatCopied) R.string.research_wechat_copied
                                                     else R.string.research_wechat_copy), Icons.Filled.Share, {
                                copyText(context, ResearchConsentText.WECHAT_ID)
                                wechatCopied = true
                            }, tag = "settings.researchWeChat")
                        }
                        add {
                            ActionRow(stringResource(R.string.research_withdraw), Icons.AutoMirrored.Filled.ExitToApp,
                                      { confirm = Confirm.WITHDRAW }, tag = "settings.researchWithdraw", destructive = true)
                        }
                    }
                    Participation.WITHDRAWN -> Unit
                }
            })
        }

        // ---- 帮助与问题反馈 ----
        // 报告问题入口**始终可用**：录音起不来的人根本进不了结果页
        Group(stringResource(R.string.settings_support)) {
            GroupedCard(rows = listOf(
                { ActionRow(stringResource(R.string.help_title), Icons.Filled.Info, { onOpen(Route.Help) },
                            tag = "settings.help", chevron = true) },
                { ActionRow(stringResource(R.string.issue_title), Icons.Filled.Email, { onOpen(Route.IssueReport) },
                            tag = "settings.issue", chevron = true) },
                { ActionRow(stringResource(R.string.diag_title), Icons.Filled.Build, { onOpen(Route.Diagnostics) },
                            tag = "settings.diagnostics", chevron = true) },
            ))
        }

        // ---- 账号操作 ----
        Group(null, footer = stringResource(R.string.settings_delete_footer)) {
            GroupedCard(rows = listOf(
                { ActionRow(stringResource(R.string.settings_switch_account), Icons.Filled.AccountCircle,
                            { confirm = Confirm.SWITCH }, tag = "settings.switchAccount") },
                { ActionRow(stringResource(R.string.settings_logout), Icons.AutoMirrored.Filled.ExitToApp,
                            { confirm = Confirm.LOGOUT }, tag = "settings.logout") },
                { ActionRow(stringResource(R.string.settings_delete_account), Icons.Filled.Delete,
                            { confirm = Confirm.DELETE }, tag = "settings.deleteAccount", destructive = true,
                            busy = deleting) },
            ))
        }

        Footnote(stringResource(R.string.settings_app_version, ltr("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")))
    }

    confirm?.let { which ->
        val (title, message, action) = when (which) {
            Confirm.LOGOUT -> Triple(R.string.settings_logout_confirm, null, R.string.settings_logout)
            Confirm.SWITCH -> Triple(R.string.settings_switch_confirm, null, R.string.settings_switch_account)
            Confirm.DELETE -> Triple(R.string.settings_delete_confirm_title, R.string.settings_delete_confirm_message,
                                     R.string.settings_delete_account)
            Confirm.WITHDRAW -> Triple(R.string.research_withdraw_confirm_title,
                                       R.string.research_withdraw_confirm_message, R.string.research_withdraw)
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(title)) },
            text = message?.let { { Text(stringResource(it), color = c.textPrimary) } },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    when (which) {
                        Confirm.LOGOUT, Confirm.SWITCH -> { vm.leave(); app.accounts.logout() }
                        Confirm.WITHDRAW -> { research.enrollment.withdraw(); app.researchVersion.value++ }
                        // 先删服务端，成功后再清本地；失败则提示且不清本地，避免给人「已删除」的错觉
                        Confirm.DELETE -> {
                            deleting = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        app.accounts.deleteAccount { acc ->
                                            kotlinx.coroutines.runBlocking {
                                                app.database.records().deleteForAccount(acc.accountKey)
                                                app.database.aspirations().deleteForAccount(acc.accountKey)
                                                app.database.freeTexts().deleteForAccount(acc.accountKey)
                                            }
                                            research.store.purgeCurrentAccount()
                                        }
                                    }
                                } catch (e: LoginException) {
                                    deleteFailed = true
                                }
                                deleting = false
                            }
                        }
                    }
                }, Modifier.testTag("confirm.ok")) { Text(stringResource(action), color = if (which == Confirm.DELETE ||
                    which == Confirm.WITHDRAW) c.learnerAccent else c.primary) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } },
            containerColor = c.surface,
        )
    }
    if (deleteFailed) {
        AlertDialog(
            onDismissRequest = { deleteFailed = false },
            title = { Text(stringResource(R.string.settings_delete_failed)) },
            text = { Text(stringResource(R.string.settings_delete_failed_message), color = c.textPrimary) },
            confirmButton = { TextButton(onClick = { deleteFailed = false }) { Text("OK") } },
            containerColor = c.surface,
        )
    }
}

private enum class Confirm { LOGOUT, SWITCH, DELETE, WITHDRAW }

@Composable
private fun Group(title: String?, footer: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
        title?.let { GroupTitle(it) }
        content()
        footer?.let { Footnote(it) }
    }
}

private fun surveyStatus(s: SurveyDisplayStatus): Int = when (s) {
    SurveyDisplayStatus.INVITED -> R.string.survey_status_invited
    SurveyDisplayStatus.DEFERRED -> R.string.survey_status_deferred
    SurveyDisplayStatus.DECLINED -> R.string.survey_status_declined
    SurveyDisplayStatus.SAVED_WAITING_FOR_NETWORK -> R.string.survey_status_saved_pending
    SurveyDisplayStatus.SUBMITTED -> R.string.survey_status_submitted
    SurveyDisplayStatus.NOT_ACCEPTED -> R.string.survey_status_not_accepted
}

private fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Pinyintone", text))
}
