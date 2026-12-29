package joy.pinyintone.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.R
import joy.pinyintone.app.text.ChineseText
import joy.pinyintone.app.ui.Route
import joy.pinyintone.app.ui.common.BrandWordmark
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.PrimaryButton
import joy.pinyintone.app.ui.settings.UpdateBanner
import joy.pinyintone.app.ui.theme.Pt
import joy.pinyintone.core.corpus.Lexeme
import joy.pinyintone.core.research.ResearchState
import joy.pinyintone.core.research.SurveyCenter
import java.text.DateFormat
import java.util.Date

/**
 * 「练习」首页（需求 2.3 版 U02）。对应 iOS `PracticeHomeView`。
 *
 * 自上而下：应用名称与声纹 → 页名 → 需要处理的事（紧凑、可关闭）→ **2×2 功能格**
 * （声调、自由文本、送气、我的词条，整格可点）→ 继续练习。自测不在四格里——它是声调页里的次级入口。
 *
 * 「继续练习」只在**真有练习记录**时出现，显示的是最近实际练过的那个词；没有记录就只给一个普通的开始入口，
 * 不编一条「上次练到」。点它是打开练习页，**不直接启动麦克风**。
 * **不展示**能力等级、平均分趋势、连续打卡、积分或任何「学习提升」的说法。
 */
@Composable
fun HomeScreen(onOpen: (Route) -> Unit, onOpenTone: (String?) -> Unit) {
    val c = Pt.colors
    val context = LocalContext.current
    val app = context.applicationContext as PinyintoneApp
    val account by app.accounts.account.collectAsStateWithLifecycle()
    val researchTick by app.researchChanges.collectAsStateWithLifecycle()
    val updatePrompt by app.updates.prompt.collectAsStateWithLifecycle()
    var last by remember { mutableStateOf<Pair<Lexeme, Long>?>(null) }
    var researchRowDismissed by remember { mutableStateOf(app.prefs.getBoolean(KEY_RESEARCH_DISMISSED, false)) }

    // 从本机记录里取最近实际练过的词。只读本机，不向服务器要任何人的记录
    LaunchedEffect(account?.accountKey) {
        val key = account?.accountKey ?: return@LaunchedEffect
        val row = app.database.records().lastPracticed(key)
        last = row?.let { r -> app.corpus.lexeme(r.lexemeID)?.let { it to r.timestampMillis } }
    }

    // 刚登录：取到研究配置后弹一次参加研究的说明（可以不同意，不影响任何功能）
    LaunchedEffect(account?.accountKey, researchTick) {
        if (account != null && app.research.enrollment.consumeSignupConsent()) onOpen(Route.ResearchFlow)
    }

    val state = app.research.state
    @Suppress("UNUSED_VARIABLE") val tick = researchTick
    // 「参加研究」那一行：自动只邀请一次；关掉或明确拒绝后不再出现在首页，入口仍在设置里
    val showsResearchRow = app.research.enrollment.canJoinNow() && when (state.participation) {
        ResearchState.Participation.NOT_ASKED -> !researchRowDismissed
        ResearchState.Participation.CONSENTED_PENDING -> true
        else -> false
    }
    val surveys = if (state.surveyBannerDismissed) emptyList() else SurveyCenter.resumable(state)

    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.pageMargin).padding(top = Dimens.m, bottom = Dimens.xl),
        verticalArrangement = Arrangement.spacedBy(Dimens.xl),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.l)) {
            BrandWordmark()
            Text(stringResource(R.string.tab_practice), Modifier.semantics { heading() },
                 style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)
        }

        // 需要处理的事
        if (updatePrompt != null || surveys.isNotEmpty() || showsResearchRow) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                updatePrompt?.let { UpdateBanner(it, onDismiss = { app.updates.dismiss() }) }
                for (record in surveys) {
                    NoticeRow(
                        stringResource(if (record.formKey == SurveyCenter.PRE_KEY) R.string.home_survey_pre
                                       else R.string.home_survey_post),
                        Icons.Filled.Edit, "home.survey.${record.formKey}",
                        onOpen = { onOpen(Route.Survey(record.formKey)) },
                        onDismiss = { app.research.surveys.dismissBanner() })
                }
                if (showsResearchRow) {
                    val pending = state.participation == ResearchState.Participation.CONSENTED_PENDING
                    NoticeRow(
                        stringResource(if (pending) R.string.home_research_resume else R.string.home_research_invite),
                        Icons.Filled.Person, "home.research",
                        onOpen = { onOpen(Route.ResearchFlow) },
                        // 已经同意、只是没走完的不提供关闭：关了就找不到下一步了
                        onDismiss = if (pending) null else {
                            { researchRowDismissed = true; app.prefs.edit().putBoolean(KEY_RESEARCH_DISMISSED, true).apply() }
                        })
                }
            }
        }

        Modules(onOpen = onOpen, onOpenTone = { onOpenTone(null) })

        ContinueSection(last, onOpenTone)
    }
}

private const val KEY_RESEARCH_DISMISSED = "pt_research_home_row_dismissed"

private data class Module(val title: Int, val kind: ModuleKind, val tone: TileTone, val tag: String,
                          val open: () -> Unit)

/** 2×2；放大文字时改成一列（图不压缩成小图标，文字不缩） */
@Composable
private fun Modules(onOpen: (Route) -> Unit, onOpenTone: () -> Unit) {
    val singleColumn = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f
    val modules = listOf(
        Module(R.string.stage2_title, ModuleKind.TONE, TileTone.PRIMARY, "home.tone", onOpenTone),
        Module(R.string.stage3_title, ModuleKind.FREE_TEXT, TileTone.PLAIN, "home.freeText") {
            // 汉字转拼音要 Android 10+；更早的系统打开后说明原因
            onOpen(if (ChineseText.isSupported) Route.FreeTextInput else Route.FreeTextUnsupported)
        },
        Module(R.string.stage1_title, ModuleKind.ASPIRATION, TileTone.BLUE, "home.aspiration") {
            onOpen(Route.Aspiration)
        },
        Module(R.string.saved_words_title, ModuleKind.SAVED_WORDS, TileTone.PLAIN, "home.saved") {
            onOpen(if (ChineseText.isSupported) Route.SavedWords else Route.FreeTextUnsupported)
        },
    )
    val rows = modules.chunked(if (singleColumn) 1 else 2)
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.m)) {
        for (row in rows) {
            // 同一行两格等高（一列排布时每行只有一格，不需要）
            Row(Modifier.fillMaxWidth().then(if (singleColumn) Modifier else Modifier.height(IntrinsicSize.Min)),
                horizontalArrangement = Arrangement.spacedBy(Dimens.m)) {
                for (m in row) {
                    ModuleTile(stringResource(m.title), m.kind, m.tone, wide = singleColumn,
                               modifier = Modifier.weight(1f).then(if (singleColumn) Modifier else Modifier.fillMaxHeight())
                                   .clip(RoundedCornerShape(Dimens.radius))
                                   .clickable(role = Role.Button, onClick = m.open).testTag(m.tag))
                }
            }
        }
    }
}

@Composable
private fun ContinueSection(last: Pair<Lexeme, Long>?, onOpenTone: (String?) -> Unit) {
    val c = Pt.colors
    if (last == null) {
        // 没有练习记录：只给普通入口，不显示任何「上次」
        PrimaryButton(stringResource(R.string.home_start), { onOpenTone(null) }, tag = "home.continueTone")
        return
    }
    val (lexeme, at) = last
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.m)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_continue), Modifier.weight(1f).semantics { heading() },
                 style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            // 真实的上次练习时间，取自本机记录
            Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at)),
                 style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.m)) {
                    Text(lexeme.hanzi, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                         color = c.textPrimary)
                    ToneGlyphRow(lexeme.tones)
                }
                Text(lexeme.pinyin, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
            }
        }
        PrimaryButton(stringResource(R.string.home_continue), { onOpenTone(lexeme.id) }, tag = "home.continueTone")
    }
}

/** 一条紧凑的提示行：点开处理，或点右边的 × 关掉。不是横幅，也不是进度条 */
@Composable
private fun NoticeRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String,
                      onOpen: () -> Unit, onDismiss: (() -> Unit)?) {
    val c = Pt.colors
    val shape = RoundedCornerShape(Dimens.radius)
    Row(Modifier.fillMaxWidth().clip(shape).background(c.secondaryBackground).border(1.dp, c.border, shape),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onOpen).testTag(tag)
                .padding(horizontal = Dimens.m, vertical = Dimens.s),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.m)) {
            Icon(icon, null, Modifier.size(24.dp), tint = c.primary)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                 color = c.textPrimary)
            if (onDismiss == null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textSecondary)
        }
        if (onDismiss != null) {
            IconButton(onClick = onDismiss, Modifier.testTag("$tag.dismiss")) {
                Icon(Icons.Filled.Close, stringResource(R.string.common_dismiss), tint = c.textSecondary)
            }
        }
    }
}
