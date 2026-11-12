package joy.pinyintone.app.ui.freetext

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.R
import joy.pinyintone.app.text.ChineseText
import joy.pinyintone.app.ui.common.BackTopBar
import joy.pinyintone.app.ui.common.Dimens
import joy.pinyintone.app.ui.common.PrimaryButton
import joy.pinyintone.app.ui.common.rememberMicGate
import joy.pinyintone.app.ui.home.ToneGlyphRow
import joy.pinyintone.app.ui.practice.BarButton
import joy.pinyintone.app.ui.practice.Divider
import joy.pinyintone.app.ui.practice.F0Chart
import joy.pinyintone.app.ui.practice.FailureBlock
import joy.pinyintone.app.ui.practice.RecordButton
import joy.pinyintone.app.ui.practice.SectionTitle
import joy.pinyintone.app.ui.practice.StatusKind
import joy.pinyintone.app.ui.practice.StatusLabel
import joy.pinyintone.app.ui.practice.openAppSettings
import joy.pinyintone.app.ui.theme.Pt

private const val MAX_CHARS = 200

/**
 * 调试构建与 r8check：启动参数 `pt_text` 预填输入框（模拟器上的 adb 打不出中文）。正式包不读这个参数，
 * 见 MainActivity。
 */
var prefillForTesting: String? = null

/** 关卡 3 入口：粘贴 / 输入中文文本 → 自动分词 → 进入分词编辑页。对应 iOS `FreeTextInputView` */
@Composable
fun FreeTextInputScreen(onBack: () -> Unit, onSegmented: (String, List<String>) -> Unit, onOpenSaved: () -> Unit) {
    val c = Pt.colors
    var text by rememberSaveable { mutableStateOf(prefillForTesting ?: "") }
    Scaffold(
        containerColor = c.background,
        topBar = {
            BackTopBar(stringResource(R.string.stage3_title), onBack) {
                IconButton(onClick = onOpenSaved, Modifier.testTag("freeText.saved")) {
                    Icon(Icons.Filled.Favorite, stringResource(R.string.saved_words_title), tint = c.primary)
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.pageMargin, vertical = Dimens.l),
            verticalArrangement = Arrangement.spacedBy(Dimens.l),
        ) {
            Text(stringResource(R.string.freetext_input_hint), color = c.textSecondary)
            Column(horizontalAlignment = Alignment.End) {
                OutlinedTextField(
                    text, { text = joy.pinyintone.core.research.SurveyEditing.clip(it, MAX_CHARS) },
                    Modifier.fillMaxWidth().heightIn(min = 160.dp).testTag("freeText.input"),
                    placeholder = { Text(stringResource(R.string.freetext_placeholder)) },
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text("${text.codePointCount(0, text.length)} / $MAX_CHARS",
                         style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
            PrimaryButton(stringResource(R.string.freetext_tokenize), {
                val words = ChineseText.tokenize(text)
                if (words.isNotEmpty()) onSegmented(text, words)
            }, enabled = text.isNotBlank(), tag = "freeText.tokenize")
        }
    }
}

/** Android 10 以下没有系统的汉字转拼音：自由文本练习不提供，如实说明，不报错不闪退 */
@Composable
fun FreeTextUnsupportedScreen(onBack: () -> Unit) {
    val c = Pt.colors
    Scaffold(containerColor = c.background,
             topBar = { BackTopBar(stringResource(R.string.stage3_title), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(Dimens.pageMargin),
               verticalArrangement = Arrangement.spacedBy(Dimens.l)) {
            StatusLabel(StatusKind.NEUTRAL, stringResource(R.string.freetext_requires_android10))
        }
    }
}

/** 分词编辑页：词条芯片，可删除、可新增，然后进入逐词练习。对应 iOS `TokenEditorView` */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokenEditorScreen(tokens: List<String>, onTokensChange: (List<String>) -> Unit, onBack: () -> Unit,
                      onStart: () -> Unit) {
    val c = Pt.colors
    var newWord by rememberSaveable { mutableStateOf("") }
    Scaffold(containerColor = c.background,
             topBar = { BackTopBar(stringResource(R.string.freetext_edit_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.pageMargin, vertical = Dimens.l),
            verticalArrangement = Arrangement.spacedBy(Dimens.l),
        ) {
            Text(stringResource(R.string.freetext_edit_hint), color = c.textSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.s),
                    verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                tokens.forEachIndexed { index, token ->
                    TokenChip(token, ChineseText.pinyin(token)) {
                        onTokensChange(tokens.toMutableList().also { it.removeAt(index) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
                OutlinedTextField(newWord, { newWord = it.take(20) }, Modifier.weight(1f).testTag("freeText.addWord"),
                                  placeholder = { Text(stringResource(R.string.freetext_add_word)) }, singleLine = true)
                IconButton(onClick = {
                    val w = newWord.trim()
                    if (w.isNotEmpty()) { onTokensChange(tokens + w); newWord = "" }
                }, enabled = newWord.isNotBlank()) {
                    Icon(Icons.Filled.Add, stringResource(R.string.freetext_add_word), tint = c.primary)
                }
            }
            PrimaryButton(stringResource(R.string.freetext_start_practice), onStart, enabled = tokens.isNotEmpty(),
                          tag = "freeText.start")
        }
    }
}

/** 单个词条芯片：拼音注音 + 汉字 + 删除。汉字与拼音从左到右，不镜像 */
@Composable
private fun TokenChip(token: String, pinyin: String, onDelete: () -> Unit) {
    val c = Pt.colors
    val shape = RoundedCornerShape(Dimens.radius)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.clip(shape).background(c.surface).border(1.dp, c.border, shape),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(start = Dimens.m, top = Dimens.xs, bottom = Dimens.xs),
                   horizontalAlignment = Alignment.CenterHorizontally) {
                Text(pinyin, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Text(token, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                     color = c.textPrimary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Close, stringResource(R.string.common_delete), tint = c.textSecondary)
            }
        }
    }
}

/**
 * 自由文本的逐词练习：当前词 + 拼音 + 曲线 + 本次结果。对应 iOS `FreeWordPracticeView`。
 * 与声调练习页同一套版式与操作语义：底部操作栏钉死、录音键居中。左右两格是上一词 / 下一词。
 * 声调是由文本**自动推定**的，未经教师核对。
 */
@Composable
fun FreeWordPracticeScreen(tokens: List<String>, originalText: String, onBack: () -> Unit,
                           vm: FreeWordViewModel = viewModel()) {
    val c = Pt.colors
    val context = LocalContext.current
    val app = context.applicationContext as PinyintoneApp
    // 读出状态值：界面随之重组（用 `by` 委托而不读，就不会订阅）
    @Suppress("UNUSED_VARIABLE") val tick = vm.tick.collectAsStateWithLifecycle().value
    val playing by vm.player.playing.collectAsStateWithLifecycle()
    var index by rememberSaveable { mutableIntStateOf(0) }
    var savedTick by remember { mutableIntStateOf(0) }
    val s = vm.session
    val word = tokens.getOrElse(index) { "" }
    val record = rememberMicGate(onGranted = vm::toggleRecording, onDenied = vm::onPermissionDenied)

    LaunchedEffect(word) {
        vm.session.originalText = originalText
        vm.prepare(word)
    }
    fun leave() { vm.leave(); onBack() }
    BackHandler { leave() }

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

    @Suppress("UNUSED_VARIABLE") val st = savedTick
    val saved = app.savedWords.contains(word)
    Scaffold(
        containerColor = c.background,
        topBar = {
            BackTopBar(stringResource(R.string.stage3_title), ::leave) {
                IconButton(onClick = vm::toggleSample, enabled = !s.isRecording, modifier = Modifier.testTag("freeText.listen")) {
                    Icon(if (playing) Icons.Filled.Close else Icons.Filled.PlayArrow,
                         stringResource(if (playing) R.string.sample_stop else R.string.play_sample), tint = c.primary)
                }
                IconButton(onClick = { app.savedWords.toggle(word); savedTick++ }, enabled = word.isNotEmpty(),
                           modifier = Modifier.testTag("freeText.save")) {
                    Icon(if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                         stringResource(R.string.save_word), tint = c.primary)
                }
            }
        },
        bottomBar = {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(Modifier.fillMaxWidth().background(c.background).navigationBarsPadding()) {
                    Divider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            BarButton({ Icon(Icons.Filled.ArrowBack, null, tint = c.primary) },
                                      stringResource(R.string.bar_prev), stringResource(R.string.freetext_prev),
                                      enabled = index > 0 && !s.isRecording, onClick = { index-- },
                                      modifier = Modifier.testTag("freeText.prev"))
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            RecordButton(
                                isRecording = s.isRecording, enabled = word.isNotEmpty(),
                                label = stringResource(if (s.isRecording) R.string.record_stop else R.string.record_start),
                                caption = stringResource(if (s.isRecording) R.string.bar_stop else R.string.record_short),
                                state = "", onClick = { if (s.isRecording) vm.toggleRecording() else record() },
                            )
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            BarButton({ Icon(Icons.Filled.ArrowForward, null, tint = c.primary) },
                                      stringResource(R.string.bar_next), stringResource(R.string.freetext_next),
                                      enabled = index < tokens.size - 1 && !s.isRecording, onClick = { index++ },
                                      modifier = Modifier.testTag("freeText.next"))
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
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text("${index + 1} / ${tokens.size}", style = MaterialTheme.typography.bodyMedium,
                     color = c.textSecondary)
                Text(word, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = c.textPrimary, textAlign = TextAlign.Center)
                Text(s.pinyin, style = MaterialTheme.typography.titleLarge, color = c.textSecondary,
                     textAlign = TextAlign.Center)
            }
            F0Chart(s.reference, s.learnerCurve, Modifier.fillMaxWidth().height(220.dp),
                    referenceLegend = R.string.freetext_legend_ideal)

            s.failure?.let { f ->
                FailureBlock(
                    stringResource(when (f) {
                        joy.pinyintone.core.practice.FreeWordSession.Failure.MICROPHONE_DENIED -> R.string.tone_fail_mic_denied
                        joy.pinyintone.core.practice.FreeWordSession.Failure.MICROPHONE_UNAVAILABLE -> R.string.tone_retry_mic_unavailable
                        joy.pinyintone.core.practice.FreeWordSession.Failure.INTERRUPTED -> R.string.tone_fail_interrupted
                        else -> R.string.tone_retry_no_voice
                    }),
                    if (f.offersSettings) stringResource(R.string.onboarding_open_settings) else null,
                    { openAppSettings(context) },
                )
            }

            s.feedback?.let { fb ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.s)) {
                    Divider()
                    SectionTitle(stringResource(R.string.result_title))
                    val a11y = stringResource(R.string.result_score_a11y, fb.score)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            StatusLabel(if (fb.passed) StatusKind.SUCCESS else StatusKind.NEUTRAL,
                                        stringResource(if (fb.passed) R.string.result_passed else R.string.result_not_passed),
                                        prominent = true)
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = a11y },
                                verticalAlignment = Alignment.Bottom) {
                                Text("${fb.score}", style = MaterialTheme.typography.headlineSmall,
                                     fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                Text(" / 100", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                            }
                        }
                    }
                    // 被走势幅度闸门拦下：分数说明不了原因，给一句整词提示
                    if (fb.flatContour) {
                        Text(stringResource(R.string.advice_add_movement), Modifier.testTag("freeText.gateHint"),
                             color = c.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                    Divider()
                }
            }
        }
    }
}

/** 我的词条：本机收藏的练习词，点一下再练，可删除。对应 iOS `SavedWordsView` */
@Composable
fun SavedWordsScreen(onBack: () -> Unit, onPractice: (String) -> Unit) {
    val c = Pt.colors
    val app = LocalContext.current.applicationContext as PinyintoneApp
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val t = tick
    val words = app.savedWords.words
    Scaffold(containerColor = c.background,
             topBar = { BackTopBar(stringResource(R.string.saved_words_title), onBack) }) { padding ->
        if (words.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize().padding(Dimens.xl), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.saved_words_empty), color = c.textSecondary, textAlign = TextAlign.Center,
                     modifier = Modifier.testTag("saved.empty"))
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                   .padding(horizontal = Dimens.pageMargin)) {
            for (entry in words) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { onPractice(entry.word) }
                        .padding(vertical = Dimens.s), verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Dimens.s)) {
                                Text(entry.word, style = MaterialTheme.typography.titleLarge,
                                     fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                ToneGlyphRow(entry.tones)
                            }
                            Text(entry.pinyin, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                        }
                    }
                    // 练过几次。只陈述次数，不给分数着色——这是练习日志，不是成绩单
                    if (entry.practiceCount > 0) {
                        Text(stringResource(R.string.saved_words_practice_count, entry.practiceCount),
                             style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    }
                    IconButton(onClick = { app.savedWords.remove(entry.word); tick++ }) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.common_delete), tint = c.textSecondary,
                             modifier = Modifier.size(22.dp))
                    }
                }
                Divider()
            }
        }
    }
}
