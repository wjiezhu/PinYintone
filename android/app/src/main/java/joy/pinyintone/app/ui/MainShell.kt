package joy.pinyintone.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import joy.pinyintone.app.R
import joy.pinyintone.app.ui.aspiration.AspirationScreen
import joy.pinyintone.app.ui.freetext.FreeTextInputScreen
import joy.pinyintone.app.ui.freetext.FreeTextUnsupportedScreen
import joy.pinyintone.app.ui.freetext.FreeWordPracticeScreen
import joy.pinyintone.app.ui.freetext.SavedWordsScreen
import joy.pinyintone.app.ui.freetext.TokenEditorScreen
import joy.pinyintone.app.ui.history.HistoryScreen
import joy.pinyintone.app.ui.home.HomeScreen
import joy.pinyintone.app.ui.practice.TonePracticeScreen
import joy.pinyintone.app.ui.practice.TonePracticeViewModel
import joy.pinyintone.app.ui.research.ResearchFlowScreen
import joy.pinyintone.app.ui.research.SurveyScreen
import joy.pinyintone.app.ui.settings.DiagnosticsScreen
import joy.pinyintone.app.ui.settings.HelpScreen
import joy.pinyintone.app.ui.settings.IssueReportScreen
import joy.pinyintone.app.ui.settings.SettingsScreen
import joy.pinyintone.app.ui.theme.Pt

/** 一级页签：练习、记录、设置。对应 iOS `MainTabView`（学生没有教师页签） */
enum class Tab { PRACTICE, HISTORY, SETTINGS }

/** 推进去的页面。页面少，不引导航库 */
sealed class Route {
    data class Tone(val lexemeID: String?) : Route()
    object Aspiration : Route()
    object FreeTextInput : Route()
    object FreeTextUnsupported : Route()
    data class TokenEditor(val originalText: String) : Route()
    data class FreeWords(val tokens: List<String>, val originalText: String) : Route()
    object SavedWords : Route()
    object ResearchFlow : Route()
    data class Survey(val formKey: String) : Route()
    object Diagnostics : Route()
    object Help : Route()
    object IssueReport : Route()
    object LanguagePicker : Route()
}

/**
 * 登录后的主界面。首次打开停在「练习」。底部导航只在三个一级页上显示；
 * 进入练习页等二级页面后隐藏——练习页底部有自己固定的操作栏（录音键位置不动）。
 */
@Composable
fun MainShell(practice: TonePracticeViewModel, onChooseLanguage: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.PRACTICE) }
    val stack = remember { mutableStateListOf<Route>() }
    /** 分词编辑页里改过的词（编辑页与练习页之间共用） */
    var tokens by remember { mutableStateOf(listOf<String>()) }

    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }
    BackHandler(enabled = stack.isEmpty() && tab != Tab.PRACTICE) { tab = Tab.PRACTICE }

    when (val top = stack.lastOrNull()) {
        null -> Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    Tab.PRACTICE -> HomeScreen(
                        onOpen = ::push,
                        onOpenTone = { id -> practice.openWord(id); push(Route.Tone(id)) },
                    )
                    Tab.HISTORY -> HistoryScreen()
                    Tab.SETTINGS -> SettingsScreen(practice, onOpen = ::push)
                }
            }
            BottomTabs(tab) { tab = it }
        }
        is Route.Tone -> TonePracticeScreen(practice, onBack = ::pop, onOpenSurvey = { push(Route.Survey(it)) })
        Route.Aspiration -> AspirationScreen(onBack = ::pop)
        Route.FreeTextInput -> FreeTextInputScreen(
            onBack = ::pop,
            onSegmented = { text, words -> tokens = words; push(Route.TokenEditor(text)) },
            onOpenSaved = { push(Route.SavedWords) },
        )
        Route.FreeTextUnsupported -> FreeTextUnsupportedScreen(onBack = ::pop)
        is Route.TokenEditor -> TokenEditorScreen(
            tokens = tokens, onTokensChange = { tokens = it }, onBack = ::pop,
            onStart = { push(Route.FreeWords(tokens, top.originalText)) },
        )
        is Route.FreeWords -> FreeWordPracticeScreen(top.tokens, top.originalText, onBack = ::pop)
        Route.SavedWords -> SavedWordsScreen(onBack = ::pop,
                                             onPractice = { word -> push(Route.FreeWords(listOf(word), "")) })
        Route.ResearchFlow -> ResearchFlowScreen(onClose = ::pop, onOpenSurvey = { pop(); push(Route.Survey(it)) })
        is Route.Survey -> SurveyScreen(top.formKey, onClose = ::pop)
        Route.Diagnostics -> DiagnosticsScreen(practice.player, onBack = ::pop)
        Route.Help -> HelpScreen(onBack = ::pop)
        Route.IssueReport -> IssueReportScreen(onBack = ::pop)
        Route.LanguagePicker -> joy.pinyintone.app.ui.onboarding.LanguagePickerScreen(
            onBack = ::pop, onChosen = { pop(); onChooseLanguage(it) })
    }
}

@Composable
private fun BottomTabs(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = Pt.colors
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = c.primary, selectedTextColor = c.primary, indicatorColor = c.sageSurface,
        unselectedIconColor = c.textSecondary, unselectedTextColor = c.textSecondary,
    )
    NavigationBar(containerColor = c.background) {
        for ((tab, icon, label) in listOf(
            Triple(Tab.PRACTICE, Icons.Filled.Home, R.string.tab_practice),
            Triple(Tab.HISTORY, Icons.AutoMirrored.Filled.List, R.string.tab_history),
            Triple(Tab.SETTINGS, Icons.Filled.Settings, R.string.tab_settings),
        )) {
            NavigationBarItem(
                selected = selected == tab, onClick = { onSelect(tab) },
                icon = { Icon(icon, null) }, label = { Text(stringResource(label)) },
                colors = colors, modifier = Modifier.testTag("tab.${tab.name.lowercase()}"),
            )
        }
    }
}
