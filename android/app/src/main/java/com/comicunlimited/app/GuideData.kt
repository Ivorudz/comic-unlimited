package com.comicunlimited.app

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Hexagon
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShieldMoon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Datos de las rutas de lectura (como GuideData.swift en el iPhone):
// el orden de cada ruta (de CBRO, vía CBL-ReadingLists) viene dentro de la app en assets/ruta-*.json.
// items = [código de Comic Vine, serie, número, tipo]: tipo 1 = serie principal, 2 = centro de un evento, 0 = extra.

data class RouteSeries(val name: String, val volume: Int) {
    val label get() = if (volume > 0) "$name ($volume)" else name
}

data class RouteItem(
    val cvID: Int, val series: Int, val number: String, val kind: Int,
    /** La sumaste vos (RouteGaps.kt); `isInserted` = la ruta no la traía (si no, estaba y tu camino no la mostraba). */
    val isAdded: Boolean = false, val isInserted: Boolean = false,
) {
    val isExtra get() = kind == 0
    val isEvent get() = kind == 2
}

data class RouteEra(val t: String, val y: String, val i: Int)
data class RouteMark(val i: Int, val t: String, val k: String) { val isStart get() = k == "s" }

class RouteData(
    val id: String, val title: String, val source: String, val series: List<RouteSeries>,
    val items: List<RouteItem>, val stages: List<RouteEra>, val marks: List<RouteMark>,
    /** Cambia cada vez que sumás o sacás números ([RouteAdditions]). */
    val version: Int = 0,
) {
    /** Cuántos números esenciales tiene (sin los extras). */
    val essentialCount by lazy { items.count { !it.isExtra } }
}

/** Nombre, color y dibujo de cada ruta. El orden importa: el contexto de lectura guarda la posición. */
data class RouteInfo(val id: String, val subtitle: String, val icon: ImageVector, val color: Color) {
    companion object {
        val all = listOf(
            RouteInfo("avengers", "Marvel · los Vengadores", Icons.Filled.Shield, Color(0xFF2F6FDB)),
            RouteInfo("xmen", "Marvel · los mutantes", Icons.Filled.Hexagon, Color(0xFFE0A100)),
            RouteInfo("spiderman", "Marvel · el Hombre Araña", Icons.Filled.Bolt, Color(0xFFD62828)),
            RouteInfo("batman", "DC · el Caballero Oscuro", Icons.Filled.DarkMode, Color(0xFF4B5160)),
            RouteInfo("justiceleague", "DC · la Liga de la Justicia", Icons.Filled.ShieldMoon, Color(0xFF0A8F5A)),
            RouteInfo("marvel", "Marvel · todo el universo en un solo orden", Icons.Filled.AutoAwesomeMotion, Color(0xFF8E24AA)),
        )
        fun of(id: String) = all.firstOrNull { it.id == id } ?: all[0]
    }
}

/** Los caminos de cada ruta: tres ya armados y uno a tu gusto. */
enum class RoutePath(val raw: String, val label: String, val explanation: String) {
    ESSENTIAL("essential", "La historia", "Lo que hace falta para seguir la historia: las series principales, el centro de cada evento y los cierres."),
    WITH_EXTRAS("withExtras", "Completa", "Suma lo que la completa (Prelude y tie-ins) y saltea los Red skies. En lo que todavía no está clasificado, los demás cruces aparecen como extras opcionales."),
    EVERYTHING("everything", "Todo", "Todos los números, también los Red skies, cada uno en su lugar (los extras valen el doble)."),
    CUSTOM("custom", "Personalizado", "Elegís vos qué aparece.");

    companion object {
        /** Los tres que ya vienen armados. */
        val ready = listOf(ESSENTIAL, WITH_EXTRAS, EVERYTHING)
        fun of(raw: String?) = entries.firstOrNull { it.raw == raw } ?: ESSENTIAL
    }
}

/** Lo que se prende o se apaga en el camino Personalizado. */
enum class RoutePart(val raw: String, val role: StoryRole?, val label: String, val meaning: String) {
    MAIN("main", null, "Series principales", "Los números de las series de la ruta que van entre una historia y otra."),
    PRELUDE(StoryRole.PRELUDE),
    CORE(StoryRole.CORE),
    ESSENTIAL(StoryRole.ESSENTIAL),
    COMPLEMENTARY(StoryRole.COMPLEMENTARY),
    REDSKIES(StoryRole.REDSKIES),
    EPILOGUE(StoryRole.EPILOGUE),
    OTHERS("others", null, "Otros extras", "Cruces y series secundarias que todavía no están clasificados.");

    constructor(role: StoryRole) : this(role.raw, role, role.label, role.meaning)

    companion object {
        /** Con lo que arranca: lo mismo que Completa, sin los extras sin clasificar. */
        val initial = setOf(MAIN, PRELUDE, CORE, ESSENTIAL, COMPLEMENTARY, EPILOGUE)

        /** Qué parte es un número. */
        fun of(item: RouteItem): RoutePart {
            val role = RouteStories.place(item.cvID)?.role ?: return if (item.isExtra) OTHERS else MAIN
            return entries.first { it.role == role }
        }
    }
}

/** Una parada: números seguidos de la misma serie. `id` = posición del primero en la ruta. */
data class RouteBlock(
    val id: Int, val series: RouteSeries, val indices: List<Int>, val isExtra: Boolean, val isEvent: Boolean,
    val first: String, val last: String,
    /** Su papel en la historia, si ese tramo ya está clasificado. */
    val place: StoryPlace? = null,
    /** Lo sumaste vos. */
    val isAdded: Boolean = false,
) {
    val numbersText get() = if (first == last) "#$first" else "#$first–$last"
    val count get() = indices.size
}

object GuideRoutesStore {
    private val cache = HashMap<String, RouteData>()
    private val merged = HashMap<String, Pair<Long, RouteData>>()
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
        RouteStories.init(context)
        // Se leen en segundo plano al abrir la app (Todo Marvel tiene más de 20.000 números).
        AppFiles.scope.launch(Dispatchers.IO) { RouteInfo.all.forEach { baseRoute(it.id) } }
    }

    private val added = java.util.concurrent.ConcurrentHashMap<String, Pair<String, RouteAdditions.Merged>>()

    /** La ruta con lo de Metron y lo que sumaste vos, cada número en su lugar. */
    fun route(id: String): RouteData? = withAdditions(id)?.route ?: plainRoute(id)

    /** Lo mismo, con las posiciones de antes y después de sumar (null si no sumaste nada). */
    fun withAdditions(id: String): RouteAdditions.Merged? {
        val mine = RouteAdditions.of(id).ifEmpty { return null }
        val plain = plainRoute(id) ?: return null
        val version = RouteAdditions.version + 1
        val stamp = "$version|${plain.items.size}|${plain.items.lastOrNull()?.cvID}"
        added[id]?.let { if (it.first == stamp) return it.second }
        return RouteAdditions.merge(plain, mine, version).also { added[id] = stamp to it }
    }

    /** La ruta con lo que sigue después de CBRO según Metron. */
    fun plainRoute(id: String): RouteData? {
        val base = baseRoute(id) ?: return null
        val extra = RouteContinuation.saved[id]
        if (extra == null || extra.items.isEmpty()) return base
        merged[id]?.let { if (it.first == extra.checked) return it.second }
        val data = RouteContinuation.merge(base, extra)
        merged[id] = extra.checked to data
        return data
    }

    @Synchronized
    fun baseRoute(id: String): RouteData? {
        cache[id]?.let { return it }
        val route = runCatching {
            val o = JSONObject(appContext.assets.open("ruta-$id.json").bufferedReader().use { it.readText() })
            parse(o)
        }.getOrNull() ?: return null
        cache[id] = route
        return route
    }

    internal fun parse(o: JSONObject): RouteData {
        val series = o.getJSONArray("series").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { s -> RouteSeries(s.getString(0), s.getInt(1)) } } }
        val items = o.getJSONArray("items").let { a ->
            (0 until a.length()).map { a.getJSONArray(it).let { s -> RouteItem(s.getInt(0), s.getInt(1), s.getString(2), s.getInt(3)) } }
        }
        val stages = o.getJSONArray("stages").objectList().map { RouteEra(it.getString("t"), it.getString("y"), it.getInt("i")) }
        val marks = o.optJSONArray("marks")?.objectList()?.map { RouteMark(it.getInt("i"), it.getString("t"), it.getString("k")) } ?: emptyList()
        return RouteData(o.getString("id"), o.getString("title"), o.getString("source"), series, items, stages, marks)
    }

    private val positionCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Pair<Int, Int>, Map<Int, Int>>>()

    /** En qué posición de la ruta está cada número (por código de Comic Vine). */
    fun positions(route: RouteData): Map<Int, Int> {
        val key = route.items.size to route.version
        positionCache[route.id]?.let { if (it.first == key) return it.second }
        val map = HashMap<Int, Int>(route.items.size * 2)
        route.items.forEachIndexed { index, item -> map.putIfAbsent(item.cvID, index) }
        positionCache[route.id] = key to map
        return map
    }

    /** Los tramos del camino elegido, desde `from`. `parts`: lo prendido en Personalizado ([GuideProgress.parts]). */
    fun blocks(route: RouteData, path: RoutePath, parts: Set<RoutePart>, from: Int = 0): List<RouteBlock> {
        val result = ArrayList<RouteBlock>()
        var cSeries = -1
        var cExtra = false
        var cEvent = false
        var cAdded = false
        var cPlace: StoryPlace? = null
        var cIndices = ArrayList<Int>()
        fun close() {
            if (cIndices.isEmpty()) return
            result += RouteBlock(cIndices.first(), route.series[cSeries], cIndices, cExtra, cEvent,
                                 route.items[cIndices.first()].number, route.items[cIndices.last()].number, cPlace, cAdded)
        }
        // Una parada no cruza de una era a otra (en Esencial, sin los extras del medio, la misma serie
        // quedaba pegada a la de la era anterior y sus números aparecían antes del cartel de la era).
        val eraStarts = route.stages.map { it.i }.toHashSet()
        for (index in maxOf(from, 0) until route.items.size) {
            val item = route.items[index]
            if (index in eraStarts) close().also { cIndices = ArrayList() }
            // Lo que sumaste vos se ve en cualquier camino.
            if (!item.isAdded && path == RoutePath.ESSENTIAL && item.isExtra) continue
            if (!item.isAdded && path == RoutePath.CUSTOM && RoutePart.of(item) !in parts) continue
            val place = RouteStories.place(item.cvID)
            // "Completa" saltea lo que casi no se conecta con la historia.
            if (!item.isAdded && path == RoutePath.WITH_EXTRAS && item.isExtra && place?.role == StoryRole.REDSKIES) continue
            val extra = item.isExtra
            if (cIndices.isNotEmpty() && cSeries == item.series && cExtra == extra && cAdded == item.isAdded && cPlace?.key == place?.key) {
                cIndices.add(index)
            } else {
                close()
                cSeries = item.series; cExtra = extra; cEvent = item.isEvent; cAdded = item.isAdded; cPlace = place
                cIndices = arrayListOf(index)
            }
        }
        close()
        return result
    }

    /**
     * Si el camino pasa por este número al seguir la ruta ("Seguí por acá" y "Siguiente número").
     * En "Completa", los extras sin clasificar son opcionales: se ven, pero no frenan.
     * En Personalizado, todo lo que prendiste es parte del camino. Lo que sumaste vos, siempre.
     */
    fun follows(item: RouteItem, path: RoutePath, parts: Set<RoutePart>): Boolean {
        if (item.isAdded) return true
        if (path == RoutePath.CUSTOM) return RoutePart.of(item) in parts
        if (!item.isExtra || path == RoutePath.EVERYTHING) return true
        if (path != RoutePath.WITH_EXTRAS) return false
        val place = RouteStories.place(item.cvID) ?: return false
        return place.role != StoryRole.REDSKIES
    }

    fun era(route: RouteData, index: Int) = route.stages.lastOrNull { it.i <= index }
}

/** Avance de las rutas: lo marcado a mano, punto de partida, camino y forma de verlo (`files/guia-progreso.json`). */
object GuideProgress {
    const val POINTS_ISSUE = 10
    const val POINTS_EXTRA = 20
    const val POINTS_ERA = 50
    const val POINTS_ROUTE = 300
    /** Lo que suma la medalla de una historia según su nivel (sin medalla, La historia, Completa, Todo). */
    val POINTS_STORY = listOf(0, 30, 60, 100)

    val levels = listOf(
        0 to "Lector curioso", 100 to "Aprendiz de comiquería", 300 to "Lector de grapas", 600 to "Coleccionista",
        1000 to "Experto en continuidad", 1600 to "Maestro de los crossovers", 2500 to "Guardián del multiverso",
        4000 to "Leyenda de los cómics",
    )

    /** Cambia cada vez que se guarda algo (las pantallas lo leen para actualizarse). */
    var version by mutableIntStateOf(0)
        private set
    private val marked = HashSet<Int>()
    /** Desmarcados a mano aunque su archivo esté terminado. */
    private val unmarked = HashSet<Int>()
    /** Punto de partida de cada ruta (posición en la ruta, sin contar lo que sumaste). */
    private val starts = HashMap<String, Int>()
    /** El número exacto donde empezás (código de Comic Vine): puede ser uno que sumaste. */
    private val startIssues = HashMap<String, Int>()
    /** Con qué revisión de la ruta se guardó el punto de partida (si se suman números, las posiciones cambian). */
    private val revisions = HashMap<String, Int>()
    private val paths = HashMap<String, String>()
    private val formats = HashMap<String, String>()
    /** Lo prendido en el camino Personalizado de cada ruta (0.19). */
    private val customs = HashMap<String, Set<RoutePart>>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "guia-progreso.json")

    private fun load() {
        if (loaded) return
        loaded = true
        AppFiles.readJson(file)?.let(::read)
        moveStarts()
    }

    /** Si a una ruta se le sumaron números, tu punto de partida pasa a la posición nueva del mismo número. */
    private fun moveStarts() {
        RouteStories.revisions.forEach { (id, revision) ->
            if ((revisions[id] ?: 0) >= revision) return@forEach
            starts[id]?.let { if (it > 0) starts[id] = RouteStories.newPosition(it, id, revisions[id] ?: 0) }
            revisions[id] = revision
        }
    }

    private fun read(o: JSONObject) {
        o.optJSONArray("marked")?.let { a -> for (i in 0 until a.length()) marked += a.getInt(i) }
        o.optJSONArray("unmarked")?.let { a -> for (i in 0 until a.length()) unmarked += a.getInt(i) }
        fun map(key: String, into: HashMap<String, String>) = o.optJSONObject(key)?.let { m -> m.keys().forEach { k -> into[k] = m.getString(k) } }
        o.optJSONObject("starts")?.let { m -> m.keys().forEach { k -> starts[k] = m.getInt(k) } }
        o.optJSONObject("startIssues")?.let { m -> m.keys().forEach { k -> startIssues[k] = m.getInt(k) } }
        o.optJSONObject("revisions")?.let { m -> m.keys().forEach { k -> revisions[k] = m.getInt(k) } }
        map("paths", paths)
        map("formats", formats)
        o.optJSONObject("customs")?.let { m ->
            m.keys().forEach { k ->
                val list = m.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
                customs[k] = RoutePart.entries.filter { it.raw in list }.toSet()
            }
        }
    }

    /** Para guardar en tu cuenta (AccountProgress.kt): ítem → datos, con los mismos nombres que el iPhone. */
    fun export(): Map<String, Any> {
        load()
        val out = HashMap<String, Any>()
        if (marked.isNotEmpty()) out["marked"] = marked.sorted().map { it.toLong() }
        if (unmarked.isNotEmpty()) out["unmarked"] = unmarked.sorted().map { it.toLong() }
        (starts.filterValues { it > 0 }.keys + startIssues.keys + paths.keys + formats.keys + customs.keys).forEach { id ->
            val start = starts[id]?.takeIf { it > 0 }
            out["route:$id"] = ProgressMerge.obj(
                "s" to start?.toLong(), "i" to startIssues[id]?.toLong(), "r" to start?.let { (revisions[id] ?: 0).toLong() },
                "p" to paths[id], "f" to formats[id], "c" to customs[id]?.map { it.raw }?.sorted())
        }
        return out
    }

    fun restore(items: Map<String, Any?>) {
        load()
        fun ints(v: Any?) = (v as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }
        items.forEach { (name, value) ->
            when {
                name == "marked" -> { marked.clear(); marked.addAll(ints(value)) }
                name == "unmarked" -> { unmarked.clear(); unmarked.addAll(ints(value)) }
                name.startsWith("route:") -> {
                    val id = name.removePrefix("route:")
                    val o = value as? Map<*, *> ?: emptyMap<String, Any?>()
                    fun <T> set(map: HashMap<String, T>, v: T?) { if (v == null) map.remove(id) else map[id] = v }
                    val issue = (o["i"] as? Number)?.toInt()
                    set(startIssues, issue)
                    set(starts, (o["s"] as? Number)?.toInt())
                    revisions[id] = (o["r"] as? Number)?.toInt() ?: RouteStories.revisions[id] ?: 0
                    set(paths, o["p"] as? String)
                    set(formats, o["f"] as? String)
                    set(customs, (o["c"] as? List<*>)?.let { raw -> RoutePart.entries.filter { it.raw in raw }.toSet() }?.takeIf { it.isNotEmpty() })
                    moveStarts()
                    // Si el otro teléfono tiene otra versión de la ruta, vale el número exacto donde empezás.
                    issue?.let { i -> GuideRoutesStore.plainRoute(id)?.items?.indexOfFirst { it.cvID == i }?.takeIf { it > 0 } }?.let { starts[id] = it }
                }
            }
        }
        save()
    }

    private fun save() {
        version++
        AccountProgress.changed()
        AppFiles.writeJson(file, JSONObject().apply {
            put("marked", JSONArray(marked.toList()))
            if (unmarked.isNotEmpty()) put("unmarked", JSONArray(unmarked.toList()))
            put("starts", JSONObject(starts as Map<*, *>))
            if (startIssues.isNotEmpty()) put("startIssues", JSONObject(startIssues as Map<*, *>))
            put("revisions", JSONObject(revisions as Map<*, *>))
            put("paths", JSONObject(paths as Map<*, *>))
            put("formats", JSONObject(formats as Map<*, *>))
            if (customs.isNotEmpty()) {
                put("customs", JSONObject().apply { customs.forEach { (k, v) -> put(k, JSONArray(v.map { it.raw }.sorted())) } })
            }
        })
    }

    fun start(routeID: String): Int {
        load()
        version
        val base = starts[routeID] ?: 0
        val merged = GuideRoutesStore.withAdditions(routeID) ?: return base
        startIssues[routeID]?.let { issue -> GuideRoutesStore.positions(merged.route)[issue]?.let { return it } }
        return if (base > 0) merged.toMerged.getOrElse(base) { base } else base
    }

    fun setStart(index: Int, routeID: String) {
        load()
        starts[routeID] = GuideRoutesStore.withAdditions(routeID)?.toBase?.getOrNull(index) ?: index
        val item = if (index > 0) GuideRoutesStore.route(routeID)?.items?.getOrNull(index) else null
        if (item == null) startIssues.remove(routeID) else startIssues[routeID] = item.cvID
        save()
    }

    /** Sumaste números antes de estos: si tu ruta empezaba justo en uno, ahora empieza en lo que sumaste. */
    fun addedBefore(ids: Set<Int>, routeID: String) {
        load()
        if (startIssues[routeID] !in ids) return
        startIssues.remove(routeID)
        save()
    }
    fun path(routeID: String): RoutePath { load(); version; return RoutePath.of(paths[routeID]) }
    fun setPath(path: RoutePath, routeID: String) { load(); paths[routeID] = path.raw; save() }
    /** Lo que aparece en el camino Personalizado de esta ruta. */
    fun parts(routeID: String): Set<RoutePart> { load(); version; return customs[routeID] ?: RoutePart.initial }
    /** Prende o apaga una parte (siempre queda al menos una). */
    fun setPart(part: RoutePart, on: Boolean, routeID: String) {
        val parts = if (on) parts(routeID) + part else parts(routeID) - part
        if (parts.isEmpty()) return
        customs[routeID] = parts
        save()
    }
    fun showsWay(routeID: String): Boolean { load(); version; return formats[routeID] != "bloques" }
    fun setShowsWay(way: Boolean, routeID: String) { load(); formats[routeID] = if (way) "camino" else "bloques"; save() }

    /** Leídos: tus archivos terminados con ficha de Comic Vine, los números en Leído de tus listas y los marcados; menos los desmarcados en Configuración. */
    fun readSet(): Set<Int> {
        load()
        version
        val set = HashSet(marked)
        // Lo terminado en otro teléfono cuyo archivo todavía no está en este (AccountProgress.kt).
        set.addAll(AccountProgress.finishedElsewhere)
        Library.comics.forEach { c ->
            if (!c.finished) return@forEach
            c.cvIssueID?.let(set::add)
            // Un TPB terminado cuenta todos los números que trae.
            c.contents?.forEach { set.add(it.cvID) }
        }
        // Los números que pusiste como Leído en su ficha (o que leíste en Marvel Comics).
        RealLibrary.entries.values.forEach { e -> if (e.isIssue && e.status == ReadStatus.READ && e.id > 0) set.add(e.id) }
        // Lo que desmarcaste a mano no cuenta, aunque su archivo esté terminado.
        set.removeAll(unmarked)
        return set
    }

    /** Vas a leer de nuevo un archivo terminado: lo que ya contaba como leído sigue contando mientras tanto. */
    fun keepRead(ids: List<Int>) {
        val read = readSet()
        val keep = ids.filter { it in read && it !in marked }
        if (keep.isEmpty()) return
        marked.addAll(keep)
        save()
    }

    fun markRead(cvID: Int) {
        load()
        val changed = marked.add(cvID) or unmarked.remove(cvID)
        if (changed) save()
    }

    /** Marcados fuera de tus archivos y tus listas (versiones viejas o Marvel Comics), sin los desmarcados. */
    val markedIDs: Set<Int> get() { load(); version; return marked - unmarked }

    /** Lo sacaste de "Leído" en su ficha: tampoco cuenta más en las rutas. */
    fun forget(cvID: Int) {
        load()
        if (marked.remove(cvID)) save()
    }

    /** Terminaste otra vez estos números en el lector: vuelven a contar aunque los hubieras desmarcado. */
    fun finishedAgain(ids: List<Int>) {
        load()
        if (unmarked.removeAll(ids.toSet())) save()
    }

    /** Los que desmarcaste en Configuración → Leídos en las rutas. */
    val unmarkedIDs: Set<Int> get() { load(); version; return unmarked.toSet() }

    /** Desmarcar (solo desde Configuración): deja de contar aunque su archivo esté terminado o esté en Leído. */
    fun unmark(cvID: Int) {
        load()
        marked.remove(cvID); unmarked.add(cvID)
        save()
    }

    /** Volver a marcar uno que desmarcaste. */
    fun remark(cvID: Int) {
        load()
        unmarked.remove(cvID); marked.add(cvID)
        save()
    }

    data class Score(
        val points: Int = 0, val issues: Int = 0, val medals: Int = 0, val eras: Int = 0, val routesDone: Int = 0,
        /** Medallas de historias ganadas (de cualquier nivel) y cuántas hay en la ruta. */
        val stories: Int = 0, val storyTotal: Int = 0,
    ) {
        operator fun plus(b: Score) = Score(points + b.points, issues + b.issues, medals + b.medals, eras + b.eras, routesDone + b.routesDone,
                                            stories + b.stories, storyTotal + b.storyTotal)
    }

    fun score(route: RouteData, read: Set<Int>): Score {
        var points = 0
        var issues = 0
        val counts = GuideLayout.eraCounts(route, read)
        route.items.forEach { item ->
            if (item.cvID in read) {
                issues++
                points += if (item.isExtra) POINTS_EXTRA else POINTS_ISSUE
            }
        }
        val eras = counts.count { it.total > 0 }
        val medals = counts.count { it.complete }
        points += medals * POINTS_ERA
        var done = 0
        if (eras > 0 && medals == eras) { done = 1; points += POINTS_ROUTE }
        var stories = 0
        val stops = RouteStories.medalStops(route.id)
        stops.forEach { (_, story) ->
            val level = StoryProgress(story, read).level
            if (level > 0) stories++
            points += POINTS_STORY[level]
        }
        return Score(points, issues, medals, eras, done, stories, stops.size)
    }

    fun total(read: Set<Int>) = RouteInfo.all.mapNotNull { GuideRoutesStore.route(it.id) }.map { score(it, read) }.fold(Score()) { a, b -> a + b }

    data class Level(val index: Int, val name: String, val from: Int, val next: Int?)

    fun level(points: Int): Level {
        val index = levels.indexOfLast { points >= it.first }.coerceAtLeast(0)
        return Level(index, levels[index].second, levels[index].first, levels.getOrNull(index + 1)?.first)
    }

    /** La próxima parada para leer en el camino elegido. */
    fun next(route: RouteData, path: RoutePath, read: Set<Int>): RouteBlock? {
        val parts = parts(route.id)
        return GuideRoutesStore.blocks(route, path, parts, start(route.id)).firstOrNull { block ->
            if (!GuideRoutesStore.follows(route.items[block.indices.first()], path, parts)) false
            else block.indices.any { route.items[it].cvID !in read }
        }
    }

    /** Puntos que da un cómic en las rutas (para el final del lector). */
    fun reward(comic: LocalComic): Pair<Int, List<String>>? = comic.cvIssueID?.let { reward(it) }

    fun reward(cv: Int): Pair<Int, List<String>>? {
        var points = 0
        val names = ArrayList<String>()
        RouteInfo.all.forEach { info ->
            val route = GuideRoutesStore.route(info.id) ?: return@forEach
            val matches = route.items.filter { it.cvID == cv }
            if (matches.isEmpty()) return@forEach
            names += route.title
            points += matches.sumOf { if (it.isExtra) POINTS_EXTRA else POINTS_ISSUE }
        }
        return if (names.isEmpty()) null else points to names
    }
}

data class EraCount(val total: Int = 0, val read: Int = 0) { val complete get() = total > 0 && read == total }
data class EraSection(val id: Int, val era: RouteEra, val blocks: List<RouteBlock>)

object GuideLayout {
    fun sections(route: RouteData, blocks: List<RouteBlock>): List<EraSection> {
        val result = ArrayList<EraSection>()
        var currentEra = -1
        var current = ArrayList<RouteBlock>()
        for (block in blocks) {
            val era = route.stages.indexOfLast { it.i <= block.id }.coerceAtLeast(0)
            if (era != currentEra) {
                if (currentEra >= 0 && current.isNotEmpty()) result += EraSection(currentEra, route.stages[currentEra], current)
                currentEra = era
                current = ArrayList()
            }
            current += block
        }
        if (currentEra >= 0 && current.isNotEmpty()) result += EraSection(currentEra, route.stages[currentEra], current)
        return result
    }

    /** Lo esencial de cada era: cuántos números tiene y cuántos leíste (para las medallas). */
    fun eraCounts(route: RouteData, read: Set<Int>): List<EraCount> {
        if (route.stages.isEmpty()) return emptyList()
        val total = IntArray(route.stages.size)
        val done = IntArray(route.stages.size)
        var era = 0
        route.items.forEachIndexed { index, item ->
            while (era + 1 < route.stages.size && route.stages[era + 1].i <= index) era++
            if (item.isExtra) return@forEachIndexed
            total[era]++
            if (item.cvID in read) done[era]++
        }
        return total.indices.map { EraCount(total[it], done[it]) }
    }

    fun readCount(route: RouteData, block: RouteBlock, read: Set<Int>) = block.indices.count { route.items[it].cvID in read }

    fun points(item: RouteItem) = if (item.isExtra) GuideProgress.POINTS_EXTRA else GuideProgress.POINTS_ISSUE

    /** Los puntos que sumarías leyendo lo que te falta de esa parada. */
    fun pointsLeft(route: RouteData, block: RouteBlock, read: Set<Int>) =
        block.indices.sumOf { index -> route.items[index].let { if (it.cvID in read) 0 else points(it) } }

    /** Las medallas de historias que van después de cada parada (por el id de la parada). */
    fun medals(route: RouteData, blocks: List<RouteBlock>): Map<Int, List<RouteStory>> {
        val result = HashMap<Int, MutableList<RouteStory>>()
        val first = blocks.firstOrNull()?.id ?: return result
        val positions = GuideRoutesStore.positions(route)
        var index = 0
        RouteStories.medalStops(route.id).forEach { (cvID, story) ->
            val position = positions[cvID] ?: return@forEach
            if (position < first) return@forEach
            while (index + 1 < blocks.size && blocks[index + 1].id <= position) index++
            result.getOrPut(blocks[index].id) { ArrayList() } += story
        }
        return result
    }

    fun startName(route: RouteData, index: Int): String {
        if (index <= 0) return "Desde el principio"
        route.marks.firstOrNull { it.i == index }?.let { return it.t }
        route.stages.firstOrNull { it.i == index }?.let { return "Comienzo de ${it.t}" }
        if (index >= route.items.size) return "Desde el principio"
        val item = route.items[index]
        return "${route.series[item.series].label} #${item.number}"
    }
}

/** Tus cómics por código de Comic Vine, sueltos o dentro de un TPB (solo esos se ven a color). */
val Library.comicsByIssue: Map<Int, LocalComic>
    get() = collectedIssues + comics.mapNotNull { c -> c.cvIssueID?.let { it to c } }.toMap()

/** Links de las tapas de las rutas: se piden a Comic Vine de a 100, solo las que se ven (`cache/guia-tapas.json`). */
object GuideCovers {
    val links = mutableStateMapOf<Int, String>()
    private val pending = LinkedHashSet<Int>()
    private val asked = HashSet<Int>()
    private var scheduled = false
    private var loaded = false
    private val file get() = File(AppFiles.cache, "guia-tapas.json")

    private fun load() {
        if (loaded) return
        loaded = true
        AppFiles.readJson(file)?.let { o -> o.keys().forEach { k -> k.toIntOrNull()?.let { links[it] = o.getString(k) } } }
    }

    fun url(cvID: Int): String? { load(); return links[cvID] }

    /** Guarda links de tapas que ya vinieron en otra consulta. */
    fun keep(new: Map<Int, String>) {
        load()
        if (new.isEmpty()) return
        links.putAll(new)
        AppFiles.writeJson(file, JSONObject(links.mapKeys { it.key.toString() } as Map<*, *>))
    }

    fun want(cvID: Int) {
        load()
        if (links.containsKey(cvID) || cvID in asked || !Settings.hasComicVine) return
        pending += cvID
        if (scheduled) return
        scheduled = true
        AppFiles.scope.launch {
            delay(350)
            while (pending.isNotEmpty()) {
                val ids = pending.take(100)
                pending.removeAll(ids.toSet())
                asked.addAll(ids)
                runCatching { ComicVine.issues(ids) }.getOrNull()?.forEach { issue -> issue.image?.small?.let { links[issue.id] = it } }
                val snapshot = JSONObject(links.mapKeys { it.key.toString() } as Map<*, *>)
                withContext(Dispatchers.IO) { AppFiles.writeJson(file, snapshot) }
                if (pending.isNotEmpty()) delay(600)
            }
            scheduled = false
        }
    }
}
