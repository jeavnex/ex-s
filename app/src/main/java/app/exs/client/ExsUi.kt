package app.exs.client

import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.focusable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay

private val Ink = Color(0xFF090E16)
private val Panel = Color(0xFF1B2738)
private val Cyan = Color(0xFF64F1CC)
private val Violet = Color(0xDF101925)
private val Muted = Color(0xFFA8B6C8)

@Composable
fun ExsApp(
    state: ExsState,
    onSection: (CatalogSection) -> Unit,
    onOpen: (MediaCard) -> Unit,
    onSearch: (String) -> Unit,
    onPlay: (Int) -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onUpdate: () -> Unit,
    onDiagnostics: () -> Unit,
    onClearLogs: () -> Unit,
    onShareLogs: () -> Unit,
    onLoadMore: () -> Unit,
    onFavorite: () -> Unit,
    onSize: () -> Unit,
) {
    MaterialTheme {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(Color(0xFF194041), Ink), center = Offset(900f, 80f), radius = 1500f)
            )
        ) {
            when (state.screen) {
                AppScreen.CATALOG -> CatalogScreen(state, onSection, onOpen, onSearch, onLogin, onRefresh, onUpdate, onDiagnostics, onLoadMore)
                AppScreen.DETAIL -> DetailScreen(state, onPlay, onBack, onFavorite)
                AppScreen.DIAGNOSTICS -> DiagnosticsScreen(state, onBack, onClearLogs, onShareLogs, onSize, onUpdate)
                AppScreen.PLAYER, AppScreen.LOGIN -> Unit
            }
            if (state.loading && state.screen != AppScreen.PLAYER) LoadingLayer()
            state.error?.let { ErrorBanner(it, onRefresh) }
        }
    }
}

@Composable
private fun CatalogScreen(
    state: ExsState,
    onSection: (CatalogSection) -> Unit,
    onOpen: (MediaCard) -> Unit,
    onSearch: (String) -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onUpdate: () -> Unit,
    onDiagnostics: () -> Unit,
    onLoadMore: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        val compact = !state.television
        if (compact) PhoneCatalog(state, onSection, onOpen, onSearch, onLogin, onRefresh, onUpdate, onDiagnostics, onLoadMore)
        else TvCatalog(state, onSection, onOpen, onSearch, onLogin, onRefresh, onUpdate, onDiagnostics, onLoadMore)
    }
}

@Composable
private fun PhoneCatalog(
    state: ExsState,
    onSection: (CatalogSection) -> Unit,
    onOpen: (MediaCard) -> Unit,
    onSearch: (String) -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onUpdate: () -> Unit,
    onDiagnostics: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val landscape = LocalConfiguration.current.screenHeightDp < 480
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).padding(start = 16.dp, top = 10.dp, end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (landscape) SearchBox(state.query, onSearch, Modifier.weight(1f))
                else Brand(Modifier.weight(1f), compact = true)
                Spacer(Modifier.width(7.dp))
                CompactAction(if (state.loggedIn) "Аккаунт" else "Войти", onLogin)
                Spacer(Modifier.width(7.dp))
                VersionBadge(state, onUpdate)
                Spacer(Modifier.width(7.dp))
                CompactAction("⚙", onDiagnostics)
            }
            if (!landscape) {
                Spacer(Modifier.height(12.dp))
                SearchBox(state.query, onSearch)
            }
            Spacer(Modifier.height(8.dp))
            FilterBar(state, onSection)
            Spacer(Modifier.height(8.dp))
            if (!landscape) {
                CatalogHeading(state)
                Spacer(Modifier.height(10.dp))
            }
            CatalogGrid(state, onOpen, onRefresh, onLoadMore, compact = true, modifier = Modifier.weight(1f))
        }
        PhoneNavigation(state.section, onSection)
    }
}

@Composable
private fun TvCatalog(
    state: ExsState,
    onSection: (CatalogSection) -> Unit,
    onOpen: (MediaCard) -> Unit,
    onSearch: (String) -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onUpdate: () -> Unit,
    onDiagnostics: () -> Unit,
    onLoadMore: () -> Unit,
) {
    Row(Modifier.fillMaxSize().padding(start = 26.dp, top = 22.dp, end = 28.dp, bottom = 20.dp)) {
        TvNavigation(state, onSection, onLogin, onUpdate, onDiagnostics)
        Spacer(Modifier.width(26.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchBox(state.query, onSearch, Modifier.weight(1f))
                FocusPill("Настройки", false, onDiagnostics)
                FocusPill("↻ Обновить", false, onUpdate)
            }
            Spacer(Modifier.height(12.dp))
            FilterBar(state, onSection)
            Spacer(Modifier.height(16.dp))
            CatalogHeading(state)
            Spacer(Modifier.height(12.dp))
            CatalogGrid(state, onOpen, onRefresh, onLoadMore, compact = false, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CatalogHeading(state: ExsState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (state.query.isBlank()) state.section.label else "Поиск · ${state.query}",
            modifier = Modifier.weight(1f), color = Color.White, fontSize = if (state.television) 28.sp else 22.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        InfoChip("${state.cards.size}" + if (state.nextPage.isBlank()) "" else "+")
    }
}

@Composable
private fun FilterBar(state: ExsState, onSection: (CatalogSection) -> Unit) {
    var category by rememberSaveable { mutableStateOf("") }
    val groups = mapOf("Жанр" to "/genre/", "Год" to "/year/", "Страна" to "/country/")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        groups.forEach { (name, prefix) ->
            val selected = state.section.path.startsWith(prefix) && state.query.isBlank()
            FocusPill(if (selected) state.section.label else "$name  ▾", selected, { category = name }, compact = true)
        }
        if (!state.television) FocusPill("Шоу", state.section == CatalogSection.SHOWS, { onSection(CatalogSection.SHOWS) }, compact = true)
        if (!state.section.primary || state.query.isNotBlank()) FocusPill("Сбросить", false, { onSection(CatalogSection.HOME) }, compact = true)
    }
    if (category in groups) Dialog(onDismissRequest = { category = "" }) {
        val first = remember { FocusRequester() }
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).background(Ink, RoundedCornerShape(22.dp)).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(category, Modifier.weight(1f), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                FocusPill("Закрыть", false, { category = "" }, compact = true)
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CatalogSection.entries.filter { it.path.startsWith(groups.getValue(category)) }.forEachIndexed { index, item ->
                    NavItem(if (item == state.section) "✓" else "·", item.label, item == state.section,
                        { category = ""; onSection(item) }, if (index == 0) Modifier.focusRequester(first) else Modifier)
                }
            }
        }
        LaunchedEffect(Unit) { withFrameNanos { }; first.requestFocus() }
    }
}

@Composable
private fun Brand(modifier: Modifier = Modifier, compact: Boolean = false) {
    Column(modifier) {
        Text("EX-S", color = Color.White, fontSize = if (compact) 29.sp else 34.sp, fontWeight = FontWeight.Black)
        Text("КИНО   /   TV", color = Cyan, fontSize = 9.sp, letterSpacing = 2.sp)
    }
}

@Composable
private fun TvNavigation(state: ExsState, onSection: (CatalogSection) -> Unit, onLogin: () -> Unit, onUpdate: () -> Unit, onDiagnostics: () -> Unit) {
    val first = remember { FocusRequester() }
    Column(Modifier.width(184.dp).fillMaxHeight().background(Color(0x80090E16), RoundedCornerShape(20.dp)).padding(8.dp).verticalScroll(rememberScrollState())) {
        Brand(Modifier.padding(start = 10.dp, bottom = 18.dp))
        CatalogSection.entries.filter { it.primary }.forEachIndexed { index, section ->
            NavItem(
                icon = when (section) {
                    CatalogSection.HOME -> "⌂"
                    CatalogSection.MOVIES -> "▶"
                    CatalogSection.SERIES -> "▤"
                    CatalogSection.CARTOONS -> "◇"
                    CatalogSection.SHOWS -> "▣"
                    CatalogSection.FAVORITES -> "♥"
                    else -> "•"
                },
                label = section.label,
                selected = state.section == section,
                onClick = { onSection(section) },
                modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
            )
            Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(if (state.loggedIn) state.accountName.ifBlank { "ВХОД ВЫПОЛНЕН" } else "АККАУНТ EX-FS", color = Muted, fontSize = 9.sp, modifier = Modifier.padding(start = 10.dp, bottom = 5.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        NavItem(if (state.loggedIn) "●" else "○", if (state.loggedIn) "Аккаунт" else "Войти", false, onLogin)
        Spacer(Modifier.height(6.dp))
        VersionBadge(state, onUpdate)
        Spacer(Modifier.height(6.dp))
        NavItem("⚙", "Настройки", false, onDiagnostics)
    }
    LaunchedEffect(Unit) { if (state.detail == null || state.cards.isEmpty()) runCatching { first.requestFocus() } }
}

@Composable
private fun PhoneNavigation(selected: CatalogSection, onSection: (CatalogSection) -> Unit) {
    val destinations = listOf(
        Triple(CatalogSection.HOME, "⌂", "Главная"),
        Triple(CatalogSection.MOVIES, "▶", "Фильмы"),
        Triple(CatalogSection.SERIES, "▤", "Сериалы"),
        Triple(CatalogSection.CARTOONS, "◇", "Мультфильмы"),
        Triple(CatalogSection.FAVORITES, "♥", "Избранное"),
    )
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF101D2D)).padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        destinations.forEach { (section, icon, label) ->
            val active = selected == section
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onSection(section) }.padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(icon, color = if (active) Cyan else Muted, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(label, color = if (active) Color.White else Muted, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun NavItem(icon: String, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().height(46.dp).onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick)
            .border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp)).background(if (focused) Cyan else if (selected) Panel else Color.Transparent, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, color = if (focused) Ink else Cyan, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
        Text(label, color = if (focused) Ink else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun CompactAction(label: String, onClick: () -> Unit) = Text(
    label,
    color = Color.White,
    fontSize = 13.sp,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.clip(RoundedCornerShape(11.dp)).background(Panel).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
)

@Composable
private fun VersionBadge(state: ExsState, onClick: () -> Unit) {
    val status = when (state.updateStatus) {
        UpdateStatus.CHECKING -> "проверка…"
        UpdateStatus.CURRENT -> "актуальна"
        UpdateStatus.OUTDATED -> "обновить до ${state.latestVersion}"
        UpdateStatus.UNAVAILABLE -> "проверить"
    }
    val color = when (state.updateStatus) {
        UpdateStatus.CURRENT -> Color(0xFF6EE7A8)
        UpdateStatus.OUTDATED -> Color(0xFFFFC857)
        else -> Muted
    }
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.onFocusChanged { focused = it.isFocused }.border(2.dp, if (focused) Cyan else Color.Transparent, RoundedCornerShape(11.dp)).clip(RoundedCornerShape(11.dp)).background(Panel).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("EX-S ${BuildConfig.VERSION_NAME}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(status, color = color, fontSize = 8.sp, maxLines = 1)
    }
}

@Composable
private fun CatalogGrid(state: ExsState, onOpen: (MediaCard) -> Unit, onRefresh: () -> Unit, onLoadMore: () -> Unit, compact: Boolean, modifier: Modifier = Modifier) {
    val gridState = key(state.section, state.query) { rememberLazyGridState() }
    val restoredCard = remember { FocusRequester() }
    val restoreUrl = state.detail?.card?.url?.takeIf { url -> state.cards.any { it.url == url } } ?: if (state.detail != null) state.cards.firstOrNull()?.url else null
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(state.cards, state.loading) {
        val index = state.cards.indexOfFirst { it.url == restoreUrl }
        if (!restored && !compact && index >= 0 && !state.loading) {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) gridState.scrollToItem(index)
            withFrameNanos { }
            runCatching { restoredCard.requestFocus() }
            restored = true
        }
    }
    if (!state.loading && state.cards.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            EmptyState(if (state.section == CatalogSection.FAVORITES) "Войдите в аккаунт или добавьте фильмы в закладки на EX-FS" else "В этом разделе пока ничего не найдено", onRefresh)
        }
    } else {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(if (state.largeCards) { if (compact) 170.dp else 195.dp } else if (compact) 120.dp else 140.dp),
            modifier = modifier,
            contentPadding = PaddingValues(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 22.dp),
        ) { items(state.cards, key = { it.url }) { card ->
            MediaPoster(card, onOpen, if (card.url == restoreUrl) Modifier.focusRequester(restoredCard) else Modifier)
        }
            if (state.nextPage.isNotBlank()) item(key = "load-more", span = { GridItemSpan(maxLineSpan) }) {
                FocusPill(if (state.loadingMore) "Загружаем…" else "Показать ещё", false, onLoadMore)
            }
        }
    }
}

@Composable
private fun SearchBox(value: String, onSearch: (String) -> Unit, modifier: Modifier = Modifier) {
    val manager = LocalFocusManager.current
    var text by remember(value) { mutableStateOf(value) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(text) {
        if (text.trim() != value) { delay(450); onSearch(text) }
    }
    Row(
        modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp))
            .background(if (focused) Color(0xFF203A57) else Panel)
            .border(if (focused) 2.dp else 1.dp, if (focused) Cyan else Color(0x334A6480), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⌕", color = Cyan, fontSize = 28.sp)
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(120) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(text); manager.clearFocus() }),
            modifier = Modifier.weight(1f),
            interactionSource = interaction,
            textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
            cursorBrush = SolidColor(Cyan),
            singleLine = true,
            decorationBox = { inner -> if (text.isEmpty()) Text("По всему каталогу", color = Muted, fontSize = 18.sp); inner() },
        )
        if (text.isNotEmpty()) FocusPill("×", false, { text = ""; onSearch("") }, compact = true)
    }
}

@Composable
private fun MediaPoster(item: MediaCard, onOpen: (MediaCard) -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    var imageFailed by remember(item.poster) { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .clickable { onOpen(item) },
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.69f).clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF17283B))
                .border(if (focused) 4.dp else 1.dp, if (focused) Cyan else Color(0x334A6480), RoundedCornerShape(14.dp))
        ) {
            Text("EX-S", color = Color(0x556B829B), fontSize = 24.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.Center))
            if (!imageFailed) PosterImage(item.poster, item.title, Modifier.fillMaxSize()) { imageFailed = true }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xC9000000)), startY = 300f)))
            if (item.badge.isNotBlank()) {
                Text(item.badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Violet, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 4.dp))
            }
            if (focused) {
                Text("▶", color = Ink, fontSize = 22.sp, modifier = Modifier.align(Alignment.Center).background(Cyan, RoundedCornerShape(50)).padding(horizontal = 15.dp, vertical = 10.dp))
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(item.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (item.meta.isNotBlank()) Text(item.meta, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DetailScreen(state: ExsState, onPlay: (Int) -> Unit, onBack: () -> Unit, onFavorite: () -> Unit) {
    val detail = state.detail ?: return
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF10243B), Ink)))) {
        val compact = !state.television
        if (compact) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
                FocusPill("← Назад", false, onBack)
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.Top) {
                    PosterImage(detail.card.poster, detail.card.title, Modifier.width(112.dp).aspectRatio(.69f).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(detail.card.title, color = Color.White, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Black)
                        if (detail.originalTitle.isNotBlank()) Text(detail.originalTitle, color = Muted, fontSize = 15.sp)
                        if (detail.rating.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoChip("★ ${detail.rating}") }
                    }
                }
                Spacer(Modifier.height(18.dp))
                PlayerButtons(detail, onPlay, onFavorite)
                if (detail.card.meta.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    InfoChip(detail.card.meta)
                }
                if (detail.facts.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text(detail.facts, color = Muted, fontSize = 14.sp) }
                Spacer(Modifier.height(16.dp))
                Text(detail.description, color = Color(0xFFE1E8F0), fontSize = 16.sp, lineHeight = 23.sp)
                Spacer(Modifier.height(26.dp))
            }
        } else {
            Row(Modifier.fillMaxSize().padding(42.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).widthIn(max = 760.dp).verticalScroll(rememberScrollState())) {
                    FocusPill("← Назад", false, onBack)
                    Spacer(Modifier.height(30.dp))
                    Text(detail.card.title, color = Color.White, fontSize = 42.sp, lineHeight = 48.sp, fontWeight = FontWeight.Black)
                    if (detail.originalTitle.isNotBlank()) Text(detail.originalTitle, color = Muted, fontSize = 19.sp)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (detail.rating.isNotBlank()) InfoChip("★ ${detail.rating}")
                        if (detail.card.meta.isNotBlank()) InfoChip(detail.card.meta)
                    }
                    Spacer(Modifier.height(16.dp))
                    PlayerButtons(detail, onPlay, onFavorite)
                    Spacer(Modifier.height(20.dp))
                    Text(detail.description, color = Color(0xFFE1E8F0), fontSize = 17.sp, lineHeight = 25.sp, modifier = Modifier.focusable())
                    if (detail.facts.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text(detail.facts, color = Muted, fontSize = 14.sp, maxLines = 3) }
                    Spacer(Modifier.height(12.dp))
                    Text("OK — пуск/пауза · ←/→ — перемотка · ↑ — озвучка и серии · ↓ — указатель · Назад — закрыть · Menu — журнал", color = Muted, fontSize = 13.sp)
                }
                Spacer(Modifier.width(42.dp))
                PosterImage(detail.card.poster, detail.card.title, Modifier.width(260.dp).aspectRatio(.69f).clip(RoundedCornerShape(22.dp)).border(1.dp, Color(0x445BD6FF), RoundedCornerShape(22.dp)))
            }
        }
    }
}

@Composable
private fun PlayerButtons(detail: MediaDetail, onPlay: (Int) -> Unit, onFavorite: () -> Unit) {
    if (detail.players.isEmpty()) {
        Text("Нет доступных плееров", color = Muted)
    }
    val firstPlayer = remember { FocusRequester() }
    if (detail.players.isNotEmpty()) LaunchedEffect(detail.players) {
        withFrameNanos { }
        runCatching { firstPlayer.requestFocus() }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        detail.favorite?.let { FocusPill(if (it) "♥ Убрать" else "♡ В избранное", it, onFavorite) }
        detail.players.forEachIndexed { position, player ->
            FocusPill(if (position == 0) "▶ ${player.label}" else player.label, position == 0, onClick = { onPlay(player.index) }, modifier = if (position == 0) Modifier.focusRequester(firstPlayer) else Modifier)
        }
    }
}

@Composable
private fun DiagnosticsScreen(state: ExsState, onBack: () -> Unit, onClear: () -> Unit, onShare: () -> Unit, onSize: () -> Unit, onUpdate: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
    val clipboard = LocalClipboardManager.current
    val report = remember(state.logs) {
        buildString {
            appendLine("EX-S ${BuildConfig.VERSION_NAME}")
            appendLine("Экран: ${state.screen}; раздел: ${state.section.label}")
            appendLine("--- ЖУРНАЛ ---")
            append(state.logs.joinToString("\n"))
        }
    }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FocusPill("← Назад", false, onBack, compact = true, modifier = Modifier.focusRequester(first))
            Text("Настройки", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusPill(if (state.largeCards) "Постеры · крупные" else "Постеры · обычные", state.largeCards, onSize, compact = true)
            FocusPill("EX-S ${BuildConfig.VERSION_NAME} · Проверить", false, onUpdate, compact = true)
        }
        Spacer(Modifier.height(12.dp))
        Text("Диагностика", color = Cyan, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (LocalConfiguration.current.screenHeightDp >= 480) Text("Повторите проблему и вернитесь сюда. Перед отправкой проверьте журнал.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xCC050B13), RoundedCornerShape(12.dp)).padding(12.dp)) {
            SelectionContainer {
                Text(
                    if (state.logs.isEmpty()) "Журнал пока пуст." else report,
                    color = Color(0xFFD8E4F0), fontSize = 11.sp, lineHeight = 16.sp,
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).focusable(),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusPill("Копировать", true, { clipboard.setText(AnnotatedString(report)) }, compact = true)
            FocusPill("Отправить", false, onShare, compact = true)
            FocusPill("Очистить", false, onClear, compact = true)
        }
    }
}

@Composable
fun LoginChrome(error: String?, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Ink).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayerControl("← Назад", onBack)
        Spacer(Modifier.width(12.dp))
        Text(error ?: "Вход EX-FS · На TV: ↑/↓ — поле, OK — ввод, Назад — закрыть клавиатуру", color = Color.White, fontSize = 12.sp)
    }
}

@Composable
fun PlayerChrome(
    state: ExsState,
    onBack: () -> Unit,
    onRotate: () -> Unit,
    onChoices: () -> Unit,
) {
    var chromeVisible by remember(state.detail?.card?.url) { mutableStateOf(true) }
    LaunchedEffect(state.playerReady) {
        if (state.playerReady) {
            delay(1800)
            chromeVisible = false
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (!state.playerReady) {
            Column(Modifier.fillMaxSize().background(Color.Black), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (state.error == null) CircularProgressIndicator(color = Cyan)
                Spacer(Modifier.height(16.dp))
                Text(state.error ?: "Готовим плеер…", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(if (state.television) "↑ Озвучка и серии    ↓ Указатель    Назад — выход" else "Назад — выйти из просмотра", color = Muted, fontSize = 13.sp)
            }
        }
        if (state.television) return@Box
        if (chromeVisible) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0xB307111F)).padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                PlayerControl("← Назад", onBack)
                Text(state.detail?.card?.title.orEmpty(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                PlayerControl("Выбор", onChoices)
                PlayerControl("×", { chromeVisible = false })
                if (!state.television) PlayerControl("↻", onRotate)
            }
        } else {
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { PlayerControl("Меню", { chromeVisible = true }) }
        }
    }
}

@Composable
private fun PlayerControl(label: String, onClick: () -> Unit, accent: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    Text(
        label,
        color = if (accent || focused) Ink else Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.onFocusChanged { focused = it.isFocused }.clip(RoundedCornerShape(11.dp))
            .background(if (accent || focused) Cyan else Color(0xFF24354A)).clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 11.dp),
    )
}

@Composable
private fun PosterImage(url: String, title: String?, modifier: Modifier, onError: () -> Unit = {}) {
    val context = LocalContext.current
    val request = remember(context, url) { ImageRequest.Builder(context).data(url).crossfade(true).build() }
    AsyncImage(model = request, contentDescription = title, modifier = modifier.background(Color(0xFF17283B)), contentScale = ContentScale.Crop, onError = { onError() })
}

@Composable private fun InfoChip(text: String) = Text(text, color = Color.White, fontSize = 13.sp, modifier = Modifier.background(Color(0x5535D4FF), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp))

@Composable
private fun FocusPill(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    Text(
        label, color = if (focused) Ink else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick)
            .background(if (focused) Cyan else if (selected) Color(0xFF176050) else Panel, RoundedCornerShape(12.dp))
            .border(if (focused) 3.dp else 1.dp, if (selected || focused) Cyan else Color(0x334A6480), RoundedCornerShape(12.dp))
            .padding(horizontal = if (compact) 12.dp else 17.dp, vertical = if (compact) 10.dp else 12.dp),
    )
}

@Composable private fun LoadingLayer() = Box(Modifier.fillMaxSize().background(Color(0x8807111F)), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan) }

@Composable
private fun ErrorBanner(message: String, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF7F1D1D)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, color = Color.White, modifier = Modifier.weight(1f))
        Text("Повторить", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = retry).padding(8.dp))
    }
}

@Composable
private fun EmptyState(message: String, retry: () -> Unit) = Column(Modifier.fillMaxWidth().padding(50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(message, color = Muted, fontSize = 18.sp)
    Spacer(Modifier.height(16.dp))
    FocusPill("Повторить", false, retry)
}
