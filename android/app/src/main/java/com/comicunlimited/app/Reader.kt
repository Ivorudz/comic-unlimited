package com.comicunlimited.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.BatteryManager
import android.util.LruCache
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Saca los márgenes blancos de una página escaneada ("Recortar bordes blancos"): como mucho un 12 % de cada lado.
 * Una fila o columna es margen si casi todos sus puntos son blancos (≥ 235).
 */
fun cropWhiteBorders(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    if (w < 50 || h < 50) return src
    val sw = 200
    val sh = (h * sw / w).coerceAtLeast(20)
    val small = Bitmap.createScaledBitmap(src, sw, sh, true)
    val px = IntArray(sw * sh)
    small.getPixels(px, 0, sw, 0, 0, sw, sh)
    if (small !== src) small.recycle()
    fun white(c: Int) = (c shr 16 and 0xFF) >= 235 && (c shr 8 and 0xFF) >= 235 && (c and 0xFF) >= 235
    fun rowWhite(y: Int): Boolean { var n = 0; for (x in 0 until sw) if (!white(px[y * sw + x])) n++; return n <= sw / 100 + 1 }
    fun colWhite(x: Int): Boolean { var n = 0; for (y in 0 until sh) if (!white(px[y * sw + x])) n++; return n <= sh / 100 + 1 }
    val maxX = (sw * 0.12f).toInt()
    val maxY = (sh * 0.12f).toInt()
    var top = 0; while (top < maxY && rowWhite(top)) top++
    var bottom = 0; while (bottom < maxY && rowWhite(sh - 1 - bottom)) bottom++
    var left = 0; while (left < maxX && colWhite(left)) left++
    var right = 0; while (right < maxX && colWhite(sw - 1 - right)) right++
    if (top + bottom + left + right <= 2) return src
    val x0 = left * w / sw
    val y0 = top * h / sh
    val x1 = w - right * w / sw
    val y1 = h - bottom * h / sh
    if (x1 - x0 < w / 2 || y1 - y0 < h / 2) return src
    return runCatching { Bitmap.createBitmap(src, x0, y0, x1 - x0, y1 - y0) }.getOrDefault(src)
}

/** Carga las páginas en segundo plano y guarda las últimas en memoria. */
private class PageLoader(val book: ComicBook, private val maxSide: Int, val crop: Boolean = false) {
    private val big = object : LruCache<Int, Bitmap>(96 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }
    private val small = object : LruCache<Int, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height * 4
    }

    fun cached(i: Int): Bitmap? = big.get(i)
    fun cachedThumb(i: Int): ImageBitmap? = small.get(i)

    suspend fun page(i: Int): Bitmap? = withContext(Dispatchers.IO) {
        big.get(i) ?: runCatching { book.page(i, maxSide) }.getOrNull()?.let { if (crop) cropWhiteBorders(it) else it }?.also { big.put(i, it) }
    }

    suspend fun thumb(i: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        small.get(i) ?: runCatching { book.page(i, 260) }.getOrNull()?.let { if (crop) cropWhiteBorders(it) else it }?.asImageBitmap()?.also { small.put(i, it) }
    }
}

/** Lo que se ve en una "hoja" del lector: una página, dos juntas (de costado) o el final. */
private data class Spread(val pages: List<Int>, val end: Boolean = false)

@Composable
fun ReaderScreen(comicID: String, onClose: () -> Unit, onOpenNext: (LocalComic, LocalComic) -> Unit = { _, _ -> }) {
    val comic = Library.comic(comicID)
    if (comic == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    ReaderPrefs.load()
    val context = LocalContext.current
    val activity = context.findActivity()
    val view = LocalView.current
    val config = LocalConfiguration.current
    val density = LocalDensity.current

    // Tamaño máximo de cada página: un poco más que la pantalla (para que el zoom se vea bien).
    val maxSide = remember {
        val m = context.resources.displayMetrics
        (max(m.widthPixels, m.heightPixels) * 1.4f).toInt().coerceIn(1200, 2600)
    }
    val crop = ReaderPrefs.cropBorders
    val loader by produceState<PageLoader?>(null, comicID, crop) {
        value = null
        val book = withContext(Dispatchers.IO) { runCatching { ComicBook.open(Library.file(comic)) }.getOrNull() }
        value = book?.let { PageLoader(it, maxSide, crop) }
        awaitDispose { runCatching { book?.close() } }
    }

    // Para el historial: desde cuándo y entre qué páginas.
    val sessionStart = remember { System.currentTimeMillis() }
    val sessionFrom = remember { (comic.lastPage ?: 0).let { if (comic.finished) 0 else it } }
    var sessionTo by remember { mutableIntStateOf(sessionFrom) }

    // Pantalla completa, pantalla encendida, giro y brillo; todo vuelve como estaba al cerrar.
    var rotationLocked by remember { mutableStateOf(false) }
    // Si lo terminaste en esta lectura, al cerrar se marca como leído en tu colección de Metron.
    var finishedHere by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        onDispose {
            // Historial de lectura: cuándo, qué páginas y cuánto tiempo.
            Library.comic(comicID)?.let { c ->
                val end = System.currentTimeMillis()
                ReadingHistory.record(c, sessionStart, end, ((end - sessionStart) / 1000).toInt(), sessionFrom, sessionTo, finishedHere)
            }
            val cv = Library.comic(comicID)?.cvIssueID
            if (finishedHere && cv != null) AppFiles.scope.launch { MetronSync.markRead(cv) }
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
    LaunchedEffect(ReaderPrefs.keepScreenOn) {
        val window = activity?.window ?: return@LaunchedEffect
        if (ReaderPrefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    LaunchedEffect(ReaderPrefs.brightnessOn, ReaderPrefs.brightness) {
        val window = activity?.window ?: return@LaunchedEffect
        window.attributes = window.attributes.apply {
            screenBrightness = if (ReaderPrefs.brightnessOn) ReaderPrefs.brightness else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
    LaunchedEffect(rotationLocked) {
        activity?.requestedOrientation = if (rotationLocked) ActivityInfo.SCREEN_ORIENTATION_LOCKED else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    var controls by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    var notePage by remember { mutableStateOf<Int?>(null) }
    var currentPage by remember { mutableIntStateOf((comic.lastPage ?: 0).coerceIn(0, comic.pageCount - 1).let { if (comic.finished) 0 else it }) }
    var pull by remember { mutableFloatStateOf(0f) }
    var brightnessShown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        delay(2500)
        controls = false
    }
    BackHandler { onClose() }

    // Guarda la página y el tiempo por página.
    LaunchedEffect(currentPage) {
        Library.setPage(comicID, currentPage)
        sessionTo = maxOf(sessionTo, currentPage)
        if (currentPage >= comic.pageCount - 1) finishedHere = true
        val start = System.currentTimeMillis()
        try {
            delay(Long.MAX_VALUE)
        } finally {
            ReaderPrefs.addPageTime((System.currentTimeMillis() - start) / 1000f)
        }
    }

    val landscape = config.screenWidthDp > config.screenHeightDp
    // Dirección y tamaño: los de la serie (ajustes propios o manga automático) o los de siempre.
    val live = Library.comic(comicID) ?: comic
    val direction = ReadingProfiles.direction(live)
    val fit = ReadingProfiles.fit(live)
    val vertical = direction == ReadDirection.VERTICAL
    val rtl = direction == ReadDirection.RTL
    val double = landscape && ReaderPrefs.twoPages && !vertical
    val spreads = remember(comic.pageCount, double) {
        val list = mutableListOf<Spread>()
        if (double) {
            list += Spread(listOf(0)) // la tapa sola
            var i = 1
            while (i < comic.pageCount) {
                list += Spread(if (i + 1 < comic.pageCount) listOf(i, i + 1) else listOf(i))
                i += 2
            }
        } else {
            for (i in 0 until comic.pageCount) list += Spread(listOf(i))
        }
        list += Spread(emptyList(), end = true)
        list
    }
    fun spreadOf(page: Int) = spreads.indexOfFirst { page in it.pages }.coerceAtLeast(0)

    val pager = rememberPagerState(initialPage = spreadOf(currentPage)) { spreads.size }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = currentPage)

    // Al girar el teléfono (cambian las hojas), se queda en la misma página.
    LaunchedEffect(spreads) {
        if (!vertical) pager.scrollToPage(spreadOf(currentPage))
    }
    LaunchedEffect(pager, spreads, vertical) {
        if (vertical) return@LaunchedEffect
        snapshotFlow { pager.settledPage }.collect { s ->
            val spread = spreads.getOrNull(s) ?: return@collect
            if (spread.end) { Library.setFinished(comicID, true); finishedHere = true } else currentPage = spread.pages.first()
        }
    }
    LaunchedEffect(list, vertical) {
        if (!vertical) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex }.collect { currentPage = it.coerceAtMost(comic.pageCount - 1) }
    }
    LaunchedEffect(vertical) {
        if (vertical) list.scrollToItem(currentPage) else pager.scrollToPage(spreadOf(currentPage))
    }

    fun goTo(page: Int) {
        scope.launch {
            val p = page.coerceIn(0, comic.pageCount - 1)
            if (vertical) list.scrollToItem(p) else pager.scrollToPage(spreadOf(p))
        }
    }

    fun turn(step: Int) {
        scope.launch {
            val target = (pager.currentPage + step).coerceIn(0, spreads.size - 1)
            pager.animateScrollToPage(target)
        }
    }

    val pullLimit = with(density) { 120.dp.toPx() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - pull / (pullLimit * 3)).coerceIn(0.3f, 1f)))) {
        val l = loader
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull }) {
            if (l == null) {
                Text("Abriendo…", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.Center))
            } else if (vertical) {
                VerticalReader(l, comic.pageCount, list, onTap = { controls = !controls })
            } else {
                HorizontalPager(
                    state = pager, reverseLayout = rtl, beyondViewportPageCount = 1,
                    key = { spreads[it].pages.firstOrNull() ?: -1 },
                    modifier = Modifier.fillMaxSize(),
                ) { s ->
                    val spread = spreads[s]
                    if (spread.end) {
                        EndPage(Library.comic(comicID) ?: comic, onAgain = { goTo(0) }, onClose = onClose, onOpenNext = onOpenNext)
                    } else {
                        ZoomablePage(
                            comicID = comicID, loader = l, pages = if (rtl) spread.pages.reversed() else spread.pages,
                            rtl = rtl, fit = fit, cropped = crop, active = pager.settledPage == s,
                            onToggleControls = { controls = !controls },
                            onTurn = { step -> turn(step) },
                            onPull = { pull = it },
                            onPullEnd = { close -> if (close) onClose() else scope.launch { animate(pull, 0f) { v, _ -> pull = v } } },
                            pullLimit = pullLimit,
                            onBrightness = { delta, active ->
                                brightnessShown = active
                                if (delta != 0f) ReaderPrefs.setBrightness(true, ReaderPrefs.brightness + delta)
                            },
                        )
                    }
                }
            }
        }

        // Modo nocturno: una capa cálida y una oscura (no tapan los toques).
        if (ReaderPrefs.night) {
            Box(Modifier.fillMaxSize().background(Color(0xFFFF8A1E).copy(alpha = ReaderPrefs.warmth * 0.32f)))
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = ReaderPrefs.darkness * 0.65f)))
        }

        if (brightnessShown) BrightnessIndicator(ReaderPrefs.brightness, Modifier.align(Alignment.CenterStart).padding(start = 24.dp))

        if (!controls && ReaderPrefs.clock) ReaderClock(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(10.dp))

        AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            TopControls(comic.displayTitle, rotationLocked, bookmarked = currentPage in live.bookmarks, onClose = onClose,
                        onRotation = { rotationLocked = !rotationLocked }, onSettings = { settingsOpen = true },
                        onBookmark = {
                            val removing = currentPage in live.bookmarks
                            Library.toggleBookmark(comicID, currentPage)
                            // Si estaba en tu comentario, sale también de ahí.
                            if (removing) RealEntry.of(live)?.let { RealLibrary.removePage(currentPage, it) }
                        },
                        onBookmarkLong = { notePage = currentPage })
        }
        AnimatedVisibility(controls && l != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            if (l != null) BottomControls(l, comic.pageCount, currentPage, rtl, onGo = { goTo(it) })
        }
    }

    if (settingsOpen) ReaderSettingsSheet(live, currentPage, onGo = { goTo(it) }) { settingsOpen = false }
    // Mantener apretado el marcador: comentar esta página (PageComments.kt).
    notePage?.let { p -> PageNoteSheet(live, p, comic.pageCount) { notePage = null } }
}

/**
 * Una hoja con zoom: dos dedos para agrandar, doble toque (a la viñeta si las encontró), arrastrar cuando está agrandada,
 * tocar los bordes para pasar, deslizar hacia abajo para cerrar y el rincón de abajo a la izquierda para el brillo.
 */
@Composable
private fun ZoomablePage(
    comicID: String, loader: PageLoader, pages: List<Int>, rtl: Boolean, fit: PageFit, cropped: Boolean, active: Boolean,
    onToggleControls: () -> Unit, onTurn: (Int) -> Unit,
    onPull: (Float) -> Unit, onPullEnd: (Boolean) -> Unit, pullLimit: Float,
    onBrightness: (Float, Boolean) -> Unit,
) {
    val bitmaps = pages.map { i ->
        produceState(loader.cached(i), i) { if (value == null) value = loader.page(i) }.value
    }
    val single = pages.size == 1
    val panels by produceState<List<RectF>>(emptyList(), bitmaps.firstOrNull(), single, rtl) {
        val bmp = bitmaps.firstOrNull()
        value = if (single && bmp != null && (ReaderPrefs.smartZoom || ReaderPrefs.panelMode || ReaderPrefs.showPanels))
            withContext(Dispatchers.Default) { runCatching { PanelStore.panels(comicID, pages[0], rtl, bmp, cropped) }.getOrDefault(emptyList()) }
        else emptyList()
    }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val vw = constraints.maxWidth.toFloat()
        val vh = constraints.maxHeight.toFloat()
        if (bitmaps.any { it == null }) {
            Text("…", color = Color.White.copy(alpha = 0.5f))
            return@BoxWithConstraints
        }
        val bmps = bitmaps.filterNotNull()
        // Tamaño del contenido (dos páginas a la misma altura, una al lado de la otra).
        val h0 = bmps.maxOf { it.height }.toFloat()
        val cw = bmps.sumOf { (it.width * h0 / it.height).toDouble() }.toFloat()
        val ch = h0
        val fitScale = when (fit) {
            PageFit.WHOLE -> min(vw / cw, vh / ch)
            PageFit.WIDTH -> vw / cw
            PageFit.HEIGHT -> vh / ch
        }
        val bw = cw * fitScale
        val bh = ch * fitScale

        var scale by remember(pages, fit) { mutableFloatStateOf(1f) }
        var offset by remember(pages, fit) { mutableStateOf(Offset(0f, max(0f, (bh - vh) / 2))) }
        var panelIndex by remember(pages) { mutableIntStateOf(-1) }
        val scope = rememberCoroutineScope()

        fun clamp(o: Offset, s: Float): Offset {
            val mx = max(0f, (bw * s - vw) / 2)
            val my = max(0f, (bh * s - vh) / 2)
            return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
        }

        /** Punto de la página (en el tamaño base) que está debajo del dedo. */
        fun contentPoint(p: Offset, s: Float = scale, o: Offset = offset) =
            Offset((p.x - (vw / 2 + o.x - bw * s / 2)) / s, (p.y - (vh / 2 + o.y - bh * s / 2)) / s)

        fun offsetFor(p: Offset, c: Offset, s: Float) = Offset(p.x - vw / 2 + bw * s / 2 - c.x * s, p.y - vh / 2 + bh * s / 2 - c.y * s)

        fun animateTo(s: Float, o: Offset) {
            val fromS = scale
            val fromO = offset
            val target = clamp(o, s)
            scope.launch {
                animate(0f, 1f) { t, _ ->
                    scale = fromS + (s - fromS) * t
                    offset = Offset(fromO.x + (target.x - fromO.x) * t, fromO.y + (target.y - fromO.y) * t)
                }
            }
        }

        fun reset() = animateTo(1f, Offset(0f, max(0f, (bh - vh) / 2)))

        fun showPanel(r: RectF) {
            val margin = 1.03f
            val s = min(vw / (r.width() * bw * margin), vh / (r.height() * bh * margin)).coerceIn(1f, 5f)
            val pc = Offset(r.centerX() * bw, r.centerY() * bh)
            animateTo(s, Offset(s * (bw / 2 - pc.x), s * (bh / 2 - pc.y)))
        }

        // Al dejar de verla, vuelve a verse entera.
        LaunchedEffect(active) { if (!active) { scale = 1f; offset = Offset(0f, max(0f, (bh - vh) / 2)); panelIndex = -1 } }

        fun step(forward: Boolean) {
            if (ReaderPrefs.panelMode && panels.isNotEmpty()) {
                val next = panelIndex + if (forward) 1 else -1
                if (next in panels.indices) {
                    panelIndex = next
                    showPanel(panels[next])
                    return
                }
                if (next == -1 && panelIndex >= 0) {
                    panelIndex = -1
                    reset()
                    return
                }
            }
            onTurn(if (forward) 1 else -1)
        }

        val cornerW = with(LocalDensity.current) { 110.dp.toPx() }
        val cornerH = with(LocalDensity.current) { 200.dp.toPx() }
        val slop = with(LocalDensity.current) { 10.dp.toPx() }

        Box(
            Modifier.fillMaxSize()
                .pointerInput(pages, bw, bh, panels) {
                    detectTapGestures(
                        onDoubleTap = { p ->
                            panelIndex = -1
                            if (scale > 1.05f) {
                                reset()
                            } else if (ReaderPrefs.smartZoom && panels.isNotEmpty()) {
                                val c = contentPoint(p)
                                val n = Offset(c.x / bw, c.y / bh)
                                val hit = panels.filter { it.contains(n.x, n.y) }.minByOrNull { it.width() * it.height() }
                                    ?: panels.minByOrNull { hypot(it.centerX() - n.x, it.centerY() - n.y) }
                                if (hit != null) showPanel(hit)
                            } else {
                                val s = 2.5f
                                animateTo(s, offsetFor(p, contentPoint(p), s))
                            }
                        },
                        onTap = { p ->
                            val x = p.x / vw
                            when {
                                x < 0.3f && (ReaderPrefs.tapEdges || ReaderPrefs.panelMode) -> step(forward = rtl)
                                x > 0.7f && (ReaderPrefs.tapEdges || ReaderPrefs.panelMode) -> step(forward = !rtl)
                                else -> onToggleControls()
                            }
                        },
                    )
                }
                .pointerInput(pages, bw, bh) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val inCorner = down.position.x < cornerW && down.position.y > vh - cornerH
                        var mode = 0 // 0 = nada todavía, 1 = zoom/arrastre, 2 = cerrar, 3 = brillo, 4 = lo maneja el pasador de páginas
                        var total = Offset.Zero
                        var velocityY = 0f
                        var lastTime = down.uptimeMillis
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                mode = 1
                                val zoom = event.calculateZoom()
                                val centroid = event.calculateCentroid()
                                val panChange = event.calculatePan()
                                val newScale = (scale * zoom).coerceIn(1f, 5f)
                                val c = contentPoint(centroid - panChange)
                                offset = clamp(offsetFor(centroid, c, newScale), newScale)
                                scale = newScale
                                event.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
                            } else if (pressed == 1) {
                                val change = event.changes.first { it.pressed }
                                val pan = change.positionChange()
                                total += pan
                                val dt = (change.uptimeMillis - lastTime).coerceAtLeast(1)
                                velocityY = pan.y / dt * 1000f
                                lastTime = change.uptimeMillis
                                val canPan = bw * scale > vw + 1 || bh * scale > vh + 1
                                if (mode == 0 && total.getDistance() > slop) {
                                    val verticalMove = abs(total.y) > abs(total.x) * 1.3f
                                    mode = when {
                                        inCorner && verticalMove && scale <= 1.01f -> 3
                                        canPan -> 1
                                        verticalMove && total.y > 0 && scale <= 1.01f -> 2
                                        else -> 4
                                    }
                                }
                                when (mode) {
                                    1 -> {
                                        val target = clamp(offset + pan, scale)
                                        val moved = target - offset
                                        // En el borde, el gesto de costado pasa de página.
                                        if (abs(pan.x) > abs(pan.y) && abs(moved.x) < 0.5f && abs(pan.x) > 0.5f) {
                                            mode = 4
                                        } else {
                                            offset = target
                                            change.consume()
                                        }
                                    }
                                    2 -> {
                                        onPull(max(0f, total.y))
                                        change.consume()
                                    }
                                    3 -> {
                                        onBrightness(-pan.y / (vh * 0.6f), true)
                                        change.consume()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        if (mode == 2) onPullEnd(total.y > pullLimit || velocityY > 1800f)
                        if (mode == 3) onBrightness(0f, false)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.requiredSize(with(LocalDensity.current) { bw.toDp() }, with(LocalDensity.current) { bh.toDp() })
                    .graphicsLayer {
                        scaleX = scale; scaleY = scale
                        translationX = offset.x; translationY = offset.y
                    },
            ) {
                Row(Modifier.fillMaxSize()) {
                    bmps.forEach { b ->
                        Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds,
                              modifier = Modifier.fillMaxHeight().weight(b.width.toFloat() / b.height))
                    }
                }
                if (ReaderPrefs.showPanels && panels.isNotEmpty()) PanelOverlay(panels, panelIndex, scale)
            }
        }
        if (ReaderPrefs.panelMode && panelIndex >= 0 && panels.isNotEmpty()) {
            Text("${panelIndex + 1} / ${panels.size}", color = Color.White, style = MaterialTheme.typography.labelMedium,
                 modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp)
                     .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}

/** Dibuja el borde y el número de cada viñeta encontrada. */
@Composable
private fun PanelOverlay(panels: List<RectF>, current: Int, zoom: Float) {
    val accent = AppColors.accent
    Canvas(Modifier.fillMaxSize()) {
        panels.forEachIndexed { i, r ->
            drawRect(
                color = if (i == current) accent else Color(0xFF3CC3F0),
                topLeft = Offset(r.left * size.width, r.top * size.height),
                size = Size(r.width() * size.width, r.height() * size.height),
                style = Stroke(width = 3.dp.toPx() / zoom),
            )
            val u = 1f / zoom // así el número y el borde no se agrandan con el zoom
            drawCircle(Color.Black.copy(alpha = 0.6f), radius = 11.dp.toPx() * u,
                       center = Offset(r.left * size.width + 16.dp.toPx() * u, r.top * size.height + 16.dp.toPx() * u))
            drawContext.canvas.nativeCanvas.drawText(
                "${i + 1}", r.left * size.width + 16.dp.toPx() * u, r.top * size.height + 21.dp.toPx() * u,
                android.graphics.Paint().apply {
                    color = android.graphics.Color.WHITE
                    textSize = 13.dp.toPx() * u
                    textAlign = android.graphics.Paint.Align.CENTER
                    isFakeBoldText = true
                },
            )
        }
    }
}

/** Modo vertical continuo (como un webtoon), con zoom de dos dedos o doble toque. */
@Composable
private fun VerticalReader(loader: PageLoader, count: Int, list: androidx.compose.foundation.lazy.LazyListState, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var shiftX by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val vw = constraints.maxWidth.toFloat()
        fun clampX(x: Float, s: Float) = x.coerceIn(-(s - 1) * vw / 2, (s - 1) * vw / 2)
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { p ->
                            if (scale > 1.05f) { scale = 1f; shiftX = 0f } else { scale = 2f; shiftX = clampX((vw / 2 - p.x) * 1f, 2f) }
                        },
                        onTap = { onTap() },
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                val newScale = (scale * event.calculateZoom()).coerceIn(1f, 4f)
                                shiftX = clampX(shiftX + event.calculatePan().x, newScale)
                                scale = newScale
                                event.changes.forEach { it.consume() }
                            } else if (pressed == 1 && scale > 1.01f) {
                                val change = event.changes.first { it.pressed }
                                val pan = change.positionChange()
                                if (abs(pan.x) > abs(pan.y)) {
                                    shiftX = clampX(shiftX + pan.x, scale)
                                    change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = shiftX },
        ) {
            items(count) { i ->
                val bitmap by produceState(loader.cached(i), i) { if (value == null) value = loader.page(i) }
                val b = bitmap
                if (b == null) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                } else {
                    Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillWidth,
                          modifier = Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height))
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TopControls(title: String, rotationLocked: Boolean, bookmarked: Boolean, onClose: () -> Unit, onRotation: () -> Unit,
                        onSettings: () -> Unit, onBookmark: () -> Unit, onBookmarkLong: () -> Unit) {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
            .statusBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
    ) {
        ReaderRoundButton(Icons.Filled.Close, "Cerrar", onClose)
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
             modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
        // Tocar: marcar o desmarcar. Mantener apretado: comentar esta página.
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))
                .combinedClickable(
                    onClickLabel = if (bookmarked) "Sacar el marcador" else "Marcar esta página",
                    onLongClickLabel = "Comentar esta página",
                    onLongClick = {
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        onBookmarkLong()
                    },
                    onClick = onBookmark,
                ),
            contentAlignment = Alignment.Center) {
            Icon(if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                 contentDescription = if (bookmarked) "Sacar el marcador" else "Marcar esta página", tint = Color.White)
        }
        Spacer(Modifier.width(6.dp))
        ReaderRoundButton(if (rotationLocked) Icons.Filled.ScreenLockRotation else Icons.Filled.ScreenRotation,
                    if (rotationLocked) "Destrabar el giro" else "Trabar el giro", onRotation)
        Spacer(Modifier.width(6.dp))
        ReaderRoundButton(Icons.Filled.Settings, "Opciones del lector", onSettings)
    }
}

@Composable
internal fun ReaderRoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp).background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))) {
        Icon(icon, contentDescription = label, tint = Color.White)
    }
}

/** Panel de abajo: página, tiempo que falta, barra con vista previa y miniaturas. */
@Composable
private fun BottomControls(loader: PageLoader, count: Int, page: Int, rtl: Boolean, onGo: (Int) -> Unit) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    val thumbs = rememberLazyListState()
    LaunchedEffect(page) { thumbs.animateScrollToItem((page - 2).coerceAtLeast(0)) }
    Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().navigationBarsPadding().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        scrub?.let { v ->
            val target = v.roundToInt().coerceIn(0, count - 1)
            val preview by produceState(loader.cachedThumb(target), target) { value = loader.thumb(target) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 10.dp)) {
                Box(Modifier.width(150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)) {
                    preview?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                }
                Text("${target + 1}", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xE6141519)).padding(12.dp),
        ) {
            val left = count - 1 - page
            val minutes = (left * ReaderPrefs.secondsPerPage / 60f).roundToInt()
            Row {
                Text("Página ${page + 1} de $count", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (left > 0) Text(if (minutes < 1) "menos de 1 min" else "~$minutes min", color = Color.White.copy(alpha = 0.7f),
                                   style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = scrub ?: page.toFloat(),
                onValueChange = { scrub = it },
                onValueChangeFinished = { scrub?.let { onGo(it.roundToInt()) }; scrub = null },
                valueRange = 0f..max(1, count - 1).toFloat(),
                colors = SliderDefaults.colors(thumbColor = AppColors.accent, activeTrackColor = AppColors.accent, inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
                modifier = Modifier.graphicsLayer { if (rtl) scaleX = -1f },
            )
            if (ReaderPrefs.thumbnails) LazyRow(state = thumbs, reverseLayout = rtl, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(List(count) { it }) { _, i ->
                    val image by produceState(loader.cachedThumb(i), i) { value = loader.thumb(i) }
                    val selected = i == page
                    Box(
                        Modifier.width(if (selected) 50.dp else 42.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(7.dp))
                            .background(Color.DarkGray)
                            .then(if (selected) Modifier.border(2.dp, AppColors.accent, RoundedCornerShape(7.dp)) else Modifier)
                            .clickable { onGo(i) },
                    ) {
                        image?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
}

/** Final del cómic. */
@Composable
private fun EndPage(comic: LocalComic, onAgain: () -> Unit, onClose: () -> Unit, onOpenNext: (LocalComic, LocalComic) -> Unit) {
    val again = RereadPlan.keys
    val up = remember(comic.id, comic.lastContext, comic.finished, again) { NextIssue.upNext(comic) }
    val reward = remember(comic.id) {
        if (RouteTrip.hadRead(listOfNotNull(comic.cvIssueID) + comic.contents.orEmpty().map { it.cvID })) null else GuideProgress.reward(comic)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.Center,
           horizontalAlignment = Alignment.CenterHorizontally) {
        LocalCover(comic, Modifier.width(150.dp), showProgress = false)
        Text("Terminaste", color = AppColors.accent, fontWeight = FontWeight.Black, fontSize = 28.sp, modifier = Modifier.padding(top = 18.dp))
        Text(comic.displayTitle, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        // Puntos en las rutas de lectura (si este número está en alguna).
        reward?.let { (points, routes) ->
            Text("+$points puntos · Ruta ${routes.joinToString(" y ")}", color = Color(0xFF121419), fontWeight = FontWeight.ExtraBold,
                 style = MaterialTheme.typography.bodyMedium,
                 modifier = Modifier.padding(bottom = 16.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFD400))
                     .padding(horizontal = 14.dp, vertical = 8.dp))
        }
        // "¿Qué te pareció?": estrellas, manitos y comentario.
        RateCard(RealEntry.of(comic), Modifier.widthIn(max = 420.dp).padding(bottom = 16.dp))
        val next = up?.next?.takeIf { up.skipped.isEmpty() }?.let { it to up.label }
        if (up != null && up.skipped.isNotEmpty()) {
            // Los que siguen ya los leíste: se saltean o se vuelven a leer.
            SkipCard(up.notice, up.next?.displayTitle, Modifier.widthIn(max = 420.dp),
                     onSkip = { up.next?.let { onOpenNext(comic, it) } },
                     onAgain = { RereadPlan.add(up.again); onOpenNext(comic, up.skipped.first()) })
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Cerrar", onClick = onClose)
        } else if (next != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp)
                .clip(RoundedCornerShape(16.dp)).background(AppColors.accent).clickable { onOpenNext(comic, next.first) }.padding(12.dp)) {
                LocalCover(next.first, Modifier.width(46.dp), showProgress = false)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(next.second, color = AppColors.onAccent.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium,
                         maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Siguiente número: ${next.first.displayTitle}", color = AppColors.onAccent, fontWeight = FontWeight.ExtraBold,
                         maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (RereadPlan.keys(next.first).any { it in again }) RereadingNote(Color.White.copy(alpha = 0.8f))
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Cerrar", onClick = onClose)
        } else {
            PrimaryButton("Cerrar", onClick = onClose)
        }
        Spacer(Modifier.height(10.dp))
        Text("Volver a empezar", color = Color.White.copy(alpha = 0.8f), fontWeight = FontWeight.Bold,
             modifier = Modifier.clickable(onClick = onAgain).padding(12.dp))
    }
}

/** Barrita del brillo mientras se desliza en el rincón. */
@Composable
fun BrightnessIndicator(value: Float, modifier: Modifier) {
    Box(modifier.width(8.dp).height(150.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(value).align(Alignment.BottomCenter).background(Color.White))
    }
}

/** Hora y batería (con los controles escondidos). */
@Composable
fun ReaderClock(modifier: Modifier) {
    val context = LocalContext.current
    val text by produceState("") {
        val format = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            val battery = (context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            value = format.format(Date()) + if (battery in 0..100) " · $battery %" else ""
            delay(30_000)
        }
    }
    Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp,
         modifier = modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** Engranaje ⚙︎: opciones del lector. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsSheet(comic: LocalComic, page: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
               verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Opciones del lector", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = AppColors.ink)
            // Marcadores de este cómic.
            SheetLabel("Marcadores")
            if (comic.bookmarks.isEmpty()) {
                Text("Tocá el marcador de arriba para guardar una página; mantenelo apretado para escribir una nota.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            } else comic.bookmarks.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onGo(p); onDismiss() }.padding(vertical = 6.dp)) {
                    Icon(Icons.Filled.Bookmark, null, tint = AppColors.accent, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text("Página ${p + 1}", color = AppColors.ink, fontWeight = if (p == page) FontWeight.Bold else FontWeight.Normal)
                        comic.pageNotes[p]?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                                                       overflow = TextOverflow.Ellipsis) }
                    }
                    IconButton(onClick = { Library.toggleBookmark(comic.id, p) }) { Icon(Icons.Filled.Close, "Sacar el marcador", tint = AppColors.ink2) }
                }
            }
            // TPB: dónde empieza cada número.
            comic.contents?.takeIf { it.isNotEmpty() }?.let { contents ->
                SheetLabel("Números de este TPB")
                Text("En la primera página de cada número, tocá \"Empieza acá\". Después, desde su ficha, \"Leer este número\" abre directo ahí.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                contents.forEach { issue ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.weight(1f).let { m -> issue.startPage?.let { sp -> m.clickable { onGo(sp); onDismiss() } } ?: m }) {
                            Text(issue.title, color = AppColors.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(issue.startPage?.let { "Empieza en la página ${it + 1} · tocá para ir" } ?: "Sin marcar",
                                 color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(if (issue.startPage == page) "Quitar" else "Empieza acá", color = AppColors.accent, fontWeight = FontWeight.Bold,
                             style = MaterialTheme.typography.labelLarge,
                             modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                 Library.setStartPage(comic.id, issue.cvID, if (issue.startPage == page) null else page)
                             }.padding(horizontal = 10.dp, vertical = 8.dp))
                    }
                }
            }
            val profile = ReadingProfiles.profile(comic)
            val series = ReadingProfiles.seriesName(comic)
            SheetLabel("Dirección")
            ChoiceChips(ReadDirection.entries, ReadingProfiles.direction(comic), { it.label }) { ReadingProfiles.changeDirection(comic, it) }
            if (ReadingProfiles.mangaApplies(comic)) {
                Text("De derecha a izquierda porque es de una editorial de manga.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            SheetLabel("Tamaño de página")
            ChoiceChips(PageFit.entries, ReadingProfiles.fit(comic), { it.label }) { ReadingProfiles.changeFit(comic, it) }
            SheetSwitch("Recordar para «$series»", profile != null) { on ->
                if (on) ReadingProfiles.remember(comic) else ReadingProfiles.forget(comic)
            }
            Text(if (profile != null) "La dirección y el tamaño que elijas quedan para todos los números de esta serie."
                 else "Si lo prendés, esta serie se lee siempre así (las demás no cambian).",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            if (ReadingProfiles.isManga(comic)) {
                SheetSwitch("Manga de derecha a izquierda automático", ReadingProfiles.autoManga) { ReadingProfiles.changeAutoManga(it) }
            }
            SheetLabel("Viñetas")
            SheetSwitch("Doble toque: zoom a la viñeta", ReaderPrefs.smartZoom) { ReaderPrefs.changeSmartZoom(it) }
            SheetSwitch("Viñeta por viñeta (tocá los bordes)", ReaderPrefs.panelMode) { ReaderPrefs.changePanelMode(it) }
            SheetSwitch("Mostrar las viñetas encontradas", ReaderPrefs.showPanels) { ReaderPrefs.changeShowPanels(it) }
            SheetLabel("Lectura")
            SheetSwitch("Tocar los bordes para pasar", ReaderPrefs.tapEdges) { ReaderPrefs.changeTapEdges(it) }
            SheetSwitch("Miniaturas abajo", ReaderPrefs.thumbnails) { ReaderPrefs.changeThumbnails(it) }
            SheetSwitch("Recortar bordes blancos", ReaderPrefs.cropBorders) { ReaderPrefs.changeCropBorders(it) }
            SheetSwitch("Dos páginas con el teléfono de costado", ReaderPrefs.twoPages) { ReaderPrefs.changeTwoPages(it) }
            SheetSwitch("Pantalla siempre encendida", ReaderPrefs.keepScreenOn) { ReaderPrefs.changeKeepScreenOn(it) }
            SheetSwitch("Hora y batería", ReaderPrefs.clock) { ReaderPrefs.changeClock(it) }
            SheetLabel("Brillo")
            SheetSwitch("Brillo propio del lector", ReaderPrefs.brightnessOn) { ReaderPrefs.setBrightness(it) }
            if (ReaderPrefs.brightnessOn) SheetSlider(ReaderPrefs.brightness) { ReaderPrefs.setBrightness(true, it) }
            Text("También: deslizá arriba o abajo en el rincón de abajo a la izquierda.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            SheetLabel("Modo nocturno")
            SheetSwitch("Modo nocturno", ReaderPrefs.night) { ReaderPrefs.changeNight(it) }
            if (ReaderPrefs.night) {
                Text("Calidez", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                SheetSlider(ReaderPrefs.warmth) { ReaderPrefs.changeWarmth(it) }
                Text("Oscuridad", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                SheetSlider(ReaderPrefs.darkness) { ReaderPrefs.changeDarkness(it) }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, color = AppColors.ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun SheetSwitch(text: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp)) {
        Text(text, color = AppColors.ink, modifier = Modifier.weight(1f))
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent, checkedThumbColor = AppColors.onAccent))
    }
}

@Composable
private fun SheetSlider(value: Float, onChange: (Float) -> Unit) {
    Slider(value, onChange, colors = SliderDefaults.colors(thumbColor = AppColors.accent, activeTrackColor = AppColors.accent))
}
