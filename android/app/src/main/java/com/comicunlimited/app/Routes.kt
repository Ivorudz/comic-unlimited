package com.comicunlimited.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

// Pestaña Rutas (como StartGuide.swift y GuideRouteViews.swift del iPhone, estilo clásico):
// tu nivel, las rutas de lectura con el orden de CBRO, la pantalla de cada ruta (Camino o Bloques),
// el detalle de cada parada y recomendaciones sueltas. Las tapas salen de Comic Vine al verlas.

private val Yellow = Color(0xFFFFC21A)
private val EventOrange = Color(0xFFE65C00)

// MARK: - Pestaña

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutesTab() {
    BrowsingAs(null)
    var basics by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { RouteContinuation.start() }
    val read = GuideProgress.readSet()
    val routes = RouteInfo.all.mapNotNull { info -> GuideRoutesStore.route(info.id)?.let { info to it } }
    val total = routes.fold(GuideProgress.Score()) { acc, (_, r) -> acc + GuideProgress.score(r, read) }
    val owned = Library.comicsByIssue

    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScroll(Tab.RUTAS)).padding(vertical = 16.dp)) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BigTitle("Rutas", Modifier.weight(1f))
                IconButton(onClick = { basics = true }) { Icon(Icons.Filled.HelpOutline, "Lo básico", tint = AppColors.accent) }
            }
            Text("¿No sabés por dónde empezar a leer?", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium,
                 modifier = Modifier.padding(bottom = 14.dp))
            LevelCard(total)
            SectionTitle("Rutas de lectura")
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                routes.forEachIndexed { index, (info, route) ->
                    if (Appearance.modern) ModernRouteCard(info, route, GuideProgress.score(route, read), read, index) { Nav.push(Route.GuideRoute(info.id)) }
                    else RouteCard(info, route, GuideProgress.score(route, read), read, owned) { Nav.push(Route.GuideRoute(info.id)) }
                }
            }
            SectionTitle("Si no sabés qué te gusta")
        }
        StartGuidePicks.groups.forEach { group ->
            Text(group.first, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
                 modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 14.dp)) {
                items(group.second, key = { it.key }) { pick -> PickCard(pick) }
            }
        }
        Text("Orden: CBRO (CBL-ReadingLists). Tapas: Comic Vine; pertenecen a sus editoriales.", color = AppColors.ink2,
             style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
    }

    if (basics) {
        ModalBottomSheet(onDismissRequest = { basics = false }, containerColor = AppColors.paper) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Lo básico", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                Term("Número (#)", "Cada revista que sale, por ejemplo Batman #1 (unas 20 a 30 páginas).")
                Term("Serie", "Todos los números de un título. Cuando vuelve a empezar desde el #1 es un \"volumen\" nuevo: por eso ves el año al lado del nombre.")
                Term("Evento", "Una historia grande que cruza muchas series. Su centro es el Core. En el camino \"La historia\" está lo que hace falta para entenderla.")
                Term("Tie-in", "Un número de otra serie que se conecta con la historia. Puede ser esencial, complementario (suma, pero sin él se entiende igual) o Red skies (casi no se conecta).")
                Term("Prelude y Epilogue", "Lo que prepara la historia y lo que la cierra.")
                Term("Era", "Una época de la editorial (por ejemplo Marvel Disassembled o Los Nuevos 52). Completar lo esencial de una era da una medalla.")
                Term("Puntos", "Cada número leído de una ruta suma 10 (los extras, 20). Las tapas a color son las que tenés en tu Biblioteca.")
            }
        }
    }
}

@Composable
private fun Term(name: String, text: String) {
    val ink = AppColors.ink
    val ink2 = AppColors.ink2
    Text(buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = ink)) { append("$name: ") }
        withStyle(SpanStyle(color = ink2)) { append(text) }
    }, style = MaterialTheme.typography.bodyMedium)
}

/** Barrita de avance. */
@Composable
fun ProgressLine(fraction: Float, color: Color, track: Color = AppColors.chip, height: Dp = 8.dp) {
    Box(Modifier.fillMaxWidth().height(height).clip(CircleShape).background(track)) {
        if (fraction > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0.03f, 1f)).clip(CircleShape).background(color))
    }
}

/** Tu nivel, tus puntos y tus medallas. */
@Composable
private fun LevelCard(score: GuideProgress.Score) {
    val level = GuideProgress.level(score.points)
    val fraction = level.next?.let { (score.points - level.from).toFloat() / maxOf(it - level.from, 1) } ?: 1f
    val accent = AppColors.accent
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
               .background(Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.62f)))).padding(16.dp),
           verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("NIVEL ${level.index + 1}", color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Black,
                     style = MaterialTheme.typography.labelMedium)
                Text(level.name, color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${score.points}", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
                Text("puntos", color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
            }
        }
        ProgressLine(fraction, Yellow, Color.White.copy(alpha = 0.25f))
        Text(level.next?.let { "Te faltan ${it - score.points} puntos para ${GuideProgress.levels[level.index + 1].second}" } ?: "¡Llegaste al nivel más alto!",
             color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LevelStat("${score.issues}", "leídos", Icons.AutoMirrored.Filled.MenuBook, Modifier.weight(1f))
            LevelStat("${score.medals + score.stories}", "medallas", Icons.Filled.MilitaryTech, Modifier.weight(1f))
            LevelStat("${score.routesDone}", "rutas completas", Icons.Filled.EmojiEvents, Modifier.weight(1.2f))
        }
    }
}

@Composable
private fun LevelStat(value: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(icon, null, tint = Yellow, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(5.dp))
        Column {
            Text(value, color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.bodyMedium)
            Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** El primer número sin leer de una parada (o el primero). */
private fun firstUnread(route: RouteData, block: RouteBlock, read: Set<Int>) =
    block.indices.firstOrNull { route.items[it].cvID !in read } ?: block.indices[0]

@Composable
private fun RouteCard(info: RouteInfo, route: RouteData, score: GuideProgress.Score, read: Set<Int>, owned: Map<Int, LocalComic>,
                      onClick: () -> Unit) {
    val path = GuideProgress.path(info.id)
    val toRead = read - RereadPlan.issues
    val next = GuideProgress.next(route, path, toRead)
    val nextID = next?.let { route.items[firstUnread(route, it, toRead)].cvID }
    val essential = route.essentialCount
    val essentialRead = remember(route, read) { route.items.count { !it.isExtra && it.cvID in read } }
    LaunchedEffect(nextID) { nextID?.let(GuideCovers::want) }
    Surface(onClick = onClick, color = AppColors.card, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, AppColors.line),
            modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
            Box(Modifier.width(62.dp)) {
                if (nextID != null) {
                    RemoteCover(GuideCovers.url(nextID), Modifier.fillMaxWidth(), gray = owned[nextID] == null)
                } else {
                    Box(Modifier.fillMaxWidth().height(93.dp).clip(RoundedCornerShape(6.dp)).background(info.color.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center) { Icon(info.icon, null, tint = info.color, modifier = Modifier.size(34.dp)) }
                }
                Box(Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 6.dp).size(26.dp).clip(CircleShape).background(info.color),
                    contentAlignment = Alignment.Center) { Icon(info.icon, null, tint = Color.White, modifier = Modifier.size(15.dp)) }
            }
            Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(route.title, color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium,
                         modifier = Modifier.weight(1f))
                    Text("${score.points} pts", color = AppColors.accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelMedium)
                }
                Text("${info.subtitle} · $essential esenciales", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                     maxLines = 1, overflow = TextOverflow.Ellipsis)
                ProgressLine(essentialRead.toFloat() / maxOf(essential, 1), info.color, height = 6.dp)
                Text(when {
                    score.issues == 0 -> "Elegí por dónde empezar"
                    next != null -> "Seguí por: ${next.series.label} ${next.numbersText}"
                    else -> "¡Ruta completa!"
                }, color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall,
                     maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.ink2)
        }
    }
}

// MARK: - Recomendaciones sueltas ("Si no sabés qué te gusta")

data class GuidePick(val query: String, val title: String, val year: Int, val publisher: String, val why: String, val adults: Boolean = false) {
    val key get() = "$query|$year"
}

object StartGuidePicks {
    val groups = listOf(
        "Historias cerradas para tu primer cómic" to listOf(
            GuidePick("Batman: Year One", "Batman: Año Uno", 1987, "DC", "El primer año de Batman. Corto, policial y perfecto para arrancar."),
            GuidePick("All Star Superman", "All-Star Superman", 2006, "DC", "Doce números que cuentan todo lo que hace grande a Superman."),
            GuidePick("Ms. Marvel", "Ms. Marvel", 2014, "Marvel", "Kamala Khan descubre sus poderes. Divertido y fácil de seguir."),
            GuidePick("Hawkeye", "Hawkeye (Ojo de Halcón)", 2012, "Marvel", "Lo que hace un Vengador en sus días libres. Humor y un dibujo original."),
        ),
        "Terror" to listOf(
            GuidePick("Locke & Key: Welcome to Lovecraft", "Locke & Key", 2008, "IDW", "Una casa llena de llaves mágicas. Terror y aventura."),
            GuidePick("Something is Killing the Children", "Something is Killing the Children", 2019, "BOOM! Studios",
                      "Una cazadora de monstruos llega a un pueblo aterrado."),
            GuidePick("Gideon Falls", "Gideon Falls", 2018, "Image", "Un granero negro que aparece donde no debería."),
        ),
        "Ciencia ficción y fantasía" to listOf(
            GuidePick("Saga", "Saga", 2012, "Image", "Una familia escapando de una guerra entre planetas.", adults = true),
            GuidePick("Paper Girls", "Paper Girls", 2015, "Image", "Cuatro chicas de 1988 terminan viajando en el tiempo."),
            GuidePick("Bone", "Bone", 1991, "Cartoon Books", "Tres primos perdidos en un valle con dragones. Para todas las edades."),
            GuidePick("The Sandman", "The Sandman", 1989, "DC (Vertigo)", "El señor de los sueños y sus historias.", adults = true),
        ),
        "Clásicos que todos nombran" to listOf(
            GuidePick("Watchmen", "Watchmen", 1986, "DC", "Superhéroes en un mundo real y oscuro. Una historia cerrada.", adults = true),
            GuidePick("El Eternauta", "El Eternauta", 1957, "Hora Cero", "Una nevada mortal sobre Buenos Aires. El gran clásico argentino."),
            GuidePick("Maus", "Maus", 1986, "Pantheon", "La historia real del padre del autor en el Holocausto."),
        ),
    )
}

/** La ficha de Comic Vine de cada recomendación: se busca una vez y se guarda el código (preferencia `startGuide.found`). */
object GuideLookup {
    data class Found(val cvID: Int, val name: String, val cover: String?)
    private const val KEY = "startGuide.found"
    private val lock = Mutex()

    private fun all(): JSONObject = runCatching { JSONObject(Settings.prefs.getString(KEY, "{}") ?: "{}") }.getOrDefault(JSONObject())

    fun found(query: String, year: Int): Found? = all().optJSONObject("$query|$year")?.let {
        Found(it.getInt("cvID"), it.optString("name"), it.str("cover"))
    }

    private fun normalized(name: String): String {
        var text = java.text.Normalizer.normalize(name.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        if (text.startsWith("the ")) text = text.drop(4)
        return text.replace("&", "and").filter { it.isLetterOrDigit() }
    }

    /** Busca la serie en Comic Vine por nombre y año (1 consulta, de a una) y guarda su código y portada. */
    suspend fun resolve(query: String, year: Int): Found? = lock.withLock {
        found(query, year)?.let { return it }
        if (!Settings.hasComicVine) return null
        delay(400)
        val results = ComicVine.searchSeries(query)
        val target = normalized(query)
        var bestScore = 0
        var best: CVVolume? = null
        results.forEach { r ->
            val name = normalized(r.name ?: "")
            var score = if (name == target) 10 else if (name.isNotEmpty() && (target in name || name in target)) 4 else 0
            r.startYear?.toIntOrNull()?.let { start ->
                val gap = kotlin.math.abs(start - year)
                score += if (gap <= 1) 6 else if (gap <= 3) 2 else 0
            }
            score += minOf(r.countOfIssues ?: 0, 50) / 25
            if (score > bestScore) { bestScore = score; best = r }
        }
        val b = best?.takeIf { bestScore >= 8 } ?: return null
        val found = Found(b.id, b.name ?: query, b.image?.small)
        val saved = all().put("$query|$year", JSONObject().put("cvID", found.cvID).put("name", found.name).apply { found.cover?.let { put("cover", it) } })
        Settings.prefs.edit().putString(KEY, saved.toString()).apply()
        found
    }
}

@Composable
private fun PickCard(pick: GuidePick) {
    val found by produceState(GuideLookup.found(pick.query, pick.year), pick.key) {
        if (value == null) value = runCatching { GuideLookup.resolve(pick.query, pick.year) }.getOrNull()
    }
    Column(Modifier.width(138.dp).clickable { Nav.push(Route.GuideSeries(pick.query, pick.year, pick.title)) },
           verticalArrangement = Arrangement.spacedBy(3.dp)) {
        RemoteCover(found?.cover, Modifier.fillMaxWidth())
        Text(pick.title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
             maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Text("${pick.year} · ${pick.publisher}", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        Text(pick.why, color = AppColors.ink, style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (pick.adults) Text("Para adultos", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
    }
}

/** Busca la serie de una recomendación en Comic Vine (una vez) y muestra su ficha. */
@Composable
fun GuideSeriesScreen(query: String, year: Int, title: String) {
    val (state, retry) = rememberLoad("guia-serie-$query-$year") {
        if (!Settings.hasComicVine && GuideLookup.found(query, year) == null) {
            throw Exception("Para ver la ficha, cargá tu clave de Comic Vine en Perfil → Cuentas.")
        }
        GuideLookup.resolve(query, year) ?: throw Exception("No encontré su ficha en Comic Vine. Probá buscarla con el buscador de Inicio.")
    }
    when (state) {
        is Load.Done -> SeriesScreen(state.value.cvID, state.value.name)
        is Load.Loading -> Page(title) { item { LoadingRow("Buscando la serie…") } }
        is Load.Failed -> Page(title) {
            item { Text("$query ($year)", color = AppColors.ink2, modifier = Modifier.padding(vertical = 8.dp)) }
            item { ErrorNotice(state.message, retry) }
        }
    }
}

// MARK: - Pantalla de una ruta

private sealed interface WayRow {
    val key: String
    data object Header : WayRow { override val key = "header" }
    data class Next(val block: RouteBlock) : WayRow { override val key = "next" }
    data object Done : WayRow { override val key = "done" }
    /** Tus amigos en esta ruta y "Crear club de lectura" (Comunidad). */
    data object Friends : WayRow { override val key = "friends" }
    data class Era(val section: EraSection) : WayRow { override val key = "era-${section.id}" }
    data class Stop(val block: RouteBlock, val order: Int) : WayRow { override val key = "b-${block.id}" }
    /** La medalla donde termina una historia (StoryMedals.kt). */
    data class Medal(val story: RouteStory) : WayRow { override val key = "medalla-${story.id}" }
    data object End : WayRow { override val key = "end" }
    data object Footer : WayRow { override val key = "footer" }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideRouteScreen(routeID: String) {
    val route = GuideRoutesStore.route(routeID)
    if (route == null) { Page("Ruta") { item { Notice("No se pudo abrir esta ruta.") } }; return }
    val info = RouteInfo.of(routeID)
    BrowsingAs(ReadContext.route(route.id, route.title))

    // Lo recién leído aparece sin marcar hasta que la animación pasa por ahí (RouteCelebration.kt).
    var revealed by remember { mutableStateOf(emptySet<Int>()) }
    var gain by remember { mutableStateOf<RouteGain?>(null) }
    val allRead = GuideProgress.readSet()
    val read = allRead - (RouteTrip.news(route, allRead) - revealed)
    val path = GuideProgress.path(route.id)
    val parts = GuideProgress.parts(route.id)
    val start = GuideProgress.start(route.id)
    val showsWay = GuideProgress.showsWay(route.id)
    val blocks = remember(route, path, parts, start) { GuideRoutesStore.blocks(route, path, parts, start) }
    val medals = remember(route, blocks) { GuideLayout.medals(route, blocks) }
    val gaps = rememberGaps(route, path, parts)
    val sections = remember(route, blocks) { GuideLayout.sections(route, blocks) }
    val eras = remember(route, read) { GuideLayout.eraCounts(route, read) }
    val next = GuideProgress.next(route, path, read - RereadPlan.issues)
    val owned = Library.comicsByIssue

    val rows = remember(sections, next?.id, showsWay, blocks.isEmpty()) {
        buildList {
            add(WayRow.Header)
            if (next != null) add(WayRow.Next(next)) else if (blocks.isNotEmpty()) add(WayRow.Done)
            add(WayRow.Friends)
            var order = 0
            sections.forEach { s ->
                add(WayRow.Era(s))
                s.blocks.forEach { block ->
                    add(WayRow.Stop(block, order++))
                    medals[block.id]?.forEach { add(WayRow.Medal(it)) }
                }
            }
            if (showsWay) add(WayRow.End)
            add(WayRow.Footer)
        }
    }

    var settings by remember { mutableStateOf(false) }
    var terms by remember { mutableStateOf(false) }
    var eraMenu by remember { mutableStateOf(false) }
    var openMedal by remember { mutableStateOf<RouteStory?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Al volver de leer: la pantalla baja desde donde empezaste hasta donde terminaste, los números se marcan al pasar
    // y al final aparecen el confeti, los puntos y las medallas. Si te vas antes, el festejo queda para la próxima vez.
    val still = reduceMotion()
    LaunchedEffect(route.id) {
        val news = RouteTrip.news(route, allRead)
        if (news.isEmpty()) return@LaunchedEffect
        delay(350)
        if (!still) {
            // Si leíste cosas muy separadas, se recorre solo el último tramo. Si tocás la pantalla, se corta ahí.
            val stops = rows.withIndex().mapNotNull { (index, row) -> (row as? WayRow.Stop)?.let { index to it.block } }
            fun touched(block: RouteBlock) = block.indices.any { route.items[it].cvID in news }
            val last = stops.indexOfLast { touched(it.second) }
            val first = stops.indexOfFirst { touched(it.second) }
            if (last >= 0) try {
                val from = maxOf(first, last - 30)
                val tall = listState.layoutInfo.viewportSize.height
                listState.scrollToItem(stops[from].first, -tall / 3)
                delay(500)
                val count = last - from + 1
                val step = (count * 500).coerceIn(1200, 4500) / count
                for (i in from..last) {
                    val (index, block) = stops[i]
                    revealed = revealed + block.indices.map { route.items[it].cvID }
                    val info = listState.layoutInfo
                    val seen = info.visibleItemsInfo.firstOrNull { it.index == index }
                    if (seen == null) listState.animateScrollToItem(index, -tall / 3)
                    else listState.animateScrollBy(seen.offset + seen.size / 2f - (info.viewportStartOffset + info.viewportEndOffset) / 2f,
                                                   tween(step, easing = LinearEasing))
                }
                delay(250)
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }
        gain = RouteGain(route, allRead, news)
        RouteTrip.celebrated(news, route.id)
        revealed = emptySet()
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BackBar(route.title, Color.Transparent) { Nav.pop() } }
            Box {
                IconButton(onClick = { eraMenu = true }) { Icon(Icons.AutoMirrored.Filled.List, "Ir a una era", tint = AppColors.ink) }
                DropdownMenu(expanded = eraMenu, onDismissRequest = { eraMenu = false }) {
                    sections.forEach { s ->
                        DropdownMenuItem(text = { Text("${s.era.t} · ${s.era.y}") }, onClick = {
                            eraMenu = false
                            val index = rows.indexOfFirst { it is WayRow.Era && it.section.id == s.id }
                            if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                        })
                    }
                }
            }
            IconButton(onClick = { settings = true }) { Icon(Icons.Filled.Settings, "Ajustes de la ruta", tint = AppColors.ink) }
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 90.dp)) {
                items(rows, key = { it.key }) { row ->
                    when (row) {
                        WayRow.Header -> if (Appearance.modern) ModernRouteHeader(route, info, eras, GuideProgress.score(route, read),
                                                                                   "${path.label} · ${GuideLayout.startName(route, start)}")
                                         else RouteHeader(route, info, read, eras, path, start)
                        is WayRow.Next -> NextUpCard(route, info, row.block, read - RereadPlan.issues, owned)
                        WayRow.Done -> DoneCard()
                        WayRow.Friends -> Column {
                            FriendsRouteRanking(route.id, info.color)
                            CreateClubButton("route", route.id, route.title) { emptyList() }
                        }
                        is WayRow.Era -> {
                            val count = eras.getOrElse(row.section.id) { EraCount() }
                            // Tocar la era abre su pantalla (avance, medalla, empezar desde acá y todas sus paradas).
                            val openEra = { Nav.push(Route.GuideEra(route.id, row.section.id)) }
                            if (showsWay) EraFlag(row.section.era, count, info.color, openEra) else EraHeader(row.section.era, count, openEra)
                        }
                        is WayRow.Stop -> {
                            // La primera vez que aparece un Prelude, Core, tie-in… se explica con dibujos.
                            if (row.block.place != null) ExplainTermsOnce { terms = true }
                            val readCount = GuideLayout.readCount(route, row.block, read)
                            val points = GuideLayout.pointsLeft(route, row.block, read)
                            val before = gaps[route.items[row.block.id].cvID]?.notice(read)
                            if (showsWay) WayStop(route, info, row.block, path, row.order % 2 == 0, readCount, owned, row.block.id == next?.id, points, before)
                            else BlockRow(route, info, row.block, path, readCount, row.block.indices.count { owned[route.items[it].cvID] != null },
                                          row.block.id == next?.id, points, before)
                        }
                        is WayRow.Medal -> StoryMedalStop(row.story, read, info.color, showsWay) { openMedal = row.story }
                        WayRow.End -> WayEnd()
                        WayRow.Footer -> Text("Orden: ${route.source}. Tapas: Comic Vine; pertenecen a sus editoriales.", color = AppColors.ink2,
                                              style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 18.dp))
                    }
                }
            }
            // "Ir a donde estoy": la parada que te toca.
            if (next != null) {
                Surface(onClick = {
                    val index = rows.indexOfFirst { it is WayRow.Stop && it.block.id == next.id }
                    if (index >= 0) scope.launch { listState.animateScrollToItem(maxOf(index - 1, 0)) }
                }, color = info.color, shape = RoundedCornerShape(50), shadowElevation = 6.dp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Icon(Icons.Filled.MyLocation, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ir a donde estoy", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
        gain?.let { RouteGainOverlay(it, info.color) { gain = null } }
    }
    openMedal?.let { StoryMedalSheet(it, route) { openMedal = null } }
    if (settings) RouteSettingsSheet(route) { settings = false }
    if (terms) StoryTermsSheet { terms = false }
}

@Composable
private fun RouteHeader(route: RouteData, info: RouteInfo, read: Set<Int>, eras: List<EraCount>, path: RoutePath, start: Int) {
    val score = GuideProgress.score(route, read)
    val essentialRead = eras.sumOf { it.read }
    val essentialTotal = eras.sumOf { it.total }
    Column(Modifier.padding(top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$essentialRead", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineMedium)
            Text(" de $essentialTotal esenciales", color = AppColors.ink2, fontWeight = FontWeight.SemiBold,
                 style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(bottom = 4.dp))
            Icon(Icons.Filled.MilitaryTech, null, tint = Yellow, modifier = Modifier.size(18.dp).padding(bottom = 2.dp))
            Text("${score.medals + score.stories}/${score.eras + score.storyTotal}", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
                 modifier = Modifier.padding(start = 2.dp, end = 10.dp, bottom = 4.dp))
            Text("${score.points} pts", color = AppColors.accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodySmall,
                 modifier = Modifier.padding(bottom = 4.dp))
        }
        ProgressLine(essentialRead.toFloat() / maxOf(essentialTotal, 1), info.color)
        Text("${path.label} · ${GuideLayout.startName(route, start)}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DoneCard() {
    Surface(color = AppColors.card, shape = RoundedCornerShape(14.dp), border = BorderStroke(2.dp, Yellow),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
            Icon(Icons.Filled.EmojiEvents, null, tint = Yellow, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text("¡Terminaste este camino!", color = AppColors.ink, fontWeight = FontWeight.Bold)
                Text("Probá \"Todo\" en los ajustes de la ruta para sumar los extras (valen el doble).", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** "Seguí por acá": la próxima parada para leer. */
@Composable
private fun NextUpCard(route: RouteData, info: RouteInfo, block: RouteBlock, read: Set<Int>, owned: Map<Int, LocalComic>) {
    val unread = block.indices.filter { route.items[it].cvID !in read }
    val firstIndex = unread.firstOrNull() ?: block.indices[0]
    val item = route.items[firstIndex]
    val mine = owned[item.cvID]
    LaunchedEffect(item.cvID) { GuideCovers.want(item.cvID) }
    Surface(color = AppColors.card, shape = RoundedCornerShape(14.dp), border = BorderStroke(2.dp, Yellow), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
            RemoteCover(GuideCovers.url(item.cvID), Modifier.width(78.dp).clickable {
                Nav.push(Route.GuideBlock(route.id, route.items[block.id].cvID, GuideProgress.path(route.id).raw))
            }, gray = mine == null)
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("SEGUÍ POR ACÁ", color = info.color, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelMedium)
                Text("${block.series.label} ${block.numbersText}", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
                     style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (unread.size < block.count) Text("Te faltan ${unread.size} de ${block.count}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    RouteReadPill(route, item, mine != null, info.color, big = true)
                }
            }
        }
    }
}

/** Rutas de Marvel (en las de DC, Leer siempre abre tus archivos). */
val marvelRoutes = setOf("avengers", "xmen", "spiderman", "marvel")

/**
 * Leer un número de la ruta: tu archivo o Marvel Comics, según Configuración → Rutas → Botón Leer.
 * Manteniendo apretado se elige la otra opción. Grande (`big`) en "Seguí por acá", con "Descargar" si no lo tenés.
 * `inRoute` falso: es de los que la ruta se saltea (al terminarlo, sigue su serie).
 */
@Composable
private fun RouteReadPill(route: RouteData, item: RouteItem, owned: Boolean, color: Color, big: Boolean = false, inRoute: Boolean = true) {
    val scope = rememberCoroutineScope()
    var opening by remember(item.cvID) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val canMarvel = Settings.marvelEnabled && route.id in marvelRoutes
    val useMarvel = canMarvel && Settings.routesReadMarvel
    if (!owned && !useMarvel && !big) return
    val name = route.series.getOrNull(item.series)?.name ?: ""

    // Abre el número en Marvel Comics (si todavía no se sabe cuál es, lo busca solo).
    fun openMarvel() {
        if (opening) return
        opening = true
        scope.launch {
            val fallback = MarvelQuery(name, item.number, null, GuideCovers.url(item.cvID))
            val query = MarvelReading.entries[item.cvID]?.query ?: MarvelNext.exact(item.cvID, fallback)?.query ?: fallback
            Nav.marvel = MarvelOpen(item.cvID, query, if (inRoute) ReadContext.route(route.id, route.title) else null)
            opening = false
        }
    }

    Box {
        val read = if (big) "Leer #${item.number}" else "Leer"
        Pill(if (opening) "Abriendo…" else if (useMarvel || owned) read else "Descargar", color, Color.White,
             onLongClick = if (if (useMarvel) owned else canMarvel) ({ menu = true }) else null) {
            when {
                useMarvel -> openMarvel()
                owned -> Nav.readIssue(item.cvID)
                else -> Nav.push(Route.FindInSources(name, item.number))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(if (useMarvel) "Leer mi archivo" else "Leer en Marvel Comics") }, onClick = {
                menu = false
                if (useMarvel) Nav.readIssue(item.cvID) else openMarvel()
            })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pill(text: String, background: Color, content: Color, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Surface(color = background, shape = RoundedCornerShape(50),
            modifier = Modifier.clip(RoundedCornerShape(50)).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Text(text, color = content, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
             modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
    }
}

@Composable
private fun EraHeader(era: RouteEra, count: EraCount, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
        .clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(top = 6.dp, bottom = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(era.t, color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
            Text(era.y, color = AppColors.ink2, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelSmall)
        }
        if (count.complete) {
            Icon(Icons.Filled.MilitaryTech, null, tint = Yellow, modifier = Modifier.size(18.dp))
            Text("Medalla", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        } else if (count.total > 0) {
            Text("${count.read}/${count.total}", color = AppColors.ink2, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Abrir la era", tint = AppColors.ink2.copy(alpha = 0.6f))
    }
}

@Composable
private fun ReadCircle(readCount: Int, total: Int, color: Color) {
    val line = AppColors.line
    Box(Modifier.size(44.dp).semantics { contentDescription = if (readCount >= total && total > 0) "Leído" else "Leíste $readCount de $total" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(28.dp)) {
            val stroke = 3.dp.toPx()
            if (readCount >= total && total > 0) {
                drawCircle(color)
            } else {
                drawCircle(line, style = Stroke(stroke))
                if (readCount > 0) drawArc(color, -90f, 360f * readCount / maxOf(total, 1), false, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        if (readCount >= total && total > 0) Icon(Icons.Filled.Check, "Leído", tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun BlockRow(route: RouteData, info: RouteInfo, block: RouteBlock, path: RoutePath, readCount: Int, ownedCount: Int,
                     isNext: Boolean, points: Int, before: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
        .background(if (isNext) Yellow.copy(alpha = 0.14f) else Color.Transparent, RoundedCornerShape(10.dp))) {
        ReadCircle(readCount, block.count, info.color)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)
            .clickable { Nav.push(Route.GuideBlock(route.id, route.items[block.id].cvID, path.raw)) }.padding(vertical = 10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(block.series.label, color = if (block.isExtra) AppColors.ink2 else AppColors.ink, fontWeight = FontWeight.SemiBold,
                     maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (block.isExtra && block.place == null && !block.isAdded) "${block.numbersText} · extra" else block.numbersText, color = AppColors.ink2,
                         style = MaterialTheme.typography.bodySmall)
                    if (block.isEvent) Icon(Icons.Filled.Bolt, "Evento", tint = EventOrange, modifier = Modifier.size(16.dp))
                }
                block.place?.let { StoryRoleBadge(it.role, Modifier.padding(top = 3.dp)) }
                if (block.isAdded) AddedBadge(Modifier.padding(top = 3.dp))
                if (before != null) GapChip(before, Modifier.padding(top = 3.dp)) { Nav.push(Route.GuideBlock(route.id, route.items[block.id].cvID, path.raw)) }
            }
            if (ownedCount > 0) {
                Icon(Icons.Filled.LibraryBooks, null, tint = AppColors.accent, modifier = Modifier.size(14.dp))
                Text(if (ownedCount == block.count) " Los tenés" else " $ownedCount/${block.count}", color = AppColors.accent,
                     fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
            }
            // Los puntos que sumarías leyendo lo que falta.
            if (points > 0) PointsChip(points, Modifier.padding(start = 8.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.ink2.copy(alpha = 0.6f))
        }
    }
}

/** El cartel de cada era en el camino. */
@Composable
private fun EraFlag(era: RouteEra, count: EraCount, color: Color, onClick: () -> Unit) {
    val line = AppColors.line
    Box(Modifier.fillMaxWidth().height(86.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawLine(line, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 4.dp.toPx(), StrokeCap.Round,
                     PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 9.dp.toPx())))
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(color).clickable(onClick = onClick)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
            if (count.complete) { Icon(Icons.Filled.MilitaryTech, null, tint = Yellow); Spacer(Modifier.width(8.dp)) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(era.t, color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Text(if (count.total > 0) "${era.y} · ${count.read}/${count.total}" else era.y, color = Color.White.copy(alpha = 0.85f),
                     fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelSmall)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Abrir la era", tint = Color.White.copy(alpha = 0.85f))
        }
    }
}

/** Una parada del camino en zigzag: la tapa del primer número a un lado y el nombre del otro. */
@Composable
private fun WayStop(route: RouteData, info: RouteInfo, block: RouteBlock, path: RoutePath, left: Boolean, readCount: Int,
                    owned: Map<Int, LocalComic>, isNext: Boolean, points: Int, before: String? = null) {
    val done = readCount >= block.count
    val coverWidth = if (block.isExtra) 62.dp else 86.dp
    // Cada etiqueta de más necesita su lugar.
    val height = (if (block.isExtra) (if (block.place == null) 128.dp else 150.dp) else 176.dp) +
        (if (block.isAdded) 22.dp else 0.dp) + (if (before == null) 0.dp else if (block.isExtra) 26.dp else 14.dp)
    val firstID = route.items[block.indices[0]].cvID
    val mineCount = block.indices.count { owned[route.items[it].cvID] != null }
    val line = AppColors.line
    LaunchedEffect(firstID) { GuideCovers.want(firstID) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
        val width = maxWidth
        val nodeX = if (left) width * 0.27f else width * 0.73f
        Canvas(Modifier.fillMaxSize()) {
            val nx = nodeX.toPx()
            val p = Path().apply {
                moveTo(size.width / 2, 0f)
                quadraticTo(nx, 0f, nx, size.height / 2)
                quadraticTo(nx, size.height, size.width / 2, size.height)
            }
            drawPath(p, if (readCount > 0) info.color else line, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round,
                     pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 9.dp.toPx()))))
        }
        // La tapa (a color solo si la tenés).
        Box(Modifier.offset(x = nodeX - coverWidth / 2, y = (height - coverWidth * 1.5f) / 2).width(coverWidth)) {
            RemoteCover(GuideCovers.url(firstID), Modifier.fillMaxWidth()
                .border(if (isNext) 3.dp else 0.dp, if (isNext) Yellow else Color.Transparent, RoundedCornerShape(6.dp))
                .clickable { Nav.push(Route.GuideBlock(route.id, route.items[block.id].cvID, path.raw)) }, gray = owned[firstID] == null)
            if (done) {
                Box(Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 8.dp).size(26.dp).clip(CircleShape).background(info.color),
                    contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
            } else if (readCount > 0) {
                Text("$readCount/${block.count}", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelSmall,
                     modifier = Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 6.dp).clip(RoundedCornerShape(50))
                         .background(info.color).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            if (isNext) {
                Text("SEGUÍ ACÁ", color = Color.Black, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                     softWrap = false,
                     modifier = Modifier.align(Alignment.TopCenter).offset(y = (-12).dp).wrapContentWidth(unbounded = true)
                         .clip(RoundedCornerShape(50)).background(Yellow)
                         .padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        // El nombre, del otro lado.
        Column(Modifier.align(if (left) Alignment.CenterEnd else Alignment.CenterStart).width(width * 0.46f),
               horizontalAlignment = if (left) Alignment.Start else Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(block.series.label, color = if (block.isExtra) AppColors.ink2 else AppColors.ink, fontWeight = FontWeight.ExtraBold,
                 style = if (block.isExtra) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                 maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = if (left) TextAlign.Start else TextAlign.End)
            if (mineCount > 0) {
                Text(if (mineCount == block.count) "Los tenés" else "Tenés $mineCount/${block.count}", color = AppColors.accent,
                     fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (block.isEvent) Icon(Icons.Filled.Bolt, "Evento", tint = EventOrange, modifier = Modifier.size(14.dp))
                Text(if (block.isExtra && block.place == null && !block.isAdded) "${block.numbersText} · extra" else block.numbersText, color = AppColors.ink2,
                     style = MaterialTheme.typography.labelSmall)
            }
            block.place?.let { StoryRoleBadge(it.role) }
            if (block.isAdded) AddedBadge()
            if (before != null) GapChip(before) { Nav.push(Route.GuideBlock(route.id, route.items[block.id].cvID, path.raw)) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, if (done) "Leído" else "Sin leer",
                     tint = if (done) info.color else AppColors.ink2, modifier = Modifier.size(30.dp).padding(2.dp))
                // Lo que sumarías leyendo lo que te falta de esta parada.
                if (points > 0) PointsChip(points)
            }
        }
    }
}

@Composable
private fun WayEnd() {
    val line = AppColors.line
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.width(4.dp).height(30.dp)) {
            drawLine(line, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 4.dp.toPx(), StrokeCap.Round,
                     PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 9.dp.toPx())))
        }
        Icon(Icons.Filled.EmojiEvents, null, tint = Yellow, modifier = Modifier.size(44.dp))
        Text("+${GuideProgress.POINTS_ROUTE} al terminar lo esencial", color = AppColors.ink2, fontWeight = FontWeight.Bold,
             style = MaterialTheme.typography.labelMedium)
    }
}

// MARK: - Ajustes de la ruta (ruedita)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RouteSettingsSheet(route: RouteData, onDismiss: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var askSave by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val path = GuideProgress.path(route.id)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = picking),
                     containerColor = AppColors.paper) {
        if (picking) {
            StartPickerList(route) { picking = false }
            return@ModalBottomSheet
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 32.dp),
               verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ajustes de la ruta", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
            SectionTitle("Camino")
            ChoiceChips(RoutePath.entries, path, { it.label }) { GuideProgress.setPath(it, route.id) }
            Text(path.explanation, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            if (path == RoutePath.CUSTOM) {
                val parts = GuideProgress.parts(route.id)
                SectionTitle("Qué aparece")
                RoutePart.entries.forEach { part ->
                    // Siempre queda al menos una prendida.
                    val locked = parts == setOf(part)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                        .toggleable(part in parts, enabled = !locked, role = Role.Switch) { GuideProgress.setPart(part, it, route.id) }) {
                        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (part.role != null) StoryRoleBadge(part.role)
                            else Text(part.label, color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text(part.meaning, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(part in parts, onCheckedChange = null, enabled = !locked,
                               colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent, checkedThumbColor = AppColors.onAccent))
                    }
                }
                Text("Lo que prendas aparece en la ruta y cuenta para \"Seguí por acá\" y \"Siguiente número\". Solo cambia esta ruta.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            SectionTitle("Cómo verlo")
            ChoiceChips(listOf(true, false), GuideProgress.showsWay(route.id), { if (it) "Camino" else "Bloques" }) { GuideProgress.setShowsWay(it, route.id) }
            SectionTitle("Punto de partida")
            SettingsRow(Icons.Filled.Flag, "Empezar desde", GuideLayout.startName(route, GuideProgress.start(route.id))) { picking = true }
            Text("Lo que viene antes queda fuera del camino (si ya lo leíste, igual suma puntos).", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Guardar este camino en Mis listas") { askSave = true }
            notice?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodySmall) }
            Text("Crea una lista en Biblioteca → Mis listas con los números de este camino, desde tu punto de partida.", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall)
        }
    }
    if (askSave) {
        AlertDialog(
            onDismissRequest = { askSave = false },
            title = { Text("¿Guardar este camino en Mis listas?") },
            confirmButton = { TextButton(onClick = { askSave = false; notice = saveList(route) }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { askSave = false }) { Text("Cancelar") } },
        )
    }
}

private fun saveList(route: RouteData): String {
    val path = GuideProgress.path(route.id)
    val items = GuideRoutesStore.blocks(route, path, GuideProgress.parts(route.id), GuideProgress.start(route.id)).flatMap { block ->
        block.indices.map { index ->
            val item = route.items[index]
            val name = route.series[item.series].name
            ListItem.comicVine(item.cvID, CVText.issueTitle(name, item.number), name, item.number, null, GuideCovers.url(item.cvID))
        }
    }
    if (items.isEmpty()) return "Este camino no tiene números para guardar."
    val list = CustomListStore.create("${route.title} · ${path.label}", items, "Guía Por dónde empezar (CBRO)")
    return "Listo: \"${list.name}\" (${list.items.size} números) está en Biblioteca → Mis listas."
}

/** Puntos de partida: el principio, el comienzo de cada era, los "Empezá por acá" y los eventos. */
@Composable
private fun StartPickerList(route: RouteData, onDone: () -> Unit) {
    val current = GuideProgress.start(route.id)
    // Varias opciones pueden empezar en el mismo número: la tilde va solo en la primera.
    val chosen = remember(route.id, current) {
        if (current == 0) "principio" else {
            val keys = mutableListOf<Pair<String, Int>>()
            route.stages.forEachIndexed { k, era ->
                keys += "era-$k" to era.i
                val end = route.stages.getOrNull(k + 1)?.i ?: route.items.size
                route.marks.forEachIndexed { j, m -> if (m.i >= era.i && m.i < end) keys += "marca-$j" to m.i }
            }
            keys.firstOrNull { it.second == current }?.first
        }
    }
    @Composable
    fun Option(index: Int, title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, key: String) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
            .clickable { GuideProgress.setStart(index, route.id); onDone() }.padding(vertical = 11.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, color = AppColors.ink, modifier = Modifier.weight(1f))
            if (key == chosen) Icon(Icons.Filled.Check, "Elegido", tint = AppColors.accent)
        }
    }
    val ink2 = AppColors.ink2
    val accent = AppColors.accent
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(0.9f), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("¿Por dónde empezás?", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge,
                     modifier = Modifier.weight(1f))
                TextButton(onClick = onDone) { Text("Volver") }
            }
            Option(0, "Desde el principio", Icons.Filled.SportsScore, ink2, "principio")
            Text("¿Ya venís leyendo algo? Abrí esa parada en la ruta y tocá \"Empezar la ruta desde acá\".", color = ink2,
                 style = MaterialTheme.typography.bodySmall)
        }
        route.stages.forEachIndexed { index, era ->
            val end = route.stages.getOrNull(index + 1)?.i ?: route.items.size
            val marks = route.marks.withIndex().filter { it.value.i >= era.i && it.value.i < end }
            item(key = "era-$index") {
                SectionTitle("${era.t} · ${era.y}")
                Option(era.i, "Comienzo de ${era.t}", Icons.Filled.Flag, ink2, "era-$index")
                marks.forEach { (j, mark) ->
                    if (mark.isStart) Option(mark.i, mark.t, Icons.Filled.Star, accent, "marca-$j")
                    else Option(mark.i, "Evento: ${mark.t}", Icons.Filled.Bolt, EventOrange, "marca-$j")
                }
            }
        }
    }
}

/** Lo que la ruta se saltea antes de cada parada (RouteGaps.kt). */
@Composable
private fun rememberGaps(route: RouteData, path: RoutePath, parts: Set<RoutePart>): Map<Int, RouteGap> =
    remember(route, path, parts, SeriesNumbers.version) {
        RouteGaps.find(route, GuideRoutesStore.blocks(route, path, parts), SeriesNumbers::issues)
    }

// MARK: - Una era

/** Pantalla de una era de la ruta: avance de lo esencial, medalla, empezar desde acá y todas sus paradas. */
@Composable
fun GuideEraScreen(routeID: String, eraIndex: Int) {
    val route = GuideRoutesStore.route(routeID)
    val era = route?.stages?.getOrNull(eraIndex)
    if (route == null || era == null) { Page("Era") { item { Notice("No se encontró esta era.") } }; return }
    BrowsingAs(ReadContext.route(route.id, route.title))
    val info = RouteInfo.of(routeID)
    val read = GuideProgress.readSet()
    val path = GuideProgress.path(route.id)
    val end = route.stages.getOrNull(eraIndex + 1)?.i ?: route.items.size
    val parts = GuideProgress.parts(route.id)
    val blocks = remember(route, path, parts, era.i) { GuideRoutesStore.blocks(route, path, parts, era.i).filter { it.id < end } }
    val count = remember(route, read) { GuideLayout.eraCounts(route, read) }.getOrElse(eraIndex) { EraCount() }
    val next = GuideProgress.next(route, path, read - RereadPlan.issues)
    val owned = Library.comicsByIssue
    val gaps = rememberGaps(route, path, parts)
    val starts = GuideProgress.start(routeID) == era.i
    Page(era.t) {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(era.t, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                Text("${route.title} · ${era.y}", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                if (count.total > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (count.complete) {
                            Icon(Icons.Filled.MilitaryTech, null, tint = Yellow, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(if (count.complete) "¡Medalla! Leíste todo lo esencial (${count.total})"
                             else "Lo esencial: leíste ${count.read} de ${count.total}",
                             color = info.color, fontWeight = FontWeight.Bold)
                    }
                    ProgressLine(count.read.toFloat() / count.total, info.color)
                    if (!count.complete) {
                        Text("Completá lo esencial de esta era para ganar su medalla (+${GuideProgress.POINTS_ERA} puntos).",
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                }
                SecondaryButton(if (starts) "Tu ruta empieza en esta era" else "Empezar la ruta desde esta era", Icons.Filled.SportsScore) {
                    if (!starts) GuideProgress.setStart(era.i, routeID)
                }
            }
        }
        item { SectionTitle(if (blocks.size == 1) "1 parada" else "${blocks.size} paradas") }
        items(blocks, key = { it.id }) { block ->
            BlockRow(route, info, block, path, GuideLayout.readCount(route, block, read),
                     block.indices.count { owned[route.items[it].cvID] != null }, block.id == next?.id,
                     GuideLayout.pointsLeft(route, block, read), gaps[route.items[block.id].cvID]?.notice(read))
        }
    }
}

// MARK: - Detalle de una parada

@Composable
fun GuideBlockScreen(routeID: String, issueID: Int, pathRaw: String) {
    val route = GuideRoutesStore.route(routeID)
    val block = route?.let { r ->
        GuideRoutesStore.positions(r)[issueID]?.let { GuideRoutesStore.blocks(r, RoutePath.of(pathRaw), GuideProgress.parts(routeID), it).firstOrNull() }
    }
    if (route == null || block == null) { Page("Parada") { item { Notice("No se encontró esta parada.") } }; return }
    BrowsingAs(ReadContext.route(route.id, route.title))
    val info = RouteInfo.of(routeID)
    val read = GuideProgress.readSet()
    val readCount = GuideLayout.readCount(route, block, read)
    val era = GuideRoutesStore.era(route, block.id)
    val isStart = route.marks.any { it.isStart && it.i in block.indices }
    val starts = GuideProgress.start(routeID) == block.id
    var terms by remember { mutableStateOf(false) }
    if (block.place != null) ExplainTermsOnce { terms = true }
    if (terms) StoryTermsSheet { terms = false }
    val gap = rememberGaps(route, RoutePath.of(pathRaw), GuideProgress.parts(routeID))[route.items[block.id].cvID]
    // Lo que acabás de sumar desde acá (para deshacer).
    var justAdded by remember { mutableStateOf(emptyList<SeriesIssue>()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    // Al sumar, los números salteados se van de la lista: se muestra la confirmación, que queda más arriba.
    LaunchedEffect(justAdded) { if (justAdded.isNotEmpty()) list.animateScrollToItem(if (block.isAdded) 2 else 1) }
    Page(block.series.name, list) {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${block.series.label} ${block.numbersText}", color = AppColors.ink, fontWeight = FontWeight.Black,
                     style = MaterialTheme.typography.titleLarge)
                era?.let { Text("${route.title} · ${it.t} (${it.y})", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isStart) Badge("★ Empezá por acá", AppColors.accent)
                    if (block.isEvent) Badge("⚡ Evento", EventOrange)
                    if (block.isAdded) AddedBadge()
                    if (block.isExtra) Badge("Vale ×2", Color(0xFF0097A7))
                }
                Text(if (block.isExtra) "Lectura extra (opcional): cada número vale ${GuideProgress.POINTS_EXTRA} puntos."
                     else "Cada número vale ${GuideProgress.POINTS_ISSUE} puntos.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                Text("Leíste $readCount de ${block.count}", color = info.color, fontWeight = FontWeight.Bold)
                SecondaryButton(if (starts) "Tu ruta empieza acá" else "Empezar la ruta desde acá", Icons.Filled.SportsScore) {
                    if (!starts) GuideProgress.setStart(block.id, routeID)
                }
                Text("Los números se marcan solos al terminarlos en el lector o al ponerlos como Leído en su ficha. Para desmarcar uno: Perfil → ⚙︎ → Leídos en las rutas.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (block.isAdded) item {
            AddedStopCard {
                val ids = block.indices.map { route.items[it].cvID }.toSet()
                Nav.pop()
                RouteAdditions.remove(ids, routeID)
            }
        }
        if (justAdded.isNotEmpty()) item {
            JustAddedCard(RouteGaps.text(justAdded)) {
                RouteAdditions.remove(justAdded.map { it.cvID }.toSet(), routeID)
                justAdded = emptyList()
            }
        }
        fun gaps() {
            if (gap != null) gapSection(route, block, gap, read, SeriesNumbers.volumeID(block.series), searching, searchError,
                row = { GuideIssueRow(route, it, read, info.color, inRoute = false) },
                onAdd = { issues ->
                    val added = RouteGaps.place(issues, route.items[block.id], route, GuideProgress.start(routeID), RouteAdditions.of(routeID))
                    RouteAdditions.add(added, routeID)
                    GuideProgress.addedBefore(added.map { it.before }.toSet(), routeID)
                    justAdded = issues
                },
                onSearch = {
                    if (!Settings.hasComicVine) searchError = "Falta tu clave de Comic Vine: Perfil → Configuración → Cuentas."
                    else {
                        searching = true
                        searchError = null
                        scope.launch {
                            try { SeriesNumbers.search(block.series, route.items[block.id].cvID) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { searchError = CVText.message(e) }
                            finally { searching = false }
                        }
                    }
                })
        }
        if (gap?.near?.isNotEmpty() == true) gaps()
        block.place?.let { place ->
            item { SectionTitle("En la historia") }
            item { StoryPlaceCard(place) { terms = true } }
        }
        item { SectionTitle(if (gap?.near?.isNotEmpty() == true) "En la ruta" else "Números") }
        items(block.indices, key = { route.items[it].cvID }) { index -> GuideIssueRow(route, route.items[index], read, info.color) }
        // Si no se sabe cuáles son los anteriores, el botón para buscarlos va al final.
        if (gap?.near?.isEmpty() == true) gaps()
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(text, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
         modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
private fun GuideIssueRow(route: RouteData, item: RouteItem, read: Set<Int>, color: Color, inRoute: Boolean = true) {
    val name = route.series[item.series].name
    val done = item.cvID in read
    val mine = Library.byIssue(item.cvID) ?: Library.collectedIssues[item.cvID] // suelto o dentro de un TPB
    LaunchedEffect(item.cvID) { GuideCovers.want(item.cvID) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Icon(if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, if (done) "Leído" else "Sin leer",
             tint = if (done) color else AppColors.ink2,
             modifier = Modifier.size(40.dp).padding(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)
            .clickable { Nav.push(Route.Issue(item.cvID, CVText.issueTitle(name, item.number))) }) {
            RemoteCover(GuideCovers.url(item.cvID), Modifier.width(44.dp), gray = mine == null)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text("${route.series[item.series].label} #${item.number}", color = AppColors.ink, fontWeight = FontWeight.SemiBold,
                     style = MaterialTheme.typography.bodyMedium)
                if (item.isEvent) Text("⚡ Evento", color = EventOrange, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                Text(if (mine == null) "No lo tenés" else if (mine.cvIssueID != item.cvID) "En TPB: ${mine.displayTitle}" else "En tu Biblioteca", color = if (mine == null) AppColors.ink2 else AppColors.accent,
                     style = MaterialTheme.typography.labelSmall)
                // Los que la ruta se saltea suman puntos recién cuando los sumás.
                if (!done && inRoute) PointsChip(GuideLayout.points(item), Modifier.padding(top = 3.dp))
            }
        }
        RouteReadPill(route, item, mine != null, color, inRoute = inRoute)
    }
}
