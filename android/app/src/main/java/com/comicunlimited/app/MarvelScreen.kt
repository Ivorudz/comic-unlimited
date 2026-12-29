package com.comicunlimited.app

import androidx.compose.ui.unit.sp
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.abs

/** Tocaste "Ya lo terminé" y los que siguen ya los leíste (`Nav.skipAsk`). */
data class SkipAsk(val entry: MarvelReading.Entry, val upcoming: MarvelNext.Upcoming)

/** Lo que hace falta para abrir la pantalla de Marvel Comics (`Nav.marvel`). */
data class MarvelOpen(val cvID: Int, val query: MarvelQuery, val context: ReadContext?)

// MARK: - Botón en la ficha

/** "Leer en Marvel Comics" (solo en cómics de Marvel, y solo si la función está prendida). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarvelReadButton(cvID: Int, volumeID: Int?, query: MarvelQuery) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isMarvel by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(Settings.marvelEnabled, volumeID) {
        if (Settings.marvelEnabled && volumeID != null) isMarvel = MarvelPublisher.isMarvel(volumeID)
    }
    if (!Settings.marvelEnabled || !isMarvel) return
    val saved = MarvelLinks.id(cvID)

    fun open() = scope.launch {
        // Desde qué arco, serie, lista o ruta llegaste a esta ficha (solo si el cómic es parte de eso).
        val ctx = BrowsingContext.current?.takeIf { MarvelReading.belongs(cvID, volumeID, query.arcIDs, it) }
        Nav.marvel = MarvelOpen(cvID, query, ctx)
    }

    Column(Modifier.padding(top = 10.dp)) {
        Box {
            Surface(
                color = AppColors.accent, contentColor = AppColors.onAccent, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp))
                    .combinedClickable(onClick = { open() }, onLongClick = { if (saved != null) menu = true }),
            ) {
                Row(Modifier.padding(13.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (saved == null) Icons.Filled.Search else Icons.AutoMirrored.Filled.MenuBook, contentDescription = null,
                         modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (saved == null) "Buscar en Marvel Comics" else "Leer en Marvel Comics", fontWeight = FontWeight.ExtraBold)
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Abrir en la app de Marvel Comics") },
                                 onClick = { menu = false; saved?.let { MarvelLinks.openInApp(context, it) } })
                DropdownMenuItem(text = { Text("Olvidar el link de este cómic", color = AppColors.danger) },
                                 onClick = { menu = false; MarvelLinks.set(null, cvID) })
            }
        }
        if (saved != null) {
            Text("Se lee acá, con tu cuenta de Marvel Comics. Mantené apretado para abrirlo en la app de Marvel.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// MARK: - Estado de la página

sealed interface AutoSearch {
    data object Off : AutoSearch
    data object Searching : AutoSearch
    data class Found(val title: String) : AutoSearch
    data object NotFound : AutoSearch
}

/** Estado de la página: si está cargando, si se puede volver y en qué cómic estás. */
class MarvelWebModel {
    var loading by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    /** Número de Marvel Comics del cómic abierto (null si no estás en un cómic). */
    var currentID by mutableStateOf<Int?>(null)
    /** Estás en el lector (…/viewer/N), no en la página del cómic. */
    var inViewer by mutableStateOf(false)
    /** En qué página vas (lo dice el lector de Marvel). */
    var page by mutableStateOf<MarvelPage?>(null)
    var pageURL by mutableStateOf("")
    var auto by mutableStateOf<AutoSearch>(AutoSearch.Off)
    var query: MarvelQuery? = null
    var foundID by mutableStateOf<Int?>(null)
    /** Los que dijiste "No es este" (no se vuelven a elegir solos). */
    val rejected = mutableSetOf<Int>()
    var loadError by mutableStateOf<String?>(null)
    var failedURL: String? = null
    /** Controles de nuestra app a la vista (al abrir el cómic se esconden solos una vez; después, tocando el medio). */
    var showChrome by mutableStateOf(true)
    var chromeTaps by mutableIntStateOf(0)
    var web: WebView? = null

    /** Los scripts se agregan una vez; el de la búsqueda se cambia al buscar otro cómic. */
    private var documentStart = false
    private var searchHandler: ScriptHandler? = null
    private var fallbackSearch: MarvelQuery? = null

    fun load(url: String) { web?.loadUrl(url) }
    fun reload() { web?.reload() }
    fun goBack() { web?.goBack() }

    fun retry() {
        loadError = null
        val url = failedURL
        if (url != null) load(url) else reload()
    }

    private fun js(script: String) { web?.evaluateJavascript(script, null) }
    fun nextPage() = js(MarvelScripts.key("ArrowRight", "ArrowRight", 39))
    fun previousPage() = js(MarvelScripts.key("ArrowLeft", "ArrowLeft", 37))
    fun toggleSmartPanel() = js(MarvelScripts.key("s", "KeyS", 83))
    fun toggleZoom() = js(MarvelScripts.key("z", "KeyZ", 90))
    fun applyTheirBars(show: Boolean) = js(MarvelScripts.setBars(show))

    /** Lo que se agrega a cada página: la computadora, el inicio de sesión, las barras y (si hace falta) la búsqueda. */
    fun installScripts(web: WebView, autoQuery: MarvelQuery?, showBars: Boolean) {
        documentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (documentStart) {
            WebViewCompat.addDocumentStartJavaScript(web, MarvelScripts.DESKTOP, setOf("*"))
            // Inicio de sesión: solo en las páginas de Marvel Comics, WEBTOON o Disney (también adentro de sus ventanitas).
            WebViewCompat.addDocumentStartJavaScript(web, MarvelScripts.login(), MarvelScripts.loginOrigins)
            WebViewCompat.addDocumentStartJavaScript(web, MarvelScripts.hideBars(showBars), MarvelScripts.marvelOrigins)
            // Zoom con los dedos sobre el dibujo (también viñeta por viñeta).
            WebViewCompat.addDocumentStartJavaScript(web, MarvelScripts.zoom, MarvelScripts.marvelOrigins)
            WebViewCompat.addDocumentStartJavaScript(web, MarvelScripts.pages, MarvelScripts.marvelOrigins)
        }
        setSearch(autoQuery)
    }

    private fun setSearch(query: MarvelQuery?) {
        searchHandler?.remove()
        searchHandler = null
        fallbackSearch = query
        val web = web ?: return
        if (documentStart && query != null) {
            searchHandler = WebViewCompat.addDocumentStartJavaScript(web, MarvelScripts.search(query), MarvelScripts.marvelOrigins)
        }
    }

    /** Si el teléfono no deja agregar scripts al empezar cada página, se corren al terminar de cargar. */
    fun pageStarted(view: WebView) {
        if (!documentStart) view.evaluateJavascript(MarvelScripts.DESKTOP, null)
    }

    fun pageFinished(view: WebView, url: String?, showBars: Boolean) {
        if (documentStart) return
        val host = url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
        view.evaluateJavascript(MarvelScripts.DESKTOP, null)
        if (MarvelScripts.isLoginHost(host)) view.evaluateJavascript(MarvelScripts.login(), null)
        if (host?.endsWith("marvelcomicsapp.com") == true) {
            view.evaluateJavascript(MarvelScripts.hideBars(showBars), null)
            view.evaluateJavascript(MarvelScripts.zoom, null)
            view.evaluateJavascript(MarvelScripts.pages, null)
            fallbackSearch?.let { view.evaluateJavascript(MarvelScripts.search(it), null) }
        }
    }

    /** Buscar otro cómic en esta misma página (por ejemplo, el siguiente de la ruta). */
    fun search(query: MarvelQuery) {
        setSearch(query)
        this.query = query
        foundID = null
        rejected.clear()
        auto = AutoSearch.Searching
        load(query.searchURL)
    }

    /** Lo que manda la página: "found" (con el número y el título), "notFound" o "page" (página y total). */
    fun received(message: String?) {
        val o = runCatching { JSONObject(message ?: return) }.getOrNull() ?: return
        when (o.optString("type")) {
            "found" -> {
                // También si ya había pasado a "buscalo a mano" (los resultados llegaron tarde).
                if (auto != AutoSearch.Searching && auto != AutoSearch.NotFound) return
                val id = o.optInt("id", -1)
                if (id < 0 || id in rejected) return
                auto = AutoSearch.Found(o.optString("title"))
                foundID = id
            }
            "page" -> {
                val (n, total) = o.optInt("page") to o.optInt("total")
                if (n > 0 && total > 0) page = MarvelPage(o.optInt("issue"), minOf(n, total), total, o.optBoolean("end"))
            }
            else -> if (auto == AutoSearch.Searching) auto = AutoSearch.NotFound
        }
    }

    fun urlChanged(view: WebView, url: String?) {
        pageURL = url.orEmpty()
        currentID = MarvelLinks.marvelID(url)
        inViewer = url?.let { runCatching { Uri.parse(it).pathSegments.contains("viewer") }.getOrNull() } == true
        canGoBack = view.canGoBack()
    }
}

/** Una página de inicio de sesión (de Marvel, WEBTOON, Google, Disney…). */
private fun isLoginPage(url: String): Boolean {
    val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull() ?: return false
    if (!host.endsWith("marvelcomicsapp.com")) return true
    return Regex("(?i)login|signin|sign-in|auth|oauth|account").containsMatchIn(url)
}

private fun isMarvelHost(url: String) = runCatching { Uri.parse(url).host?.lowercase()?.endsWith("marvelcomicsapp.com") }.getOrNull() == true

/** El navegador, presentado como una computadora para que la página deje leer. */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
private fun makeWebView(context: Context, model: MarvelWebModel, autoQuery: MarvelQuery?, showBars: () -> Boolean,
                        onTapMiddle: () -> Unit, onBrightness: (start: Boolean, moved: Float, end: Boolean) -> Unit): WebView {
    val web = WebView(context)
    model.web = web
    web.setBackgroundColor(android.graphics.Color.BLACK)
    web.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        mediaPlaybackRequiresUserGesture = false
        setSupportMultipleWindows(false)
        userAgentString = MarvelScripts.DESKTOP_AGENT
    }
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

    // La página avisa lo que encontró la búsqueda automática (solo las páginas de Marvel Comics).
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
        WebViewCompat.addWebMessageListener(web, "cuMarvel", MarvelScripts.marvelOrigins) { _, message, _, _, _ ->
            model.received(message.data)
        }
    } else {
        val main = Handler(Looper.getMainLooper())
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun postMessage(text: String) { main.post { model.received(text) } }
        }, "cuMarvel")
    }
    model.installScripts(web, autoQuery, showBars())

    web.webChromeClient = WebChromeClient()
    web.webViewClient = object : WebViewClient() {
        /** Lo que no es la página web ("Abrir en la app", la tienda de apps) se abre afuera. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            val external = scheme !in setOf("http", "https", "about", "blob", "data") ||
                host == "play.google.com" || host == "apps.apple.com" || host == "goto.marvelcomicsapp.com"
            if (!external) return false
            val intent = if (scheme == "intent") runCatching { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) }.getOrNull()
                         else Intent(Intent.ACTION_VIEW, uri)
            runCatching { context.startActivity(intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            model.loading = true
            model.loadError = null
            model.pageStarted(view)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            model.loading = false
            model.canGoBack = view.canGoBack()
            model.pageFinished(view, url, showBars())
            MarvelSession.keep()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            model.urlChanged(view, url)
        }

        /** Sin internet o la página no responde: se avisa con un botón para reintentar. */
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            if (error.errorCode == ERROR_UNSUPPORTED_SCHEME) return
            model.failedURL = request.url.toString()
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            model.loadError = when {
                connectivity?.activeNetwork == null -> "No hay conexión a internet. Revisá el Wi-Fi o los datos móviles."
                error.errorCode in setOf(ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_TIMEOUT) -> "Marvel Comics no responde. Probá de nuevo en un rato."
                else -> "No se pudo cargar la página (${error.description})."
            }
        }
    }

    // En el lector: tocar el medio = nuestros controles (deslizar arriba/abajo para pasar de página se sacó en la 0.12);
    // deslizar arriba o abajo en el rincón de abajo a la izquierda = brillo (como en nuestro lector).
    val density = context.resources.displayMetrics.density
    val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (!model.inViewer || web.width == 0) return false
            val x = e.x / web.width
            if (x > 0.3f && x < 0.7f) onTapMiddle()
            return false
        }
    })
    var cornerStart: Pair<Float, Float>? = null
    var adjusting = false
    web.setOnTouchListener { _, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                adjusting = false
                cornerStart = if (model.inViewer && event.x < 110 * density && event.y > web.height - 200 * density) event.x to event.y else null
            }
            // Dos dedos = zoom, no brillo.
            MotionEvent.ACTION_POINTER_DOWN -> if (!adjusting) cornerStart = null
            MotionEvent.ACTION_MOVE -> {
                val start = cornerStart
                if (start != null) {
                    val dx = event.x - start.first
                    val dy = event.y - start.second
                    if (!adjusting && abs(dy) > 12 * density && abs(dy) > abs(dx) * 1.5f) {
                        adjusting = true
                        onBrightness(true, 0f, false)
                    }
                    if (adjusting) { onBrightness(false, dy / density, false); return@setOnTouchListener true }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (adjusting) { adjusting = false; cornerStart = null; onBrightness(false, 0f, true); return@setOnTouchListener true }
                cornerStart = null
            }
        }
        detector.onTouchEvent(event)
        false
    }
    return web
}

// MARK: - Pantalla de Marvel Comics adentro de la app

private data class NextNotice(
    val title: String, val previousCV: Int, val previousQuery: MarvelQuery, val previousContext: ReadContext?,
    /** El número de Marvel que se adivinó (null = es el siguiente de la ruta, lista o arco: no hay "No es este"). */
    val marvelID: Int?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarvelWebScreen(open: MarvelOpen, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context.findActivity()
    val scope = rememberCoroutineScope()

    // El cómic que estás leyendo (cambia si en el lector de Marvel pasás al siguiente).
    var cvID by remember { mutableIntStateOf(open.cvID) }
    var query by remember { mutableStateOf(open.query) }
    var readContext by remember { mutableStateOf(open.context) }
    var lastReadID by remember { mutableStateOf<Int?>(null) }
    var resolvingNext by remember { mutableStateOf(false) }
    var strayID by remember { mutableStateOf<Int?>(null) }
    var nextNotice by remember { mutableStateOf<NextNotice?>(null) }
    var rateTarget by remember { mutableStateOf<RealEntry?>(null) }
    /** Los que siguen ya los leíste y todavía no elegiste qué hacer (al pasar al siguiente). */
    var skipAsk by remember { mutableStateOf<MarvelNext.Upcoming?>(null) }
    // Lo terminaste al llegar a la pantalla final y todavía no se avisó a Metron (se avisa al calificarlo o al cerrar).
    var endedCV by remember { mutableStateOf<Int?>(null) }
    // Cómics por los que ya se preguntó "¿Qué te pareció?" en esta pantalla.
    val askedRating = remember { mutableSetOf<Int>() }
    // Nuestra pantalla final (tapa la de Marvel, que en el último número de una serie no ofrece cómo seguir).
    var ending by remember { mutableStateOf<RealEntry?>(null) }
    var ahead by remember { mutableStateOf<MarvelAhead>(MarvelAhead.Loading) }
    var openFailed by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    var stayRevealed by remember { mutableStateOf(false) }
    var viewerReturns by remember { mutableIntStateOf(0) }
    var searchReturns by remember { mutableIntStateOf(0) }
    var copiedNotice by remember { mutableStateOf(false) }
    var foundDismissed by remember { mutableStateOf(false) }
    var showSignOut by remember { mutableStateOf(false) }
    // Página de Marvel que acabás de guardar con el marcador (para escribirle una nota) y la lista de guardadas.
    var markEditing by remember { mutableStateOf<Triple<Int, Int, RealEntry>?>(null) }
    var showMarks by remember { mutableStateOf(false) }
    var rotationLocked by remember { mutableStateOf(false) }
    var adjustingBrightness by remember { mutableStateOf(false) }
    var brightnessStart by remember { mutableStateOf(0.5f) }
    var showTheirBars by remember { mutableStateOf(Settings.prefs.getBoolean("marvel.showTheirBars", false)) }

    val model = remember { MarvelWebModel() }
    val reading = model.inViewer
    val searchText = query.text
    val onLoginPage = isLoginPage(model.pageURL)

    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Marvel Comics", text))
    }

    val web = remember {
        val autoQuery = if (MarvelLinks.id(open.cvID) == null) open.query else null
        makeWebView(context, model, autoQuery, showBars = { showTheirBars },
            onTapMiddle = { model.chromeTaps += 1; model.showChrome = !model.showChrome },
            onBrightness = { start, moved, end ->
                when {
                    start -> { brightnessStart = if (ReaderPrefs.brightnessOn) ReaderPrefs.brightness else 0.5f; adjustingBrightness = true }
                    end -> scope.launch { delay(900); adjustingBrightness = false }
                    else -> ReaderPrefs.setBrightness(true, brightnessStart - moved / 260f)
                }
            })
    }

    fun reveal() {
        if (revealed) return
        revealed = true
        if (model.inViewer) {
            model.showChrome = true
            val token = model.chromeTaps
            scope.launch { delay(2500); if (model.chromeTaps == token) model.showChrome = false }
        }
    }

    fun scheduleHideChrome() {
        val token = model.chromeTaps
        scope.launch { delay(2500); if (model.chromeTaps == token) model.showChrome = false }
    }

    // Pantalla completa, pantalla encendida, giro y brillo; todo vuelve como estaba al cerrar.
    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        // Primero se devuelve la sesión guardada (si falta) y después se abre la página.
        MarvelSession.restore()
        if (MarvelLinks.id(open.cvID) == null) {
            // Todavía no sabemos su número: la app lo busca sola en Marvel Comics (y copia el nombre, por si hay que buscarlo a mano).
            copy(open.query.text)
            model.query = open.query
            model.auto = AutoSearch.Searching
        }
        web.loadUrl(MarvelLinks.id(open.cvID)?.let { MarvelLinks.viewerURL(it) } ?: open.query.searchURL)
        onDispose {
            MarvelSession.keep()
            MarvelSessionLog.close()
            // Lo terminaste y cerraste sin pasar al siguiente: también queda leído en tu colección de Metron.
            endedCV?.let { AppFiles.scope.launch { MetronSync.markRead(it) } }
            window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            web.stopLoading()
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.destroy()
            model.web = null
        }
    }
    LaunchedEffect(ReaderPrefs.brightnessOn, ReaderPrefs.brightness, reading) {
        val window = activity?.window ?: return@LaunchedEffect
        window.attributes = window.attributes.apply {
            screenBrightness = if (reading && ReaderPrefs.brightnessOn) ReaderPrefs.brightness else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
    LaunchedEffect(rotationLocked) {
        activity?.requestedOrientation = if (rotationLocked) ActivityInfo.SCREEN_ORIENTATION_LOCKED else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }
    val hideBars = revealed && reading && !model.showChrome
    LaunchedEffect(hideBars) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideBars) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
    }
    LaunchedEffect(showTheirBars) { model.applyTheirBars(showTheirBars) }

    BackHandler {
        if (!reading && model.canGoBack && revealed) model.goBack() else onClose()
    }

    // MARK: Siguiente número

    /** "¿Qué te pareció?", una sola vez por cómic: si ya apareció en la pantalla final, no vuelve a salir al pasar al siguiente. */
    fun showRating(cv: Int, q: MarvelQuery) {
        if (!askedRating.add(cv)) {
            // Ya lo puntuaste (o no) en la pantalla final: ahora se avisa a Metron.
            if (endedCV == cv) { endedCV = null; AppFiles.scope.launch { MetronSync.markRead(cv) } }
            return
        }
        endedCV = null // a Metron se le avisa al cerrar la hoja
        rateTarget = MarvelReading.template(cv, q)
    }

    fun finishPrevious(previousCV: Int, previousQuery: MarvelQuery) {
        MarvelReading.finished(previousCV, previousQuery)
        showRating(previousCV, previousQuery)
    }

    /** Pasaste a otro número en el lector de Marvel: si es el siguiente, el que terminaste pasa a "Leído". */
    suspend fun followNext(marvelID: Int) {
        val previousCV = cvID
        val previousQuery = query
        val previousContext = readContext
        resolvingNext = true
        val next = MarvelNext.identify(marvelID, previousCV, previousQuery)
        // El siguiente sigue en la misma ruta, arco, serie o lista si también es parte.
        val nextContext = if (next != null && previousContext != null &&
            MarvelReading.belongs(next.cvID, next.query.volumeID, null, previousContext)) previousContext else null
        resolvingNext = false
        // Si mientras tanto pasaste a otro, no se hace nada.
        if (model.currentID != marvelID || cvID != previousCV) return
        if (next == null) { strayID = marvelID; return }
        MarvelLinks.set(marvelID, next.cvID)
        finishPrevious(previousCV, previousQuery)
        MarvelReading.moved(previousCV, next.cvID)
        ending = null
        cvID = next.cvID
        query = next.query
        readContext = nextContext
        lastReadID = marvelID
        strayID = null
        foundDismissed = true
        MarvelReading.opened(next.cvID, next.query, nextContext)
        nextNotice = NextNotice(next.query.title, previousCV, previousQuery, previousContext, marvelID)
    }

    /** Abre otro cómic en esta misma pantalla (el siguiente de la ruta, lista, arco o serie). */
    suspend fun open(step: MarvelNext.Step, ctx: ReadContext?): Boolean {
        val previousCV = cvID
        val previousQuery = query
        resolvingNext = true
        val target = MarvelNext.exact(step.cvID, step.query)
        resolvingNext = false
        if (target == null || cvID != previousCV) return false
        // Se tapa la página mientras se abre (o se busca) el siguiente.
        stayRevealed = false
        revealed = false
        ending = null
        finishPrevious(previousCV, previousQuery)
        MarvelReading.moved(previousCV, target.cvID)
        cvID = target.cvID
        query = target.query
        readContext = ctx
        strayID = null
        foundDismissed = true
        viewerReturns = 0
        MarvelReading.opened(target.cvID, target.query, ctx)
        nextNotice = NextNotice(target.query.title, previousCV, previousQuery, ctx, null)
        val saved = MarvelLinks.id(target.cvID)
        if (saved != null) {
            model.load(MarvelLinks.viewerURL(saved))
        } else {
            copy(target.query.text)
            copiedNotice = false
            searchReturns = 0
            model.search(target.query)
        }
        return true
    }

    /** El siguiente de la ruta, lista o arco desde donde abriste el cómic. Devuelve false si no hay orden que seguir. */
    suspend fun goToNextInContext(): Boolean {
        val ctx = readContext ?: return false
        if (ctx.kind == ReadContext.Kind.SERIES) return false
        val previousCV = cvID
        resolvingNext = true
        val upcoming = MarvelNext.upcoming(previousCV, query, ctx)
        resolvingNext = false
        // Un arco sin orden de lectura: manda el siguiente de Marvel.
        if (upcoming == null || upcoming.context != ctx || cvID != previousCV) return false
        // Los que siguen ya los leíste: se pregunta si saltearlos o volver a leerlos.
        if (upcoming.skipped.isNotEmpty()) { skipAsk = upcoming; return true }
        return upcoming.next?.let { open(it, ctx) } ?: false
    }

    /** "Volver a leerlos": no se saltean más hasta que los termines, y se abre el primero. */
    suspend fun rereadFrom(upcoming: MarvelNext.Upcoming) {
        RereadPlan.add(upcoming.skipped)
        upcoming.first?.let { open(it, upcoming.context) }
    }

    /** El que sigue, para la pantalla final. Si cerrás ahí, te espera en "Seguir leyendo". */
    fun loadAhead() {
        ahead = MarvelAhead.Loading
        val (done, doneQuery, doneContext) = Triple(cvID, query, readContext)
        // Aparte, para que no se corte al cerrar.
        AppFiles.scope.launch {
            val upcoming = MarvelNext.upcoming(done, doneQuery, doneContext)
            // La tapa exacta (en las listas solo está el nombre).
            val cover = upcoming?.next?.let { it.query.cover ?: MarvelNext.exact(it.cvID, it.query)?.query?.cover }
            if (cvID == done) ahead = if (upcoming == null) MarvelAhead.Nothing else MarvelAhead.Found(upcoming, cover)
            MarvelReading.queueNext(done, doneQuery, doneContext)
        }
    }

    /** Terminaste: queda en Leído, se averigua el que sigue y aparece nuestra pantalla final. */
    fun finish() {
        MarvelReading.finished(cvID, query)
        endedCV = cvID
        askedRating.add(cvID) // "¿Qué te pareció?" ya está en la pantalla final
        openFailed = false
        ending = MarvelReading.template(cvID, query)
        loadAhead()
    }

    /** Desde la pantalla final: abrir otro cómic (si no se puede, se avisa ahí mismo). */
    fun openFromEnd(step: MarvelNext.Step?, ctx: ReadContext?) {
        if (step == null || resolvingNext) return
        openFailed = false
        scope.launch { if (!open(step, ctx)) openFailed = true }
    }

    /** "Volver al cómic": se saca nuestra pantalla y se vuelve a la última página. */
    fun backToComic() {
        ending = null
        if (model.page?.let { it.ended && it.issue == model.currentID } == true) model.previousPage()
    }

    /** "No es este" en el aviso del siguiente: se olvida esa unión y vuelve el anterior a "Seguir leyendo". */
    fun undoNext(notice: NextNotice) {
        MarvelLinks.set(null, cvID)
        MarvelReading.remove(cvID)
        cvID = notice.previousCV
        query = notice.previousQuery
        readContext = notice.previousContext
        MarvelReading.opened(cvID, query, readContext)
        strayID = notice.marvelID
        nextNotice = null
    }

    /** "No es este": se olvida el número y se pasa a buscarlo a mano. */
    fun notThisOne() {
        MarvelLinks.set(null, cvID)
        (model.foundID ?: model.currentID)?.let { model.rejected.add(it) }
        model.foundID = null
        model.auto = AutoSearch.NotFound
        model.load(query.searchURL)
    }

    // MARK: Cuándo se saca (o se vuelve a poner) la pantalla de espera

    LaunchedEffect(model.currentID) {
        val current = model.currentID ?: return@LaunchedEffect
        if (!model.inViewer) return@LaunchedEffect
        val saved = MarvelLinks.id(cvID)
        if (current == saved) {
            // Abriste este cómic en el lector de Marvel: queda en "Seguir leyendo" de Inicio.
            MarvelReading.opened(cvID, query, readContext)
            lastReadID = current
        } else if (lastReadID != null && lastReadID != current && lastReadID == saved) {
            // Pasaste a otro número desde el lector de Marvel. Si venías de una ruta, lista o arco, manda ese orden.
            lastReadID = null
            // Aparte, para que no se corte si la página cambia de dirección mientras se averigua.
            scope.launch { if (!goToNextInContext()) followNext(current) }
        }
    }
    // "Seguir leyendo" muestra cuánto te falta también en los de Marvel.
    LaunchedEffect(model.page, cvID) {
        val page = model.page ?: return@LaunchedEffect
        if (page.issue != MarvelLinks.id(cvID)) return@LaunchedEffect
        if (page.ended) {
            // Llegaste al final: queda en Leído y nuestra pantalla tapa la de Marvel.
            if (ending?.id != cvID) {
                MarvelSessionLog.page(page.page, cvID, query)
                finish()
            }
        } else {
            MarvelSessionLog.page(page.page, cvID, query)
            MarvelReading.setPage(cvID, page.page, page.total)
        }
    }
    // El historial no cuenta el rato que la app está cerrada.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { MarvelSessionLog.close() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        model.page?.takeIf { !it.ended && ending == null && it.issue == MarvelLinks.id(cvID) }?.let { MarvelSessionLog.page(it.page, cvID, query) }
    }
    LaunchedEffect(reading) {
        val current = model.currentID
        if (reading && current != null && current == MarvelLinks.id(cvID)) {
            MarvelReading.opened(cvID, query, readContext)
            lastReadID = current
        }
        // Al entrar al lector se ven los controles un momento y después se esconden.
        model.showChrome = true
        if (reading && revealed) scheduleHideChrome()
    }
    LaunchedEffect(reading, model.loading) {
        // Llegó al lector y terminó de cargar: se saca la pantalla de espera.
        if (revealed || !reading || model.loading) return@LaunchedEffect
        delay(1200)
        if (model.inViewer) reveal()
    }
    LaunchedEffect(onLoginPage) {
        // El lector pidió iniciar sesión: se vuelve a tapar mientras la app lo hace sola.
        if (onLoginPage && revealed && !stayRevealed) revealed = false
        // Trabado en una página de inicio de sesión (por ejemplo, Google pide algo): se muestra para que termines vos.
        if (!onLoginPage || revealed) return@LaunchedEffect
        delay(20_000)
        if (!revealed) { stayRevealed = true; reveal() }
    }
    LaunchedEffect(model.pageURL) {
        val url = model.pageURL
        // Mientras se busca, si la página se fue a otro lado (por ejemplo, al terminar de iniciar sesión), se vuelve a los resultados.
        if (model.auto == AutoSearch.Searching && searchReturns < 3 && isMarvelHost(url)) {
            val onSearch = url.contains("explore") && url.contains("q=")
            if (!onSearch && !isLoginPage(url)) {
                searchReturns += 1
                delay(1500)
                if (model.auto == AutoSearch.Searching && isMarvelHost(model.pageURL) && !model.pageURL.contains("explore")) {
                    model.load(query.searchURL)
                }
                return@LaunchedEffect
            }
        }
        // Después de iniciar sesión la página puede quedar en el inicio de Marvel: se vuelve al cómic.
        val id = MarvelLinks.id(cvID)
        if (revealed || model.auto == AutoSearch.Searching || reading || isLoginPage(url) || viewerReturns >= 3 ||
            id == null || !url.contains("marvelcomicsapp.com") || url.contains("/explore")) return@LaunchedEffect
        delay(1500)
        if (revealed || model.inViewer || isLoginPage(model.pageURL)) return@LaunchedEffect
        viewerReturns += 1
        model.load(MarvelLinks.viewerURL(id))
    }
    LaunchedEffect(Unit) {
        // Por las dudas: si en un minuto no llegó a ningún lado, se muestra la página.
        delay(60_000)
        if (!revealed) { stayRevealed = true; reveal() }
    }
    LaunchedEffect(model.foundID) {
        // Lo encontró: se guarda y se abre el lector.
        val found = model.foundID ?: return@LaunchedEffect
        MarvelLinks.set(found, cvID)
        foundDismissed = false
        // Si ya se había rendido ("No lo encontré solo") y el resultado llegó tarde, ese aviso no va más.
        copiedNotice = false
        model.load(MarvelLinks.viewerURL(found))
    }
    LaunchedEffect(model.auto) {
        if (model.auto == AutoSearch.NotFound) { copiedNotice = true; stayRevealed = true; reveal() }
        // "Encontré y guardé" se va solo a los 6 segundos ("No es este" sigue en el menú ⋮).
        if (model.auto is AutoSearch.Found) { delay(6000); foundDismissed = true }
    }
    LaunchedEffect(model.auto == AutoSearch.Searching, model.pageURL) {
        // Si en la página de resultados no aparece en 40 segundos, se pasa a buscar a mano.
        if (model.auto != AutoSearch.Searching || !model.pageURL.contains("/explore")) return@LaunchedEffect
        delay(40_000)
        if (model.auto == AutoSearch.Searching && model.pageURL.contains("/explore")) model.auto = AutoSearch.NotFound
    }
    LaunchedEffect(nextNotice) {
        if (nextNotice == null) return@LaunchedEffect
        delay(6000)
        nextNotice = null
    }

    // MARK: La pantalla

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { web }, modifier = Modifier.fillMaxSize()
            .padding(top = if (reading || !revealed) 0.dp else topInset + 52.dp)
            .then(if (reading) Modifier else Modifier.navigationBarsPadding()))

        if (reading) {
            // Modo nocturno: una capa cálida y una oscura (no tapan los toques).
            if (ReaderPrefs.night) {
                Box(Modifier.fillMaxSize().background(Color(0xFFFF8A1E).copy(alpha = ReaderPrefs.warmth * 0.32f)))
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = ReaderPrefs.darkness * 0.65f)))
            }
            Row(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                // Con los controles a la vista, la página del número abierto (no la del anterior, mientras cambia);
                // en pantalla completa, la hora y la batería.
                model.page?.takeIf { ReaderPrefs.marvelPages && revealed && model.showChrome && it.issue == model.currentID }?.let {
                    Text(it.text, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1,
                         modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp))
                }
                if (ReaderPrefs.clock && !model.showChrome) ReaderClock(Modifier)
            }
            if (adjustingBrightness) {
                BrightnessIndicator(ReaderPrefs.brightness, Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 40.dp))
            }
        }

        AnimatedVisibility(revealed && (!reading || model.showChrome), enter = fadeIn(), exit = fadeOut()) {
            MarvelTopBar(
                model = model, reading = reading, rotationLocked = rotationLocked, showTheirBars = showTheirBars,
                readContext = readContext, saved = MarvelLinks.id(cvID) != null,
                onClose = onClose,
                onRotation = { rotationLocked = !rotationLocked },
                onTheirBars = { showTheirBars = it; Settings.prefs.edit().putBoolean("marvel.showTheirBars", it).apply() },
                onNextInContext = { lastReadID = null; scope.launch { goToNextInContext() } },
                onFinish = { finish() },
                onNotThisOne = { notThisOne() },
                onForget = { MarvelLinks.set(null, cvID) },
                onDiagnostics = {
                    // Lo que ve la app en esta página, para pegarlo en el chat si algo se traba (nunca el contenido de las cookies).
                    model.web?.evaluateJavascript(MarvelScripts.diagnostics) { result ->
                        val page = runCatching { JSONTokener(result).nextValue() as? String }.getOrNull() ?: "Sin datos de la página"
                        copy(page + "\n\nSesión guardada:\n" + MarvelSession.describe().joinToString("\n"))
                        Toast.makeText(context, "Diagnóstico copiado: pegalo en el chat para revisar qué ve la app en esta página.", Toast.LENGTH_LONG).show()
                    }
                },
                onSignOut = { showSignOut = true },
                marksCount = MarvelBookmarks.list(cvID).size, title = query.title,
                onBookmark = {
                    // Marcador: una foto de esta página para sumarla a tu comentario (MarvelBookmarks.kt).
                    val current = cvID
                    val template = MarvelReading.template(current, query)
                    val shot = model.web?.let { MarvelBookmarks.capture(it) }
                    if (shot == null) {
                        Toast.makeText(context, "No se pudo guardar la página.", Toast.LENGTH_SHORT).show()
                    } else scope.launch {
                        MarvelBookmarks.add(shot, current)?.let { markEditing = Triple(current, it.n, template) }
                    }
                },
                onMarks = { showMarks = true },
            )
        }

        AnimatedVisibility(revealed && ending != null, enter = fadeIn(), exit = fadeOut()) {
            // Mientras se va, sigue mostrando el mismo.
            val shown = remember { ending } ?: return@AnimatedVisibility
            // Siempre oscura, como el lector.
            AppTheme(forceDark = true) {
                MarvelEndPage(shown, ahead, readContext, busy = resolvingNext, failed = openFailed,
                              onOpen = { step, ctx -> openFromEnd(step, ctx) }, onRetry = { loadAhead() },
                              onBack = { backToComic() }, onClose = onClose)
            }
        }

        model.loadError?.let { message ->
            MarvelErrorView(message, onRetry = { model.retry() }, onClose = onClose)
        }

        if (!revealed) {
            MarvelLoadingCover(query, status = when {
                onLoginPage -> "Iniciando sesión…"
                model.auto == AutoSearch.Searching -> "Buscando en Marvel Comics…"
                else -> "Abriendo el cómic…"
            }, onClose = onClose, onShowPage = { stayRevealed = true; reveal() })
        }

        if (revealed && ending == null) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(14.dp)) {
                MarvelBanner(
                    nextNotice = nextNotice, auto = model.auto, foundDismissed = foundDismissed, searchText = searchText,
                    current = model.currentID.takeIf { c ->
                        !resolvingNext && c != strayID && !(model.inViewer && c == MarvelLinks.id(cvID))
                    },
                    isSaved = model.currentID != null && model.currentID == MarvelLinks.id(cvID),
                    copiedNotice = copiedNotice,
                    onUndo = { undoNext(it) }, onCloseNotice = { nextNotice = null },
                    onManual = { model.auto = AutoSearch.NotFound },
                    onNotThisOne = { notThisOne() }, onDismissFound = { foundDismissed = true },
                    onSave = { id -> MarvelLinks.set(id, cvID); copiedNotice = false },
                    onOpenApp = { id -> MarvelLinks.openInApp(context, id) },
                    onDismissCopied = { copiedNotice = false },
                )
            }
        }
    }

    if (showSignOut) {
        AlertDialog(
            onDismissRequest = { showSignOut = false },
            title = { Text("¿Cerrar la sesión de Marvel Comics en esta app?") },
            confirmButton = {
                TextButton(onClick = { showSignOut = false; MarvelSession.signOut(); model.reload() }) {
                    Text("Cerrar sesión", color = AppColors.danger)
                }
            },
            dismissButton = { TextButton(onClick = { showSignOut = false }) { Text("Cancelar") } },
        )
    }

    markEditing?.let { (markCV, n, template) -> MarvelMarkSheet(markCV, n, template) { markEditing = null } }
    if (showMarks) MarvelMarksListSheet(cvID, MarvelReading.template(cvID, query)) { showMarks = false }

    skipAsk?.let { ask ->
        SkipDialog(ask.skipped, ask.next?.query?.title,
                   onSkip = {
                       skipAsk = null
                       scope.launch {
                           val next = ask.next
                           if (next != null) open(next, ask.context)
                           // No queda ninguno sin leer: se sigue con el que abrió Marvel.
                           else model.currentID?.let { if (it != MarvelLinks.id(cvID)) followNext(it) }
                       }
                   },
                   onAgain = { skipAsk = null; scope.launch { rereadFrom(ask) } })
    }

    rateTarget?.let { template ->
        val sheet = rememberModalBottomSheetState()
        ModalBottomSheet(onDismissRequest = {
            rateTarget = null
            // Como con tus archivos: se marca como leído en tu colección de Metron, con tus estrellas.
            AppFiles.scope.launch { MetronSync.markRead(template.id) }
        }, sheetState = sheet, containerColor = AppColors.paper) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp),
                   verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RemoteCover(template.coverURL, Modifier.width(64.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Terminaste", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                        Text(template.title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    }
                }
                RateCard(template)
                PrimaryButton("Listo") {
                    scope.launch { sheet.hide() }.invokeOnCompletion {
                        rateTarget = null
                        AppFiles.scope.launch { MetronSync.markRead(template.id) }
                    }
                }
            }
        }
    }
}

/** Lo que sigue, para la pantalla final. */
internal sealed interface MarvelAhead {
    data object Loading : MarvelAhead
    data class Found(val upcoming: MarvelNext.Upcoming, val cover: String?) : MarvelAhead
    data object Nothing : MarvelAhead
}

/**
 * Nuestra pantalla final para los cómics de Marvel: tapa la de Marvel, que solo mira la serie (en el último número
 * dice "You're all caught up!" y no deja seguir). Acá sigue la ruta, la lista, el arco o la serie de donde venías.
 */
@Composable
internal fun MarvelEndPage(
    template: RealEntry, ahead: MarvelAhead, context: ReadContext?, busy: Boolean, failed: Boolean,
    onOpen: (MarvelNext.Step?, ReadContext?) -> Unit, onRetry: () -> Unit, onBack: () -> Unit, onClose: () -> Unit,
) {
    val reward = remember(template.id) { if (RouteTrip.hadRead(listOf(template.id))) null else GuideProgress.reward(template.id) }
    // Venías tocando para pasar de página: el primer instante no se puede tocar nada (para no abrir el siguiente sin querer).
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(600); ready = true }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures {} }, contentAlignment = Alignment.TopCenter) {
        if (Appearance.modern) {
            // De fondo, la tapa del que terminaste, difuminada.
            Box(Modifier.fillMaxSize().clipToBounds()) {
                RemoteCover(template.coverURL, Modifier.align(Alignment.Center).requiredWidth(520.dp).blur(50.dp).alpha(0.4f))
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()
                   .padding(horizontal = 20.dp, vertical = 24.dp),
               verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                RemoteCover(template.coverURL, Modifier.width(92.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Terminaste", color = AppColors.accent, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
                    Text(template.title, color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                    Text("Quedó guardado como leído.", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                }
            }
            // Lo que sumaste en tus rutas (releer no suma).
            reward?.let { (points, routes) ->
                Text("+$points puntos · Ruta ${routes.joinToString(" y ")}", color = Color(0xFF121419), fontWeight = FontWeight.ExtraBold,
                     style = MaterialTheme.typography.bodyMedium,
                     modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFD400)).padding(horizontal = 14.dp, vertical = 8.dp))
            }
            // Primero, cómo seguir (se ve sin deslizar); después, "¿Qué te pareció?".
            when (ahead) {
                is MarvelAhead.Loading -> Row(Modifier.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically,
                                              horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Text("Buscando el que sigue…", color = Color.White)
                }
                is MarvelAhead.Nothing -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No encontré otro cómic para seguir${context?.let { " en ${it.name}" } ?: ""}.", color = Color.White.copy(alpha = 0.8f),
                         textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onRetry) { Text("Buscar de nuevo", color = AppColors.accent, fontWeight = FontWeight.Bold) }
                }
                is MarvelAhead.Found -> {
                    val up = ahead.upcoming
                    val next = up.next
                    if (up.skipped.isNotEmpty()) {
                        // Los que siguen ya los leíste: se saltean o se vuelven a leer.
                        SkipCard(up.skipped, next?.query?.title, Modifier.widthIn(max = 420.dp),
                                 onSkip = { onOpen(next, up.context) },
                                 onAgain = { if (!busy) { RereadPlan.add(up.skipped); onOpen(up.first, up.context) } })
                        if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    } else if (next != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(AppColors.accent)
                                .clickable(enabled = !busy) { onOpen(next, up.context) }.padding(12.dp)) {
                            RemoteCover(ahead.cover, Modifier.width(60.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Leer el siguiente", color = AppColors.onAccent, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
                                Text(next.query.title, color = AppColors.onAccent, fontWeight = FontWeight.SemiBold, maxLines = 4,
                                     overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                up.context?.let {
                                    Text(it.label, color = AppColors.onAccent.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                         style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (busy) CircularProgressIndicator(color = AppColors.onAccent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                            else Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = AppColors.onAccent)
                        }
                        if (next.cvID in RereadPlan.issues) RereadingNote(Color.White.copy(alpha = 0.8f))
                    }
                }
            }
            if (failed) {
                Text("No se pudo abrir el siguiente. Fijate si hay internet y probá de nuevo.", color = Color.White.copy(alpha = 0.8f),
                     textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            }
            RateCard(template, Modifier.widthIn(max = 420.dp))
            SecondaryButton("Volver al cómic", modifier = Modifier.widthIn(max = 420.dp), onClick = onBack)
            TextButton(onClick = onClose) { Text("Cerrar", color = Color.White, fontWeight = FontWeight.Bold) }
        }
        if (!ready) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures {} })
    }
}

@Composable
private fun MarvelTopBar(
    model: MarvelWebModel, reading: Boolean, rotationLocked: Boolean, showTheirBars: Boolean, readContext: ReadContext?, saved: Boolean,
    onClose: () -> Unit, onRotation: () -> Unit, onTheirBars: (Boolean) -> Unit, onNextInContext: () -> Unit, onFinish: () -> Unit,
    onNotThisOne: () -> Unit, onForget: () -> Unit, onDiagnostics: () -> Unit, onSignOut: () -> Unit,
    marksCount: Int, onBookmark: () -> Unit, onMarks: () -> Unit, title: String,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    // En el lector: casi igual a la barra de nuestro lector (Reader.kt): ✕, título, marcador, candado de giro y ⚙︎.
    val barModifier = if (reading) Modifier.fillMaxWidth()
        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
        .statusBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp)
    else Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding().heightIn(min = 52.dp).padding(horizontal = 4.dp)
    Row(barModifier, verticalAlignment = Alignment.CenterVertically) {
        if (reading) {
            ReaderRoundButton(Icons.Filled.Close, "Cerrar", onClose)
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                 modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            if (model.loading) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp).padding(end = 6.dp))
            // Marcador: guarda una captura de esta página para sumarla a tu comentario (MarvelBookmarks.kt).
            ReaderRoundButton(Icons.Filled.BookmarkBorder, "Guardar esta página", onBookmark)
            Spacer(Modifier.width(6.dp))
            // Smart Panel de Marvel: leer viñeta por viñeta.
            ReaderRoundButton(Icons.Filled.GridView, "Viñeta por viñeta (Smart Panel)") { model.toggleSmartPanel() }
            Spacer(Modifier.width(6.dp))
            ReaderRoundButton(if (rotationLocked) Icons.Filled.ScreenLockRotation else Icons.Filled.ScreenRotation,
                              if (rotationLocked) "Destrabar el giro" else "Trabar el giro", onRotation)
            Spacer(Modifier.width(6.dp))
        } else {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Cerrar", tint = Color.White) }
            IconButton(onClick = { model.goBack() }, enabled = model.canGoBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = if (model.canGoBack) Color.White else Color.White.copy(alpha = 0.35f))
            }
            Spacer(Modifier.weight(1f))
            if (model.loading) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        }
        Box {
            if (reading) ReaderRoundButton(Icons.Filled.Settings, "Opciones de lectura") { menu = true }
            else IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más opciones", tint = Color.White) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                @Composable
                fun item(text: String, checked: Boolean? = null, danger: Boolean = false, action: () -> Unit) =
                    DropdownMenuItem(
                        text = { Text(text, color = if (danger) AppColors.danger else Color.Unspecified) },
                        leadingIcon = if (checked == null) null else ({
                            Icon(Icons.Filled.Check, null, modifier = Modifier.alpha(if (checked) 1f else 0f))
                        }),
                        onClick = { menu = false; action() },
                    )
                if (reading) {
                    item("Páginas guardadas ($marksCount)", action = onMarks)
                    item("Zoom") { model.toggleZoom() }
                    item("Modo nocturno", ReaderPrefs.night) { ReaderPrefs.changeNight(!ReaderPrefs.night) }
                    item("Número de página", ReaderPrefs.marvelPages) { ReaderPrefs.changeMarvelPages(!ReaderPrefs.marvelPages) }
                    item("Hora y batería", ReaderPrefs.clock) { ReaderPrefs.changeClock(!ReaderPrefs.clock) }
                    if (ReaderPrefs.brightnessOn) item("Volver al brillo del teléfono") { ReaderPrefs.setBrightness(false) }
                    item("Barras de Marvel", showTheirBars) { onTheirBars(!showTheirBars) }
                    // Por si la app no se da cuenta sola de que llegaste al final.
                    item("Ya lo terminé", action = onFinish)
                    if (readContext != null && readContext.kind != ReadContext.Kind.SERIES) {
                        // Terminar este y pasar al siguiente de la ruta, lista o arco (sin esperar el final de Marvel).
                        item("Siguiente en ${readContext.name}", action = onNextInContext)
                    }
                }
                item("Recargar") { model.reload() }
                model.currentID?.let { id ->
                    item("Abrir en la app de Marvel") { MarvelLinks.openInApp(context, id) }
                    item("Abrir en el navegador") { MarvelLinks.openOutside(context, MarvelLinks.issueURL(id)) }
                }
                if (saved) {
                    item("No es este cómic: buscar a mano", action = onNotThisOne)
                    item("Olvidar el link de este cómic", danger = true, action = onForget)
                }
                item("Copiar diagnóstico", action = onDiagnostics)
                item("Cerrar sesión de Marvel", danger = true, action = onSignOut)
            }
        }
    }
}

/** Avisos de abajo: siguiente, buscando, encontrado, "¿Es …?" y "No lo encontré solo". */
@Composable
private fun MarvelBanner(
    nextNotice: NextNotice?, auto: AutoSearch, foundDismissed: Boolean, searchText: String, current: Int?, isSaved: Boolean,
    copiedNotice: Boolean, onUndo: (NextNotice) -> Unit, onCloseNotice: () -> Unit, onManual: () -> Unit, onNotThisOne: () -> Unit,
    onDismissFound: () -> Unit, onSave: (Int) -> Unit, onOpenApp: (Int) -> Unit, onDismissCopied: () -> Unit,
) {
    @Composable
    fun bubble(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
        Surface(color = Color(0xE6202228), contentColor = Color.White, shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(max = 560.dp)) {
            Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { content() }
        }
    }
    @Composable
    fun action(text: String, filled: Boolean = false, onClick: () -> Unit) {
        if (filled) {
            Surface(onClick = onClick, color = AppColors.accent, contentColor = AppColors.onAccent, shape = RoundedCornerShape(50)) {
                Text(text, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        } else {
            TextButton(onClick = onClick) { Text(text, color = Color.White, fontWeight = FontWeight.Bold) }
        }
    }
    @Composable
    fun closeButton(onClick: () -> Unit) = IconButton(onClick = onClick) { Icon(Icons.Filled.Close, "Cerrar aviso", tint = Color.White) }

    val found = auto as? AutoSearch.Found
    when {
        nextNotice != null -> bubble {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = AppColors.accent)
            Text(if (nextNotice.marvelID == null) "Siguiente en ${nextNotice.previousContext?.name ?: "tu orden"}: ${nextNotice.title}"
                 else "Seguís con ${nextNotice.title}",
                 style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 2,
                 overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (nextNotice.marvelID != null) action("No es este") { onUndo(nextNotice) }
            closeButton(onCloseNotice)
        }
        auto == AutoSearch.Searching -> bubble {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Text("Buscando \"$searchText\" en Marvel Comics…", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                 modifier = Modifier.weight(1f, fill = false))
            action("A mano", onClick = onManual)
        }
        found != null && !foundDismissed -> bubble {
            Icon(Icons.Filled.CheckCircle, null, tint = AppColors.accent)
            Text("Encontré y guardé: ${found.title}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                 maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            action("No es este", onClick = onNotThisOne)
            closeButton(onDismissFound)
        }
        current != null -> bubble {
            // Abriste un cómic en Marvel Comics: ¿es este? Al guardarlo, el botón de la ficha lo abre directo.
            Text(if (isSaved) "Guardado ✓ $searchText" else "¿Es $searchText?", fontWeight = FontWeight.SemiBold, maxLines = 2,
                 overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (isSaved) action("Leer en la app", filled = true) { onOpenApp(current) }
            else action("Guardar", filled = true) { onSave(current) }
            Spacer(Modifier.width(4.dp))
        }
        copiedNotice -> bubble {
            Icon(Icons.Filled.ContentPaste, null)
            Text("No lo encontré solo. Copié \"$searchText\": pegalo en el buscador (la lupa de arriba) y abrí el cómic.",
                 style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f, fill = false))
            closeButton(onDismissCopied)
        }
    }
}

/** Cuando la página no carga (por ejemplo, sin internet): qué pasó y botones para reintentar o cerrar. */
@Composable
private fun MarvelErrorView(message: String, onRetry: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color.Black).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
           verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Icon(Icons.Filled.WifiOff, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(44.dp))
        Text("No se pudo abrir Marvel Comics", color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
             style = MaterialTheme.typography.titleLarge)
        Text(message, color = Color.White.copy(alpha = 0.75f), textAlign = TextAlign.Center)
        Box(Modifier.widthIn(max = 260.dp)) { PrimaryButton("Reintentar", onClick = onRetry) }
        TextButton(onClick = onClose) { Text("Cerrar", color = Color.White, fontWeight = FontWeight.SemiBold) }
    }
}

/** Pantalla de espera: tapa la página de Marvel mientras la app busca el cómic e inicia sesión sola. */
@Composable
private fun MarvelLoadingCover(query: MarvelQuery, status: String, onClose: () -> Unit, onShowPage: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // La tapa difuminada de fondo.
        if (query.cover != null && Build.VERSION.SDK_INT >= 31) {
            RemoteCover(query.cover, Modifier.align(Alignment.Center).width(520.dp).blur(50.dp).alpha(0.45f))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.2f), Color.Black.copy(alpha = 0.85f)))))
        Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
               verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (query.cover != null) {
                RemoteCover(query.cover, Modifier.width(150.dp), corner = 10.dp)
            } else {
                Box(Modifier.width(150.dp).heightIn(min = 225.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(40.dp))
                }
            }
            Text(query.title, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3,
                 style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Text(status, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 8.dp, top = 6.dp)
            .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.15f))) {
            Icon(Icons.Filled.Close, "Cerrar", tint = Color.White)
        }
        // Por si querés ver qué está haciendo (o terminar vos el inicio de sesión).
        Surface(onClick = onShowPage, color = Color.White.copy(alpha = 0.15f), contentColor = Color.White.copy(alpha = 0.85f),
                shape = RoundedCornerShape(50),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp)) {
            Text("Ver la página", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall,
                 modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
        }
    }
}

// MARK: - Seguir leyendo (Inicio)

/** Tarjeta de un cómic que estás leyendo en Marvel Comics. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarvelContinueCard(entry: MarvelReading.Entry) {
    var menu by remember { mutableStateOf(false) }
    val query = entry.query
    fun hideLocalCopies() = Library.comics.filter { it.cvIssueID == entry.id }.forEach { Library.hideFromRecent(it.id) }
    Box {
        Column(Modifier.width(Settings.coverSize.cardWidth.dp).routeTint(entry.context)
                   .combinedClickable(onClick = { Nav.marvel = MarvelOpen(entry.id, query, entry.context) }, onLongClick = { menu = true })) {
            RemoteCover(entry.cover, Modifier.fillMaxWidth())
            Text(query.title, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                 maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            entry.context?.let { ContinueContextLabel(it) }
            (if (entry.after != null) "Sigue este" else entry.progressText)?.let {
                Text(it, color = AppColors.ink, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Text("En Marvel Comics", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Seguir leyendo en Marvel Comics") },
                             onClick = { menu = false; Nav.marvel = MarvelOpen(entry.id, query, entry.context) })
            DropdownMenuItem(text = { Text("Ver el cómic") }, onClick = { menu = false; Nav.push(Route.Issue(entry.id, query.title)) })
            DropdownMenuItem(text = { Text("Ya lo terminé") }, onClick = {
                menu = false
                MarvelReading.finished(entry.id, query)
                hideLocalCopies()
                AppFiles.scope.launch {
                    val up = MarvelNext.upcoming(entry.id, query, entry.context)
                    // Los que siguen ya los leíste: se pregunta (la ventana la muestra Inicio).
                    if (up != null && up.skipped.isNotEmpty()) Nav.skipAsk = SkipAsk(entry, up)
                    else MarvelReading.queueNext(entry.id, query, entry.context)
                }
            })
            DropdownMenuItem(text = { Text("Quitar de Seguir leyendo") }, onClick = {
                menu = false
                MarvelReading.remove(entry.id)
                hideLocalCopies()
            })
        }
    }
}
