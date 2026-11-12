package joy.pinyintone.app.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import joy.pinyintone.app.R
import joy.pinyintone.app.ui.practice.Divider
import joy.pinyintone.app.ui.practice.PtTopBar
import joy.pinyintone.app.ui.theme.Pt

/** 版式常量。与 iOS `Theme.Space` / `Theme.radius` 等相同 */
object Dimens {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val pageMargin = 20.dp
    val radius = 6.dp
    val minTap = 48.dp
}

private val shape = RoundedCornerShape(Dimens.radius)

/** 主要操作按钮：整宽、深松绿底。文字长时换行，不缩字。对应 iOS `PrimaryButtonStyle` */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                  busy: Boolean = false, tag: String? = null) {
    val c = Pt.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).clip(shape)
            .background(c.primary.copy(alpha = if (enabled) 1f else 0.38f))
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.m, vertical = Dimens.s)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = c.onPrimary, strokeWidth = 2.dp)
            Box(Modifier.width(Dimens.s))
        }
        Text(text, color = c.onPrimary, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
             style = MaterialTheme.typography.bodyLarge)
    }
}

/** 次要操作按钮：整宽、描边。对应 iOS `SecondaryButtonStyle` */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                    busy: Boolean = false, tag: String? = null) {
    val c = Pt.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).clip(shape).background(c.surface)
            .border(1.dp, c.border, shape)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.m, vertical = Dimens.s)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = c.primary, strokeWidth = 2.dp)
            Box(Modifier.width(Dimens.s))
        }
        Text(text, color = c.primary.copy(alpha = if (enabled) 1f else 0.4f), fontWeight = FontWeight.Medium,
             textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 文字按钮（第三级操作，如「不填写」「换一个邮箱」）。触控高度不小于 48dp */
@Composable
fun PlainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                tag: String? = null, leading: ImageVector? = null) {
    val c = Pt.colors
    Row(
        modifier.heightIn(min = Dimens.minTap).clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.s)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) Icon(leading, null, Modifier.padding(end = Dimens.s), tint = c.primary)
        Text(text, color = c.primary.copy(alpha = if (enabled) 1f else 0.4f), fontWeight = FontWeight.Medium,
             style = MaterialTheme.typography.bodyLarge)
    }
}

/** 内容面：表面色、圆角、一条细边。不用阴影，不嵌套。对应 iOS `surfaceCard` */
@Composable
fun SurfaceCard(modifier: Modifier = Modifier, highlighted: Boolean = false, padding: Dp = Dimens.l,
                onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Pt.colors
    Column(
        modifier.fillMaxWidth().clip(shape).background(c.surface)
            .border(if (highlighted) 1.5.dp else 1.dp, if (highlighted) c.primary else c.border, shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** 一组设置行：一块内容面，行间细线。对应 iOS `GroupedCard` */
@Composable
fun GroupedCard(modifier: Modifier = Modifier, rows: List<@Composable () -> Unit>) {
    val c = Pt.colors
    Column(modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape)
               .padding(horizontal = Dimens.l)) {
        rows.forEachIndexed { index, row ->
            if (index > 0) Divider()
            row()
        }
    }
}

/** 小节标题 */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.titleSmall,
         fontWeight = FontWeight.SemiBold, color = Pt.colors.textPrimary)
}

/** 小字说明 */
@Composable
fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = Pt.colors.textSecondary)
}

/** 只读的一行：左边名称，右边取值。放不下时取值换到下一行，不缩字 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ValueRow(title: String, value: String, valueTag: String? = null) {
    val c = Pt.colors
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().heightIn(min = Dimens.minTap + 4.dp).padding(vertical = Dimens.m),
        horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, Modifier.padding(end = Dimens.m), color = c.textPrimary, style = MaterialTheme.typography.bodyLarge)
        Text(value, if (valueTag != null) Modifier.testTag(valueTag) else Modifier, color = c.textSecondary,
             style = MaterialTheme.typography.bodyLarge)
    }
}

/** 可点的一行：图标 + 名称。不可逆的操作用陶红并配图标，不单靠颜色 */
@Composable
fun ActionRow(title: String, icon: ImageVector, onClick: () -> Unit, tag: String? = null,
              destructive: Boolean = false, busy: Boolean = false, chevron: Boolean = false) {
    val c = Pt.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.minTap + 4.dp)
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick).padding(vertical = Dimens.m)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.padding(end = Dimens.m), tint = if (destructive) c.learnerAccent else c.primary)
        // 出错 / 不可逆的**文字**用主文字色：陶红写小字对比度不够
        Text(title, Modifier.weight(1f), color = c.textPrimary, style = MaterialTheme.typography.bodyLarge)
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textSecondary)
    }
}

/** 一行可点的入口：标题 + 箭头（语言选择等） */
@Composable
fun EntryRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false,
             trailing: ImageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight, tag: String? = null) {
    val c = Pt.colors
    SurfaceCard(modifier.then(if (tag != null) Modifier.testTag(tag) else Modifier), highlighted = selected,
                padding = Dimens.m, onClick = onClick) {
        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.minTap), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                 fontWeight = FontWeight.Medium, color = c.textPrimary)
            Icon(trailing, null, tint = if (selected) c.primary else c.textSecondary)
        }
    }
}

/** 品牌声纹：五条长短不一的竖线，深松绿。对应 iOS `BrandMark` */
@Composable
fun BrandMark(height: Dp = 22.dp) {
    val color = Pt.colors.primary
    val bars = listOf(0.36f, 0.72f, 1.0f, 0.60f, 0.30f)
    Canvas(Modifier.height(height).width(height * (0.13f * (bars.size * 2 - 1)))) {
        val w = size.height * 0.13f
        bars.forEachIndexed { i, bar ->
            val h = size.height * bar
            drawRoundRect(color, Offset(i * w * 2, (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
        }
    }
}

/** 应用名称 + 声纹。拉丁字母的应用名不随界面方向倒排 */
@Composable
fun BrandWordmark(modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.clearAndSetSemantics { contentDescription = "PinYintone"; heading() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
            Text("PinYintone", style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif,
                 fontWeight = FontWeight.Bold, color = Pt.colors.textPrimary)
            BrandMark()
        }
    }
}

/** 带返回键的顶栏（标题放不下时换行，不缩字） */
@Composable
fun BackTopBar(title: String, onBack: () -> Unit,
               actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    PtTopBar(
        title = title,
        navigationIcon = {
            IconButton(onClick = onBack, Modifier.testTag("nav.back")) {
                // 返回箭头随阅读方向镜像
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back),
                     tint = Pt.colors.textPrimary)
            }
        },
        actions = actions,
    )
}

/** 页面底部固定的按钮区：上面一条细线，避开系统导航栏。对应 iOS `bottomBarSurface` */
@Composable
fun BottomBar(content: @Composable ColumnScope.() -> Unit) {
    val c = Pt.colors
    Column(Modifier.fillMaxWidth().background(c.background).navigationBarsPadding()) {
        Divider()
        Column(Modifier.fillMaxWidth().padding(PaddingValues(horizontal = Dimens.pageMargin, vertical = Dimens.m)),
               verticalArrangement = Arrangement.spacedBy(Dimens.s), content = content)
    }
}

/** 录音、提交等进行中时把内容压暗（不可点由各控件自己的 enabled 管） */
fun Modifier.dimmedIf(condition: Boolean): Modifier = if (condition) alpha(0.5f) else this

/**
 * 技术值、邮箱、版本号按左到右排：放进阿拉伯语界面时，括号与单位不被双向算法挪到另一头
 * （「Hz 16000」「(1) 0.1.0」那种）。用 Unicode 的左到右隔离符（U+2066 … U+2069），不影响周围文字的方向。
 */
fun ltr(value: String): String = LRI + value + PDI

private const val LRI = '\u2066'.toString()
private const val PDI = '\u2069'.toString()
