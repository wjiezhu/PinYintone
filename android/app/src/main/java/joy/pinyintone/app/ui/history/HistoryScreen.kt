package joy.pinyintone.app.ui.history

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.R
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.Footnote
import joy.pinyintone.app.ui.common.GroupedCard
import joy.pinyintone.app.ui.theme.Pt
import joy.pinyintone.core.practice.HistoryEntry
import joy.pinyintone.core.research.ResearchEvent
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/**
 * 学习记录（需求 U05）。对应 iOS `LearningHistoryView`。按日期列出本机、当前账号的练习：词条、时间、
 * 任务类型、本次完成状态。
 *
 * **呈现边界**（CLAUDE.md「结果解释边界」）：这是**练习日志**，不是能力报告——不画趋势线、不算平均分、
 * 不比较首次与末次。**技术失败单独标记**（显示成「未录到」，不显示成低分）；自测只显示「已录」。
 * 只读本机数据，不从服务器取任何人的资料。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen() {
    val c = Pt.colors
    val app = LocalContext.current.applicationContext as PinyintoneApp
    val account by app.accounts.account.collectAsStateWithLifecycle()
    var entries by remember { mutableStateOf<List<HistoryEntry>?>(null) }
    var filter by rememberSaveable { mutableStateOf<HistoryEntry.Kind?>(null) }

    LaunchedEffect(account?.accountKey) {
        val key = account?.accountKey ?: return@LaunchedEffect
        val tone = app.database.records().history(key).map { it.toRecord() }
        val free = app.database.freeTexts().history(key).map { it.toRecord() }
        entries = HistoryEntry.merge(tone, free) { id -> app.corpus.lexeme(id)?.hanzi ?: id }
        // 只在页面实际打开时记一次；筛选、滚动不重复记
        app.research.events.log(ResearchEvent.HISTORY_OPENED)
    }

    val all = entries ?: emptyList()
    val visible = filter?.let { k -> all.filter { it.kind == k } } ?: all
    val days = visible.groupBy { startOfDay(it.timestampMillis) }.toSortedMap(compareByDescending { it })

    Column(
        Modifier.fillMaxSize().background(c.secondaryBackground).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = Dimens.pageMargin)
            .padding(top = Dimens.l, bottom = Dimens.xl),
        verticalArrangement = Arrangement.spacedBy(Dimens.xl),
    ) {
        Text(stringResource(R.string.history_title), Modifier.semantics { heading() },
             style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.s), verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
            FilterChip(stringResource(R.string.history_filter_all), filter == null, "history.filter.all") { filter = null }
            for (kind in HistoryEntry.Kind.entries) {
                FilterChip(stringResource(kindLabel(kind)), filter == kind, "history.filter.${kind.name.lowercase()}") {
                    filter = kind
                }
            }
        }

        if (entries != null && visible.isEmpty()) {
            // 真实的空状态：没有记录就说没有，不放示例
            Text(stringResource(if (all.isEmpty()) R.string.history_empty else R.string.history_empty_filtered),
                 Modifier.fillMaxWidth().background(c.surface, RoundedCornerShape(Dimens.radius))
                     .border(1.dp, c.border, RoundedCornerShape(Dimens.radius)).padding(Dimens.xl).testTag("history.empty"),
                 color = c.textSecondary)
        } else {
            for ((day, items) in days) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                    Text(DateFormat.getDateInstance(DateFormat.FULL).format(Date(day)), Modifier.semantics { heading() },
                         style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                    GroupedCard(rows = items.map { e -> { EntryRow(e) } })
                }
            }
            if (visible.isNotEmpty()) Footnote(stringResource(R.string.history_footer_note))
        }
    }
}

@Composable
private fun EntryRow(e: HistoryEntry) {
    val c = Pt.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = Dimens.m).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(e.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                     color = c.textPrimary)
            }
            Text("${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(e.timestampMillis))} · " +
                     stringResource(kindLabel(e.kind)),
                 style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        // 状态同时用图标和文字表达，不单靠颜色
        val (icon, tint) = when (e.status) {
            HistoryEntry.Status.PASSED -> Icons.Filled.CheckCircle to c.primary
            HistoryEntry.Status.NOT_PASSED -> Icons.Filled.Refresh to c.textSecondary
            HistoryEntry.Status.RECORDED -> Icons.Filled.Done to c.textSecondary
            HistoryEntry.Status.TECHNICAL_FAILURE -> Icons.Filled.Warning to c.warning
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.xs)) {
            Icon(icon, null, tint = tint)
            Text(stringResource(statusLabel(e.status)), style = MaterialTheme.typography.bodyMedium,
                 fontWeight = FontWeight.Medium,
                 color = if (e.status == HistoryEntry.Status.PASSED) c.primary else c.textPrimary)
        }
    }
}

/** 筛选：选中项描边 + 粗体，不单靠颜色 */
@Composable
private fun FilterChip(text: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val c = Pt.colors
    val shape = RoundedCornerShape(Dimens.radius)
    Text(text,
         Modifier.heightIn(min = 40.dp).clip(shape).background(if (selected) c.sageSurface else c.surface)
             .border(if (selected) 1.5.dp else 1.dp, if (selected) c.primary else c.border, shape)
             .clickable(role = Role.Tab, onClick = onClick).semantics { this.selected = selected }.testTag(tag)
             .padding(horizontal = Dimens.m, vertical = Dimens.s),
         color = if (selected) c.primary else c.textPrimary,
         fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
}

private fun kindLabel(k: HistoryEntry.Kind) = when (k) {
    HistoryEntry.Kind.FIXED_WORD -> R.string.history_kind_fixed
    HistoryEntry.Kind.FREE_TEXT -> R.string.history_kind_free
    HistoryEntry.Kind.SELF_TEST -> R.string.history_kind_self_test
}

private fun statusLabel(s: HistoryEntry.Status) = when (s) {
    HistoryEntry.Status.PASSED -> R.string.result_passed
    HistoryEntry.Status.NOT_PASSED -> R.string.result_not_passed
    HistoryEntry.Status.RECORDED -> R.string.history_status_recorded
    HistoryEntry.Status.TECHNICAL_FAILURE -> R.string.history_status_technical
}

private fun startOfDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
