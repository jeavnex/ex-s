package app.exs.client

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-mdpi")
class CatalogUiTest {
    @get:Rule val compose = createComposeRule()

    private fun catalog(tv: Boolean) {
        compose.setContent {
            var state by remember { mutableStateOf(ExsState(television = tv, loading = false,
                cards = listOf(MediaCard("https://ex-fs.net/film/1-test.html", "Тестовый фильм")))) }
            ExsApp(state,
                onSection = { state = state.copy(section = it) },
                onOpen = { state = state.copy(screen = AppScreen.DETAIL, detail = MediaDetail(it,
                    players = listOf(PlayerChoice(0, "EX-FS HD")))) },
                onSearch = { state = state.copy(query = it) }, onPlay = {},
                onBack = { state = state.copy(screen = AppScreen.CATALOG) },
                onLogin = {}, onRefresh = {}, onUpdate = {},
                onDiagnostics = { state = state.copy(screen = AppScreen.DIAGNOSTICS) },
                onClearLogs = {}, onShareLogs = {}, onLoadMore = {}, onFavorite = {},
                onSize = { state = state.copy(largeCards = !state.largeCards) })
        }
    }

    @Test fun tvRestoresFilm() {
        catalog(true)
        compose.onNodeWithText("Тестовый фильм").performClick()
        compose.onNodeWithText("▶ EX-FS HD").assertIsFocused()
        compose.onNodeWithText("← Назад").performClick()
        compose.onNodeWithText("Тестовый фильм").assertIsFocused()
        compose.onNodeWithText("Тестовый фильм").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("▶ EX-FS HD").assertIsFocused()
    }

    @Test @Config(qualifiers = "w360dp-h720dp-port-mdpi", sdk = [29])
    fun phoneFiltersAndSettings() {
        catalog(false)
        compose.onNodeWithText("Год  ▾").performClick()
        compose.onNodeWithText("2025 год").performClick()
        compose.onNodeWithText("Сбросить").assertExists()
        compose.onNodeWithText("⚙").performClick()
        compose.onNodeWithText("Постеры · обычные").performClick()
        compose.onNodeWithText("Постеры · крупные").assertExists()
    }
}
