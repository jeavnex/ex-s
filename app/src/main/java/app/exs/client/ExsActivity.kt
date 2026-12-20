package app.exs.client

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ExsActivity : ComponentActivity() {
    private var state by mutableStateOf(ExsState())
    private lateinit var web: WebView
    private lateinit var updateManager: UpdateManager
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenTapPending = false
    private val controls by lazy {
        PlayerControls(this, isTelevision, { customView ?: web }) { command("playerMenu", it) }
    }
    private val siteAdapter by lazy { assets.open("exfs-adapter.js").bufferedReader().use { it.readText() } }
    private var playStarted = 0L
    private var playbackSession = 0
    private var closingPlayback = false
    private var authEditing = false
    private var customContainer: FrameLayout? = null
    private var adapterReady = false
    private var pendingCommand: Pair<String, JSONObject>? = null
    private val recentLogs = mutableMapOf<String, Long>()
    private val isTelevision by lazy {
        val mode = (getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType
        mode == Configuration.UI_MODE_TYPE_TELEVISION || packageManager.hasSystemFeature("android.software.leanback")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = if (isTelevision) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        applyImmersive()
        createWebView()
        state = state.copy(television = isTelevision, largeCards = getPreferences(MODE_PRIVATE).getBoolean("large", false))
        updateManager = UpdateManager(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })
        val activityCallback = window.callback
        window.callback = object : android.view.Window.Callback by activityCallback {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                handlePlayerKey(event) || activityCallback.dispatchKeyEvent(event)
        }
        setContent {
            val savedScreens = rememberSaveableStateHolder()
            Box(Modifier.fillMaxSize()) {
                AndroidView(factory = { web }, modifier = Modifier.fillMaxSize(), update = { view ->
                    val surface = state.screen == AppScreen.LOGIN || (state.screen == AppScreen.PLAYER && state.playerReady)
                    val becomingVisible = surface && view.visibility != View.VISIBLE
                    view.visibility = if (surface) View.VISIBLE else View.INVISIBLE
                    view.isFocusable = surface
                    view.isFocusableInTouchMode = surface
                    if (becomingVisible) view.requestFocus()
                    if (!surface) view.clearFocus()
                })
                if (state.screen == AppScreen.CATALOG || state.screen == AppScreen.DETAIL || state.screen == AppScreen.DIAGNOSTICS) {
                    savedScreens.SaveableStateProvider("${state.screen}:${state.section}") {
                    ExsApp(state, ::openSection, ::openDetail, ::search, ::play, ::handleBack, ::openLogin, ::refresh,
                        { checkUpdates(true) }, ::openDiagnostics, ::clearLogs, ::shareLogs, ::loadMore, ::favorite) {
                            state = state.copy(largeCards = !state.largeCards)
                            getPreferences(MODE_PRIVATE).edit().putBoolean("large", state.largeCards).apply()
                        }
                    }
                }
                if (state.screen == AppScreen.PLAYER) {
                    PlayerChrome(state, ::handleBack, ::toggleOrientation, controls::open)
                }
                if (state.screen == AppScreen.LOGIN) LoginChrome(state.error, ::handleBack)
            }
        }
        addLog("Запуск EX-S ${BuildConfig.VERSION_NAME}; Android ${Build.VERSION.RELEASE}; SDK ${Build.VERSION.SDK_INT}; TV=$isTelevision")
        if (bridgeSupported()) web.loadUrl(SITE)
        checkUpdates(false)
    }

    private fun checkUpdates(showUpToDate: Boolean) {
        if (updateManager.isBusy) return
        state = state.copy(updateStatus = UpdateStatus.CHECKING)
        updateManager.check(showUpToDate) { release ->
            state = when {
                release == null -> state.copy(updateStatus = UpdateStatus.UNAVAILABLE)
                UpdateManager.compareVersions(release.version, BuildConfig.VERSION_NAME) > 0 ->
                    state.copy(updateStatus = UpdateStatus.OUTDATED, latestVersion = release.version)
                else -> state.copy(updateStatus = UpdateStatus.CURRENT, latestVersion = release.version)
            }
        }
    }

    private fun bridgeSupported() = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        web = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            overScrollMode = View.OVER_SCROLL_NEVER
            isFocusable = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadWithOverviewMode = false
            settings.useWideViewPort = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(true)
            settings.userAgentString += " EX-S/${BuildConfig.VERSION_NAME}" + if (isTelevision) " Android TV" else ""
        }
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(web, true) }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val frameScript = listOf("player-menu.js", "player-frame.js").joinToString("\n") { name ->
                assets.open(name).bufferedReader().use { it.readText() }
            }
            WebViewCompat.addDocumentStartJavaScript(web, frameScript, setOf("*"))
            // Do not wait for unrelated posters, ads and other providers to finish loading.
            WebViewCompat.addDocumentStartJavaScript(web, """
                if (window === window.top && sessionStorage.getItem('exs-pending-v2')) {
                  document.addEventListener('DOMContentLoaded', function () {
                    $siteAdapter
                  }, {once:true});
                }
            """.trimIndent(), setOf(SITE_ORIGIN))
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            state = state.copy(loading = false, error = "Обновите Android System WebView — он нужен для безопасной работы EX-S.")
            return
        }
        WebViewCompat.addWebMessageListener(web, "EXSBridge", setOf(SITE_ORIGIN)) { _, message, origin, mainFrame, _ ->
            if (!mainFrame || origin.scheme != "https" || origin.host != SITE_HOST) return@addWebMessageListener
            message.data?.takeIf { it.length < 1_500_000 }?.let { runCatching { onSiteEvent(JSONObject(it)) } }
        }
        web.webViewClient = object : WebViewClient() {
            @Deprecated("Android 6")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                !DomainPolicy.isAllowedTopLevel(url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && !DomainPolicy.isAllowedTopLevel(request.url.toString())

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (isProblemVideoPoster(request)) {
                    runOnUiThread { addLog("Заменён несовместимый постер видео: ${safeUrl(request.url.toString())}") }
                    return WebResourceResponse("image/gif", "binary", 200, "OK", mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store"), java.io.ByteArrayInputStream(TRANSPARENT_GIF))
                }
                if ((!request.isForMainFrame || DomainPolicy.isAllowedTopLevel(request.url.toString())) &&
                    !DomainPolicy.isBlockedResource(request.url.toString())) return null
                runOnUiThread { addLog("Заблокирован ресурс ${safeUrl(request.url.toString())}") }
                return WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                adapterReady = false
                addLog("Страница начала загрузку: ${safeUrl(url)}")
                if (state.screen == AppScreen.PLAYER) state = state.copy(playerReady = false, loading = true)
            }
            override fun onPageFinished(view: WebView, url: String?) {
                if (url != null && DomainPolicy.isAllowedTopLevel(url)) {
                    addLog("Страница загружена: ${safeUrl(url)}")
                    view.evaluateJavascript(siteAdapter, null)
                    CookieManager.getInstance().flush()
                }
            }
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel(); state = state.copy(loading = false, error = "Ошибка защищённого соединения с EX-FS.")
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                addLog("WebView ошибка ${error.errorCode}: ${safeUrl(request.url.toString())}")
                if (request.isForMainFrame) state = state.copy(loading = false, error = "EX-FS сейчас не отвечает. Проверьте сеть или доступ из вашей страны.")
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean = false
            override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                    addLog("Ошибка JS — ${safeUrl(message.sourceId())}, строка ${message.lineNumber()}")
                return true
            }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (state.screen != AppScreen.PLAYER || customView != null) { callback.onCustomViewHidden(); return }
                customView = view
                customViewCallback = callback
                val container = FrameLayout(this@ExsActivity)
                container.setBackgroundColor(Color.BLACK)
                container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                if (!isTelevision) container.addView(android.widget.Button(this@ExsActivity).apply {
                    text = "Меню"
                    alpha = .78f
                    setOnClickListener {
                        android.app.AlertDialog.Builder(this@ExsActivity)
                            .setItems(arrayOf("Озвучка и серии", "Повернуть", "Выйти из просмотра")) { _, choice ->
                                when (choice) {
                                    0 -> controls.open()
                                    1 -> toggleOrientation()
                                    else -> handleBack()
                                }
                            }.show()
                    }
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP or android.view.Gravity.END))
                customContainer = container
                (window.decorView as ViewGroup).addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                if (!isTelevision) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                addLog("Оригинальный плеер: нативный fullscreen открыт; поворот датчиком разрешён")
                applyImmersive()
            }
            override fun onHideCustomView() {
                if (state.screen == AppScreen.PLAYER && !closingPlayback) handleBack() else hideCustomView()
            }
        }
    }

    private fun command(name: String, payload: JSONObject = JSONObject()) {
        if (!bridgeSupported()) {
            state = state.copy(loading = false, error = "Обновите Android System WebView и перезапустите EX-S.")
            return
        }
        addLog("Команда: $name")
        if (!adapterReady) { pendingCommand = name to payload; addLog("Команда ожидает загрузки адаптера"); return }
        web.evaluateJavascript("window.EXSApp&&window.EXSApp.command(${JSONObject.quote(name)},${payload});", null)
    }

    private fun openSection(section: CatalogSection) {
        addLog("Раздел: ${section.label}")
        state = state.copy(section = section, detail = null, query = "", cards = emptyList(), nextPage = "", loadingMore = false, loading = true, error = null)
        if (section == CatalogSection.FAVORITES && !state.loggedIn && adapterReady) {
            openLogin()
            return
        }
        command("catalog", json("path" to section.path, "query" to ""))
    }
    private fun search(query: String) {
        state = state.copy(query = query.trim().take(120), detail = null, cards = emptyList(), nextPage = "", loadingMore = false, loading = true, error = null)
        command("catalog", json("path" to state.section.path, "query" to query.trim().take(120)))
    }
    private fun loadMore() {
        if (state.nextPage.isBlank() || state.loadingMore || state.loading) return
        state = state.copy(loadingMore = true, error = null)
        command("catalog", json("path" to state.section.path, "query" to state.query, "pageUrl" to state.nextPage))
    }
    private fun openDetail(card: MediaCard) {
        addLog("Открыта карточка")
        state = state.copy(screen = AppScreen.DETAIL, detail = MediaDetail(card), loading = true, error = null)
        command("detail", json("url" to card.url))
    }
    private fun play(index: Int) {
        val detail = state.detail ?: return
        addLog("Запуск плеера #$index")
        playStarted = SystemClock.elapsedRealtime()
        val session = ++playbackSession
        fullscreenTapPending = true
        if (!isTelevision) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        state = state.copy(screen = AppScreen.PLAYER, playerReady = false, loading = true, error = null)
        command("play", json("url" to detail.card.url, "player" to index))
        web.postDelayed({
            if (state.screen == AppScreen.PLAYER && !state.playerReady && session == playbackSession && state.loading)
                state = state.copy(loading = false, error = "Плеер не ответил. Нажмите «Назад» и выберите другой.")
        }, 25000)
    }
    private fun favorite() {
        val detail = state.detail ?: return
        if (state.loading || detail.favorite == null) return
        state = state.copy(loading = true, error = null)
        command("favorite", json("url" to detail.card.url))
    }

    private fun openLogin() {
        if (state.loggedIn) {
            android.app.AlertDialog.Builder(this).setTitle(state.accountName.ifBlank { "Аккаунт EX-FS" })
                .setPositiveButton("Избранное") { _, _ -> openSection(CatalogSection.FAVORITES) }
                .setNegativeButton("Выйти из аккаунта") { _, _ ->
                    openSection(CatalogSection.HOME)
                    command("logout")
                }.setNeutralButton("Назад", null).show()
            return
        }
        authEditing = false
        state = state.copy(screen = AppScreen.LOGIN, loading = false, error = null)
        command("login")
    }
    private fun openDiagnostics() { addLog("Открыта диагностика"); state = state.copy(screen = AppScreen.DIAGNOSTICS, loading = false, error = null) }
    private fun clearLogs() { state = state.copy(logs = emptyList()); addLog("Журнал очищен") }
    private fun shareLogs() {
        val report = diagnosticReport()
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "EX-S ${BuildConfig.VERSION_NAME} — диагностика")
            putExtra(Intent.EXTRA_TEXT, report)
        }, "Отправить журнал EX-S")) }.onFailure {
            android.widget.Toast.makeText(this, "Нет приложений для отправки. Нажмите «Копировать».", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    private fun refresh() {
        if (state.screen == AppScreen.CATALOG && state.cards.isNotEmpty() && state.nextPage.isNotEmpty() && state.error != null) {
            loadMore()
            return
        }
        state = state.copy(error = null, loading = true)
        if (!adapterReady && bridgeSupported()) {
            pendingCommand = null
            web.loadUrl(SITE)
        }
        when (state.screen) {
            AppScreen.CATALOG -> command("catalog", json("path" to state.section.path, "query" to state.query))
            AppScreen.DETAIL -> state.detail?.let { command("detail", json("url" to it.card.url)) }
            AppScreen.PLAYER -> state.detail?.let { command("play", json("url" to it.card.url, "player" to 0)) }
            AppScreen.LOGIN -> command("login")
            AppScreen.DIAGNOSTICS -> Unit
        }
    }
    private fun handleBack() {
        when (state.screen) {
            AppScreen.PLAYER -> {
                if (closingPlayback) return
                controls.close()
                playbackSession++
                closingPlayback = true
                fullscreenTapPending = false
                if (customView != null) hideCustomView()
                command("closePlayer")
                if (!isTelevision) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                state = state.copy(screen = AppScreen.DETAIL, playerReady = false, loading = false, error = null)
                // Navigation destroys every provider iframe, even cross-origin ones
                // that cannot be paused through the parent's DOM.
                adapterReady = false
                pendingCommand = null
                web.loadUrl(SITE)
                closingPlayback = false
            }
            AppScreen.LOGIN -> {
                if (!bridgeSupported()) {
                    state = state.copy(screen = AppScreen.CATALOG)
                    return
                }
                command("closeLogin")
                pendingCommand = null
                adapterReady = false
                state = state.copy(screen = AppScreen.CATALOG, loading = false, error = null)
                web.loadUrl(SITE)
                if (state.section == CatalogSection.FAVORITES) openSection(CatalogSection.HOME)
            }
            AppScreen.DETAIL -> state = state.copy(screen = AppScreen.CATALOG, loading = false, error = null)
            AppScreen.DIAGNOSTICS -> state = state.copy(screen = AppScreen.CATALOG, loading = false, error = null)
            AppScreen.CATALOG -> when {
                state.query.isNotEmpty() -> search("")
                state.section != CatalogSection.HOME -> openSection(CatalogSection.HOME)
                else -> moveTaskToBack(true)
            }
        }
    }

    // Fullscreen WebView owns a separate surface: Activity.onKeyDown is not
    // guaranteed to see its keys. Handle media actions before dispatch to it.
    private fun handlePlayerKey(event: KeyEvent): Boolean {
        if (state.screen == AppScreen.LOGIN && isTelevision) {
            if (authEditing && event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) {
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(web.windowToken, 0)
                    authEditing = false
                }
                return true
            }
            // The TV keyboard has its own window. Once it is dismissed, arrows
            // must navigate form fields even if it consumed the Back key itself.
            run {
                val action = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> "previous"
                    KeyEvent.KEYCODE_DPAD_DOWN -> "next"
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> "activate"
                    else -> null
                }
                if (action != null) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && adapterReady) {
                        if (action != "activate") authEditing = false
                        command("loginKey", json("action" to action))
                    }
                    return true
                }
            }
        }
        if (state.screen == AppScreen.PLAYER) {
            if (isTelevision && controls.handle(event)) return true
            if (isTelevision && (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (event.action == KeyEvent.ACTION_UP && state.playerReady) {
                    if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) controls.open() else controls.pointer()
                }
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) handleBack()
                return true
            }
            val action = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
                KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "toggle"
                KeyEvent.KEYCODE_MEDIA_REWIND -> "left"
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "right"
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (isTelevision) "toggle" else null
                KeyEvent.KEYCODE_DPAD_LEFT -> if (isTelevision) "left" else null
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (isTelevision) "right" else null
                else -> null
            }
            if (action != null) {
                if (event.action == KeyEvent.ACTION_DOWN && (event.repeatCount == 0 || action == "left" || action == "right")) {
                    addLog("Пульт: $action; repeat=${event.repeatCount}")
                    web.evaluateJavascript("window.EXSApp&&window.EXSApp.playerKey(${JSONObject.quote(action)});", null)
                }
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_MENU) {
                if (event.action == KeyEvent.ACTION_UP) { handleBack(); openDiagnostics() }
                return true
            }
        }
        return false
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (state.screen == AppScreen.PLAYER) when (keyCode) {
            KeyEvent.KEYCODE_BACK -> { handleBack(); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> return web.dispatchKeyEvent(event)
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (state.screen == AppScreen.PLAYER && keyCode in setOf(
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            )) return web.dispatchKeyEvent(event)
        return super.onKeyUp(keyCode, event)
    }

    private fun onSiteEvent(event: JSONObject) {
        val type = event.optString("type")
        if (type.matches(Regex("[a-zA-Z]{1,25}")) && type != "catalog") addLog("Событие сайта: $type")
        when (type) {
            "ready" -> {
                adapterReady = true
                val pending = pendingCommand; pendingCommand = null
                if (pending != null) command(pending.first, pending.second) else if (state.cards.isEmpty() && state.screen == AppScreen.CATALOG) openSection(state.section)
            }
            "favoriteChanged" -> {
                if (state.section == CatalogSection.FAVORITES && state.query.isEmpty() && !event.optBoolean("added"))
                    state = state.copy(cards = state.cards.filterNot { it.url == event.optString("url") })
                android.widget.Toast.makeText(this, if (event.optBoolean("added")) "Добавлено в избранное" else "Удалено из избранного", android.widget.Toast.LENGTH_SHORT).show()
            }
            "catalog" -> {
                if (event.optString("path") != state.section.path || event.optString("query") != state.query) return
                val cards = event.optJSONArray("items").objects().map {
                MediaCard(it.optString("url"), it.optString("title"), it.optString("poster"), it.optString("meta"), it.optString("badge"))
                }
                state = state.copy(cards = if (event.optBoolean("append")) (state.cards + cards).distinctBy { it.url } else cards,
                    nextPage = event.optString("nextPage"), loadingMore = false, loading = state.screen == AppScreen.DETAIL && state.loading, error = null)
            }
            "detail" -> {
                val old = state.detail?.card ?: return
                if (state.screen != AppScreen.DETAIL || old.url != event.optString("url")) return
                val players = event.optJSONArray("players").objects().mapIndexed { i, p -> PlayerChoice(p.optInt("index", i), p.optString("label", "Плеер ${i + 1}")) }
                val card = old.copy(title = event.optString("title", old.title), poster = event.optString("poster", old.poster), meta = event.optString("meta", old.meta))
                state = state.copy(detail = MediaDetail(card, event.optString("originalTitle"), event.optString("description"), event.optString("facts"), event.optString("rating"), if (event.isNull("favorite")) null else event.optBoolean("favorite"), players), loading = false, error = null)
            }
            "playerMenu" -> if (state.screen == AppScreen.PLAYER && state.playerReady) {
                val count = event.optJSONArray("groups")?.length()
                addLog(if (count != null) "Меню плеера: групп $count" else "Выбор передан: ${event.optBoolean("applied")}")
                controls.receive(event)
            }
            "playerReady" -> { if (state.screen != AppScreen.PLAYER) return; addLog("Окно плеера через ${SystemClock.elapsedRealtime() - playStarted} мс: ${safeUrl(event.optString("provider"))}"); state = state.copy(playerReady = true, loading = false, error = null) }
            "fullscreenRequest" -> {
                // Only tap the adapter's own fullscreen button, once per explicit Play action.
                // WebView requires a trusted gesture before it will show its fullscreen surface.
                if (state.screen == AppScreen.PLAYER && fullscreenTapPending && customView == null) {
                    fullscreenTapPending = false
                    val session = playbackSession
                    web.postDelayed({
                        if (session == playbackSession && state.screen == AppScreen.PLAYER && customView == null) {
                            val x = 24f * resources.displayMetrics.density
                            val y = 24f * resources.displayMetrics.density
                            val time = SystemClock.uptimeMillis()
                            val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0)
                            val up = MotionEvent.obtain(time, time + 60, MotionEvent.ACTION_UP, x, y, 0)
                            web.dispatchTouchEvent(down)
                            web.dispatchTouchEvent(up)
                            down.recycle(); up.recycle()
                            addLog("Оригинальный плеер: запрошен нативный fullscreen")
                        }
                    }, 200)
                }
            }
            "diagnostic" -> if (state.screen == AppScreen.PLAYER) addLog("Плеер +${SystemClock.elapsedRealtime() - playStarted} мс: ${event.optString("message")}")
            "authInput" -> {
                if (state.screen != AppScreen.LOGIN) return
                authEditing = true
                web.postDelayed({ (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(web, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }, 100)
            }
            "auth" -> {
                state = state.copy(loggedIn = event.optBoolean("loggedIn"), accountName = event.optString("displayName"))
                if (state.screen == AppScreen.LOGIN && state.loggedIn) {
                    CookieManager.getInstance().flush()
                    web.evaluateJavascript("window.EXSApp&&window.EXSApp.command('closeLogin',{});", null)
                    state = state.copy(screen = AppScreen.CATALOG, loading = true)
                    openSection(state.section)
                }
            }
            "error" -> state = state.copy(loading = false, loadingMore = false, error = event.optString("message", "Не удалось загрузить данные."))
        }
    }

    override fun onPause() { updateManager.pause(); if (::web.isInitialized) { if (state.screen == AppScreen.PLAYER && adapterReady) command("pausePlayer"); web.onPause(); CookieManager.getInstance().flush() }; super.onPause() }
    override fun onResume() { super.onResume(); updateManager.resume(); if (::web.isInitialized) web.onResume() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) applyImmersive() }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyImmersive()
        if (state.screen == AppScreen.PLAYER) {
            web.post { web.requestLayout(); command("resizePlayer") }
            addLog("Поворот плеера: ${newConfig.orientation}; ${newConfig.screenWidthDp}x${newConfig.screenHeightDp}dp")
        }
    }
    override fun onDestroy() { controls.close(); if (customView != null) hideCustomView(); updateManager.unregister(); web.stopLoading(); web.destroy(); super.onDestroy() }

    private fun toggleOrientation() {
        if (isTelevision) return
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }

    private fun hideCustomView() {
        val view = customView ?: return
        val container = customContainer
        if (container != null) (container.parent as? ViewGroup)?.removeView(container)
        else (view.parent as? ViewGroup)?.removeView(view)
        customContainer = null
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        addLog("Оригинальный плеер: нативный fullscreen закрыт")
        applyImmersive()
    }

    private fun applyImmersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
    private fun addLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val safe = message.replace(Regex("https?://[^\\s\\\"'<>]+")) { safeUrl(it.value) }.take(700)
        val now = System.currentTimeMillis()
        if (now - (recentLogs[safe] ?: 0L) < 2500L) return
        if (recentLogs.size >= 600) recentLogs.clear()
        recentLogs[safe] = now
        state = state.copy(logs = (state.logs + "[$time] $safe").takeLast(500))
    }
    private fun isProblemVideoPoster(request: WebResourceRequest): Boolean {
        val host = request.url.host.orEmpty().lowercase()
        val path = request.url.path.orEmpty().lowercase()
        return host.endsWith("uacdn.online") && (path.contains("@h") ||
            (path.contains("/videos/") && request.requestHeaders["Accept"]?.contains("image") == true))
    }
    private fun safeUrl(value: String?): String {
        if (value.isNullOrBlank()) return "—"
        return runCatching { Uri.parse(value).let { "${it.scheme}://${it.host}" } }.getOrDefault("неизвестный адрес")
    }
    private fun diagnosticReport() = buildString {
        appendLine("EX-S ${BuildConfig.VERSION_NAME}")
        appendLine("Android ${Build.VERSION.RELEASE}; SDK ${Build.VERSION.SDK_INT}; TV=$isTelevision")
        appendLine("Экран: ${state.screen}; раздел: ${state.section.label}")
        appendLine("--- ЖУРНАЛ ---")
        append(state.logs.joinToString("\n"))
    }
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun json(vararg fields: Pair<String, Any?>) = JSONObject().apply { fields.forEach { put(it.first, it.second) } }

    companion object {
        private const val SITE = "https://ex-fs.net/"
        private const val SITE_ORIGIN = "https://ex-fs.net"
        private const val SITE_HOST = "ex-fs.net"
        private val TRANSPARENT_GIF = android.util.Base64.decode("R0lGODlhAQABAAD/ACwAAAAAAQABAAACADs=", android.util.Base64.DEFAULT)
    }
}
