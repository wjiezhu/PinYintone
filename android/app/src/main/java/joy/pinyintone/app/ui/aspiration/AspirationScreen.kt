package joy.pinyintone.app.ui.aspiration

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import joy.pinyintone.app.R
import joy.pinyintone.app.ui.common.BackTopBar
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.rememberMicGate
import joy.pinyintone.app.ui.practice.BarButton
import joy.pinyintone.app.ui.practice.Divider
import joy.pinyintone.app.ui.practice.FailureBlock
import joy.pinyintone.app.ui.practice.LexemeCard
import joy.pinyintone.app.ui.practice.RecordButton
import joy.pinyintone.app.ui.practice.StatusKind
import joy.pinyintone.app.ui.practice.StatusLabel
import joy.pinyintone.app.ui.practice.openAppSettings
import joy.pinyintone.app.ui.theme.Pt
import joy.pinyintone.core.practice.AspirationSession.Stage
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * 送气练习（关卡 1）。对应 iOS `AspirationView`。补充练习，不进入本轮研究的声调主分析。
 *
 * 词分两类，方向相反：送气音（p / t / k）要爆破、吹散蒲公英；不送气音（b / d / g）不要爆破、蒲公英不动。
 * 点录音开始 → 500 ms 噪声校准 → 念第一个字 → 再点一下停止 → 看结果。
 * 与声调练习同一套操作栏：录音键恒在正中、位置不动、左右顺序不镜像。
 */
@Composable
fun AspirationScreen(onBack: () -> Unit, vm: AspirationViewModel = viewModel()) {
    val c = Pt.colors
    val context = LocalContext.current
    // 读出状态值：界面随之重组（用 `by` 委托而不读，就不会订阅）
    @Suppress("UNUSED_VARIABLE") val tick = vm.tick.collectAsStateWithLifecycle().value
    val s = vm.session
    val record = rememberMicGate(onGranted = vm::toggle, onDenied = vm::onPermissionDenied)

    fun leave() { vm.leave(); onBack() }
    BackHandler { leave() }

    // 切到后台：不在后台录音，正在录的这一次如实放弃；回来时重查权限
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> vm.leave(interrupted = true)
                Lifecycle.Event.ON_RESUME -> if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED) vm.onPermissionGranted()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        containerColor = c.background,
        topBar = { BackTopBar(stringResource(R.string.stage1_title), ::leave) },
        bottomBar = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(Modifier.fillMaxWidth().background(c.background).navigationBarsPadding()) {
                    Divider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f))   // 左格留空占位，录音键不横跳
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            RecordButton(
                                isRecording = s.isActive, enabled = s.lexeme != null,
                                label = stringResource(if (s.isActive) R.string.record_stop else R.string.record_start),
                                caption = stringResource(if (s.isActive) R.string.bar_stop else R.string.record_short),
                                state = "", onClick = record,
                            )
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            BarButton(
                                icon = { Icon(Icons.Filled.ArrowForward, null, tint = c.primary) },
                                caption = stringResource(R.string.bar_next),
                                label = stringResource(R.string.tone_next_word),
                                enabled = !s.isActive, onClick = vm::next,
                                modifier = Modifier.testTag("aspiration.next"),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.pageMargin, vertical = Dimens.l),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Dimens.l),
        ) {
            val lex = s.lexeme
            if (lex != null) {
                LexemeCard(lex)
                lex.aspirationTarget?.let { target ->
                    val char = lex.hanzi.take(1)
                    // 这个词是送气还是不送气，以及这次该怎么念。类型用文字说明，不单靠颜色
                    Text(
                        stringResource(if (target.aspirated) R.string.aspiration_tag_aspirated
                                       else R.string.aspiration_tag_unaspirated, target.initial),
                        Modifier.background(c.secondaryBackground, RoundedCornerShape(50))
                            .padding(horizontal = Dimens.m, vertical = Dimens.xs).testTag("aspiration.target"),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = c.primary,
                    )
                    Text(
                        stringResource(if (target.aspirated) R.string.aspiration_prompt_aspirated
                                       else R.string.aspiration_prompt_unaspirated, target.initial, char),
                        color = c.textSecondary, textAlign = TextAlign.Center,
                    )
                }
            }

            Dandelion(s.displayRate, Modifier.size(200.dp))

            // 送气强度：录音中是当前值，停止后是这次的最高值（判定依据）
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text("${Math.round(s.displayRate * 100)}%", style = MaterialTheme.typography.headlineMedium,
                     fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                LinearProgressIndicator(progress = { s.displayRate }, Modifier.fillMaxWidth(), color = c.primary,
                                        trackColor = c.border)
            }

            when (s.stage) {
                Stage.IDLE -> if (s.failure == null) Hint(stringResource(R.string.aspiration_ready))
                Stage.CALIBRATING -> Hint(stringResource(R.string.aspiration_calibrating))
                Stage.RECORDING -> Hint(stringResource(R.string.aspiration_recording))
                Stage.RESULT -> {
                    val passed = s.passed == true
                    // 是否通过同时用图标和文字表达
                    Box(Modifier.testTag("aspiration.result")) {
                        StatusLabel(if (passed) StatusKind.SUCCESS else StatusKind.NEUTRAL, stringResource(when {
                            s.isAspirated && passed -> R.string.aspiration_success
                            s.isAspirated -> R.string.aspiration_keep_going
                            passed -> R.string.aspiration_unaspirated_success
                            else -> R.string.aspiration_unaspirated_too_strong
                        }))
                    }
                }
            }

            // 技术性失败（麦克风起不来 / 没录上）。与发音结果严格区分，没有成绩
            s.failure?.let { f ->
                FailureBlock(
                    message = stringResource(when (f.messageKey) {
                        "tone_fail_mic_denied" -> R.string.tone_fail_mic_denied
                        "tone_retry_mic_unavailable" -> R.string.tone_retry_mic_unavailable
                        "aspiration_stopped_early" -> R.string.aspiration_stopped_early
                        "tone_fail_interrupted" -> R.string.tone_fail_interrupted
                        else -> R.string.tone_retry_no_voice
                    }),
                    actionLabel = if (f.offersSettings) stringResource(R.string.onboarding_open_settings) else null,
                    onAction = { openAppSettings(context) },
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Pt.colors.textSecondary, textAlign = TextAlign.Center,
         style = MaterialTheme.typography.bodyMedium)
}

/**
 * 蒲公英：触发率驱动种子飞散。纯 Canvas，零第三方依赖。对应 iOS `DandelionView`。
 * 触发率越高，越多种子从花盘飞离。装饰性的反馈图，不被朗读（数值另有文字）。
 */
@Composable
private fun Dandelion(rate: Float, modifier: Modifier) {
    val c = Pt.colors
    val seeds = remember {
        val r = Random(7)
        List(48) { floatArrayOf(r.nextFloat() * 6.2832f, 0.15f + r.nextFloat() * 0.27f, r.nextFloat() * 6.2832f,
                                r.nextFloat()) }
    }
    val t by rememberInfiniteTransition(label = "float").animateFloat(
        0f, 6.2832f, infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "t")
    // 飞散的种子不越出这一块，不压到下面的文字
    Canvas(modifier.clipToBounds().clearAndSetSemantics {}) {
        val center = Offset(size.width / 2, size.height / 2)
        val base = minOf(size.width, size.height)
        drawLine(c.textSecondary.copy(alpha = 0.6f), center, Offset(center.x, size.height), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(c.primary.copy(alpha = 0.8f), base * 0.06f, center)
        for ((angle, radius, phase, threshold) in seeds.map { listOf(it[0], it[1], it[2], it[3]) }) {
            val blown = rate >= threshold
            val drift = if (blown) rate * base * 0.55f else 0f
            val float = sin(t * 1.5f + phase) * (if (blown) 6f else 1.5f)
            val r = base * radius + drift
            val p = Offset(center.x + cos(angle) * r, center.y + sin(angle) * r - drift * 0.4f + float)
            val alpha = if (blown) max(0f, 1f - rate * 0.6f) else 0.9f
            drawCircle(c.textPrimary.copy(alpha = alpha), 2.5.dp.toPx(), p)
            if (!blown) drawLine(c.textSecondary.copy(alpha = 0.45f), center, p, 0.8.dp.toPx())
        }
    }
}
