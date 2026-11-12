package joy.pinyintone.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.R
import joy.pinyintone.app.ui.common.BackTopBar
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.Footnote
import joy.pinyintone.app.ui.common.GroupTitle
import joy.pinyintone.app.ui.common.GroupedCard
import joy.pinyintone.app.ui.common.PrimaryButton
import joy.pinyintone.app.ui.practice.StatusKind
import joy.pinyintone.app.ui.practice.StatusLabel
import joy.pinyintone.app.ui.theme.Pt
import joy.pinyintone.core.research.ResearchCore
import joy.pinyintone.core.research.SurveyEditing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 使用帮助。对应 iOS `HelpView` */
@Composable
fun HelpScreen(onBack: () -> Unit) {
    val c = Pt.colors
    Scaffold(containerColor = c.secondaryBackground,
             topBar = { BackTopBar(stringResource(R.string.help_title), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                   .padding(horizontal = Dimens.pageMargin, vertical = Dimens.l),
               verticalArrangement = Arrangement.spacedBy(Dimens.l)) {
            GroupedCard(rows = listOf(
                R.string.stage2_title to R.string.help_stage2_body,
                R.string.stage3_title to R.string.help_stage3_body,
                R.string.stage1_title to R.string.help_stage1_body,
            ).map { (title, body) ->
                {
                    Column(Modifier.padding(vertical = Dimens.m), verticalArrangement = Arrangement.spacedBy(Dimens.xs)) {
                        Text(stringResource(title), fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    }
                }
            })
            GroupedCard(rows = listOf(R.string.help_tip, R.string.help_privacy).map { key ->
                { Text(stringResource(key), Modifier.padding(vertical = Dimens.m), color = c.textPrimary,
                       style = MaterialTheme.typography.bodyMedium) }
            })
        }
    }
}

/**
 * 报告问题。对应 iOS `IssueReportView`。正在参加研究、在采集期内时写进研究库（只有类别和可选的说明，
 * 不含录音）；否则**不写研究表**，也不假装反馈已进研究库——打开邮件，走知情说明里写明的联系渠道。
 */
@Composable
fun IssueReportScreen(onBack: () -> Unit) {
    val c = Pt.colors
    val context = LocalContext.current
    val app = context.applicationContext as PinyintoneApp
    val scope = rememberCoroutineScope()
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by rememberSaveable { mutableStateOf("") }
    var state by remember { mutableStateOf(State.EDITING) }

    fun submit() {
        val cat = category ?: return
        val text = detail.trim()
        if (!app.research.shouldCollect()) {
            val uri = Uri.parse("mailto:$CONTACT_EMAIL?subject=" + Uri.encode("Pinyintone: $cat") +
                                "&body=" + Uri.encode(text))
            try { context.startActivity(Intent(Intent.ACTION_SENDTO, uri)); state = State.MAILED }
            catch (_: ActivityNotFoundException) { state = State.FAILED }
            return
        }
        state = State.SENDING
        scope.launch {
            state = try {
                withContext(Dispatchers.IO) { app.research.submitIssue(cat, text.ifEmpty { null }) }
                State.SENT
            } catch (e: Exception) {
                State.FAILED
            }
        }
    }

    Scaffold(containerColor = c.secondaryBackground,
             topBar = { BackTopBar(stringResource(R.string.issue_title), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                   .padding(horizontal = Dimens.pageMargin, vertical = Dimens.l),
               verticalArrangement = Arrangement.spacedBy(Dimens.l)) {
            GroupTitle(stringResource(R.string.issue_category_title))
            GroupedCard(rows = ResearchCore.ISSUE_CATEGORIES.map { cat ->
                {
                    Row(Modifier.fillMaxWidth().heightIn(min = Dimens.minTap)
                            .selectable(category == cat, role = Role.RadioButton) { category = cat }
                            .testTag("issue.$cat"),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(category == cat, onClick = null)
                        Text(stringResource(issueLabel(cat)), Modifier.padding(start = Dimens.m), color = c.textPrimary)
                    }
                }
            })
            GroupTitle(stringResource(R.string.issue_detail_title))
            OutlinedTextField(detail, { detail = SurveyEditing.clip(it, 500) },
                              Modifier.fillMaxWidth().heightIn(min = 110.dp).testTag("issue.detail"))
            Footnote(stringResource(R.string.survey_privacy_hint))
            when (state) {
                State.SENT -> StatusLabel(StatusKind.SUCCESS, stringResource(R.string.issue_sent))
                // 走的是邮件，如实说明，不显示成「已提交」
                State.MAILED -> StatusLabel(StatusKind.NEUTRAL, stringResource(R.string.issue_mail_opened))
                State.FAILED -> StatusLabel(StatusKind.WARNING, stringResource(R.string.issue_failed))
                else -> Unit
            }
            PrimaryButton(stringResource(R.string.survey_submit), ::submit,
                          enabled = category != null && state != State.SENT && state != State.MAILED,
                          busy = state == State.SENDING, tag = "issue.submit")
        }
    }
}

private enum class State { EDITING, SENDING, SENT, MAILED, FAILED }

/** 知情说明里写明的联系邮箱（与 iOS 相同） */
private const val CONTACT_EMAIL = "joyouo409@gmail.com"

private fun issueLabel(cat: String) = when (cat) {
    "cannot_find_action" -> R.string.issue_cat_cannot_find_action
    "recording_failed" -> R.string.issue_cat_recording_failed
    "analysis_failed" -> R.string.issue_cat_analysis_failed
    "app_crashed" -> R.string.issue_cat_app_crashed
    "unclear_feedback" -> R.string.issue_cat_unclear_feedback
    else -> R.string.issue_cat_other
}
