package joy.pinyintone.app.ui.research

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import joy.pinyintone.app.R
import joy.pinyintone.app.ui.common.BackTopBar
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.PrimaryButton
import joy.pinyintone.app.ui.theme.Pt

/** 参加研究的流程。（下一步接上知情说明、背景表、纳入与前置问卷） */
@Composable
fun ResearchFlowScreen(onClose: () -> Unit, onOpenSurvey: (String) -> Unit) {
    val c = Pt.colors
    Scaffold(containerColor = c.background,
             topBar = { BackTopBar(stringResource(R.string.consent_title), onClose) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(Dimens.pageMargin),
               verticalArrangement = Arrangement.spacedBy(Dimens.l)) {
            Text(stringResource(R.string.research_not_open_title), color = c.textPrimary)
            Text(stringResource(R.string.research_not_open_body), color = c.textSecondary)
            PrimaryButton(stringResource(R.string.research_start_practice), onClose)
        }
    }
}

/** 一份问卷。（下一步接上逐题作答） */
@Composable
fun SurveyScreen(formKey: String, onClose: () -> Unit) {
    ResearchFlowScreen(onClose) {}
}
