package joy.pinyintone.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.theme.Pt
import kotlin.math.max
import kotlin.math.min

/**
 * 四个功能模块的线描（需求 U01）。对应 iOS `Illustrations.swift`，坐标逐点照抄。
 *
 * **全部由代码画出**：原创、矢量、颜色取自语义 token，深色外观下自动换色。没有位图，
 * 也没有取自任何第三方的图形。这些图只是装饰性标识，不承载信息、不被朗读。
 * 图中的声调笔画、波形都是示意，**不是任何人的实测数据**。
 */
enum class ModuleKind { TONE, FREE_TEXT, ASPIRATION, SAVED_WORDS }

@Composable
fun ModuleIllustration(kind: ModuleKind, backdrop: Color, modifier: Modifier = Modifier) {
    val c = Pt.colors
    val measurer = rememberTextMeasurer()
    // 图形有自己的左右（声调走向、气流方向），不随界面方向镜像
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(modifier.aspectRatio(4f / 3f).clearAndSetSemantics {}) {
            val w = min(size.width, size.height * 4f / 3f)
            val h = w * 3f / 4f
            val f = Frame(Offset((size.width - w) / 2, (size.height - h) / 2), w, h)
            val line = max(1.6.dp.toPx(), w / 62f)
            fun glyph(text: String, at: Offset, sizePx: Float) {
                val layout = measurer.measure(text, TextStyle(fontSize = (sizePx / density / fontScale).sp,
                                                              fontWeight = FontWeight.Bold, color = c.textPrimary))
                drawText(layout, topLeft = Offset(at.x - layout.size.width / 2f, at.y - layout.size.height / 2f))
            }
            when (kind) {
                ModuleKind.TONE -> drawTone(f, line, c.primary, c.textPrimary)
                ModuleKind.FREE_TEXT -> {
                    drawBook(f, line, c.textPrimary, c.blueAccent, c.learnerAccent)
                    glyph("文", f.p(0.30f, 0.56f), f.h * 0.34f)
                }
                ModuleKind.ASPIRATION -> drawBreath(f, line, c.textPrimary, c.learnerAccent, c.blueAccent)
                ModuleKind.SAVED_WORDS -> {
                    val front = drawCards(f, line, c.textPrimary, c.blueAccent, c.learnerAccent, backdrop)
                    glyph("词", front, f.h * 0.30f)
                }
            }
        }
    }
}

/** 单位坐标（0…1）到画布坐标 */
private class Frame(val origin: Offset, val w: Float, val h: Float) {
    fun p(x: Float, y: Float) = Offset(origin.x + x * w, origin.y + y * h)
}

private fun DrawScope.stroke(path: Path, color: Color, width: Float) =
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

private fun segment(f: Frame, ax: Float, ay: Float, bx: Float, by: Float) = Path().apply {
    val a = f.p(ax, ay); val b = f.p(bx, by)
    moveTo(a.x, a.y); lineTo(b.x, b.y)
}

private fun Path.quad(f: Frame, cx: Float, cy: Float, x: Float, y: Float) {
    val c = f.p(cx, cy); val p = f.p(x, y)
    quadraticTo(c.x, c.y, p.x, p.y)
}

private fun Path.move(f: Frame, x: Float, y: Float) { val p = f.p(x, y); moveTo(p.x, p.y) }
private fun Path.line(f: Frame, x: Float, y: Float) { val p = f.p(x, y); lineTo(p.x, p.y) }

private fun curve(f: Frame, ax: Float, ay: Float, cx: Float, cy: Float, bx: Float, by: Float) =
    Path().apply { move(f, ax, ay); quad(f, cx, cy, bx, by) }

/** 声调：四个声调的走向 + 一段声纹 */
private fun DrawScope.drawTone(f: Frame, line: Float, accent: Color, ink: Color) {
    val mark = line * 1.5f
    stroke(segment(f, 0.13f, 0.17f, 0.27f, 0.17f), accent, mark)
    stroke(segment(f, 0.35f, 0.26f, 0.47f, 0.09f), accent, mark)
    stroke(Path().apply {
        move(f, 0.55f, 0.11f); quad(f, 0.57f, 0.25f, 0.615f, 0.25f); quad(f, 0.655f, 0.25f, 0.68f, 0.09f)
    }, accent, mark)
    stroke(segment(f, 0.76f, 0.09f, 0.88f, 0.26f), accent, mark)
    val tl = f.p(0.12f, 0.44f)
    drawRoundRect(ink, tl, Size(0.76f * f.w, 0.44f * f.h), CornerRadius(line * 2.2f), style = Stroke(line))
    val heights = floatArrayOf(0.05f, 0.10f, 0.07f, 0.17f, 0.27f, 0.13f, 0.22f, 0.31f,
                               0.16f, 0.24f, 0.11f, 0.19f, 0.08f, 0.12f, 0.05f)
    val left = 0.21f; val right = 0.79f
    heights.forEachIndexed { i, height ->
        val x = left + (right - left) * i / (heights.size - 1)
        stroke(segment(f, x, 0.66f - height / 2, x, 0.66f + height / 2), ink, line)
    }
}

/** 自由文本：摊开的书（左页的「文」字由调用方画） */
private fun DrawScope.drawBook(f: Frame, line: Float, ink: Color, blue: Color, red: Color) {
    stroke(Path().apply {
        move(f, 0.10f, 0.20f); line(f, 0.50f, 0.28f); line(f, 0.50f, 0.90f); line(f, 0.10f, 0.82f); close()
    }, ink, line)
    stroke(Path().apply {
        move(f, 0.50f, 0.28f); line(f, 0.90f, 0.20f); line(f, 0.90f, 0.82f); line(f, 0.50f, 0.90f)
    }, ink, line)
    stroke(segment(f, 0.60f, 0.42f, 0.80f, 0.38f), blue, line)
    stroke(segment(f, 0.60f, 0.53f, 0.80f, 0.49f), blue, line)
    stroke(curve(f, 0.60f, 0.66f, 0.70f, 0.72f, 0.80f, 0.61f), red, line)
}

/** 送气：侧脸与呼出的气流 */
private fun DrawScope.drawBreath(f: Frame, line: Float, ink: Color, red: Color, blue: Color) {
    stroke(Path().apply {
        move(f, 0.25f, 0.06f)
        quad(f, 0.33f, 0.16f, 0.31f, 0.30f)
        line(f, 0.39f, 0.45f)
        quad(f, 0.38f, 0.50f, 0.33f, 0.50f)
        line(f, 0.36f, 0.555f)
        line(f, 0.32f, 0.59f)
        line(f, 0.355f, 0.635f)
        quad(f, 0.30f, 0.69f, 0.31f, 0.76f)
        quad(f, 0.27f, 0.82f, 0.19f, 0.82f)
        line(f, 0.18f, 0.96f)
    }, ink, line)
    stroke(curve(f, 0.45f, 0.55f, 0.66f, 0.52f, 0.88f, 0.38f), red, line)
    stroke(curve(f, 0.46f, 0.585f, 0.70f, 0.58f, 0.93f, 0.52f), ink, line)
    stroke(curve(f, 0.46f, 0.615f, 0.70f, 0.64f, 0.93f, 0.66f), ink, line)
    stroke(curve(f, 0.45f, 0.645f, 0.66f, 0.70f, 0.88f, 0.80f), blue, line)
}

/** 我的词条：叠放的词卡。返回前面那张卡的中心（「词」字画在那里） */
private fun DrawScope.drawCards(f: Frame, line: Float, ink: Color, blue: Color, red: Color, backdrop: Color): Offset {
    stroke(Path().apply {
        move(f, 0.38f, 0.14f); line(f, 0.88f, 0.20f); line(f, 0.84f, 0.74f); line(f, 0.34f, 0.68f); close()
    }, ink, line)
    stroke(segment(f, 0.60f, 0.34f, 0.79f, 0.363f), blue, line)
    stroke(segment(f, 0.59f, 0.46f, 0.78f, 0.483f), ink, line)
    stroke(segment(f, 0.58f, 0.58f, 0.72f, 0.597f), red, line)
    val tl = f.p(0.12f, 0.34f)
    val size = Size(0.40f * f.w, 0.56f * f.h)
    drawRoundRect(backdrop, tl, size, CornerRadius(line * 1.6f))
    drawRoundRect(ink, tl, size, CornerRadius(line * 1.6f), style = Stroke(line))
    return Offset(tl.x + size.width / 2, tl.y + size.height / 2)
}

/**
 * 首页的功能格（需求 U02）：名称 + 一张线描，**整格可点**（由调用方加 clickable）。
 * 声调格用浅灰绿底加一条深松绿细线，表示它是首要入口；送气格雾蓝浅底；其余白底描边。
 */
enum class TileTone { PRIMARY, BLUE, PLAIN }

@Composable
fun ModuleTile(title: String, kind: ModuleKind, tone: TileTone, wide: Boolean, modifier: Modifier = Modifier) {
    val c = Pt.colors
    val shape = RoundedCornerShape(Dimens.radius)
    val fill = when (tone) {
        TileTone.PRIMARY -> c.sageSurface
        TileTone.BLUE -> c.blueSurface
        TileTone.PLAIN -> c.background
    }
    Box(modifier.clip(shape).background(fill)
            .then(if (tone == TileTone.PLAIN) Modifier.border(1.dp, c.border, shape) else Modifier)) {
        Column(Modifier.fillMaxWidth().padding(Dimens.l), verticalArrangement = Arrangement.spacedBy(Dimens.m)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                 color = c.textPrimary)
            // 放大文字时一列排布：名称独占一行，图固定大小放在下面靠前（不压缩成小图标，不缩字）
            ModuleIllustration(kind, fill, if (wide) Modifier.width(132.dp) else Modifier.fillMaxWidth())
        }
        if (tone == TileTone.PRIMARY) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(c.primary))
        }
    }
}

/** 一个词的声调标记排成一行（按音节从左到右，不镜像）。对应 iOS `ToneGlyphRow` */
@Composable
fun ToneGlyphRow(tones: List<Int>, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        androidx.compose.foundation.layout.Row(modifier.clearAndSetSemantics {},
                                               horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (t in tones) {
                joy.pinyintone.app.ui.practice.ToneGlyph(t, Modifier.width(22.dp).height(14.dp), lineWidthDp = 2f)
            }
        }
    }
}
