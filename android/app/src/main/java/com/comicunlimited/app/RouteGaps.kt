package com.comicunlimited.app

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.floor

// Lo que una ruta se saltea (como RouteGaps.swift en el iPhone).
// Cada ruta toma de otras series solo los números que se cruzan con su historia. Acá se ve qué números de esa serie
// van antes de cada parada ("Antes: #9–12"), se pueden leer y se pueden sumar a tu ruta ("Lo sumaste vos").
// Los números salen de la ruta Todo Marvel; si ahí la serie no está completa, se buscan en Comic Vine al tocar el botón.

/** Un número sumado. `before`: va justo antes de este número de la ruta (código de Comic Vine). */
data class AddedIssue(val cvID: Int, val series: String, val volume: Int, val number: String, val before: Int)

/** Lo sumado a cada ruta (`files/rutas-sumados.json`). */
object RouteAdditions {
    /** Cambia cada vez que sumás o sacás algo. */
    var version by mutableIntStateOf(0)
        private set
    private val saved = HashMap<String, List<AddedIssue>>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "rutas-sumados.json")

    @Synchronized
    private fun load() {
        if (loaded) return
        loaded = true
        AppFiles.readJson(file)?.let { o ->
            o.keys().forEach { route ->
                saved[route] = o.getJSONArray(route).objectList().map {
                    AddedIssue(it.getInt("cvID"), it.getString("series"), it.getInt("volume"), it.getString("number"), it.getInt("before"))
                }
            }
        }
    }

    fun of(routeID: String): List<AddedIssue> { load(); version; return saved[routeID] ?: emptyList() }

    fun add(issues: List<AddedIssue>, routeID: String) {
        val now = of(routeID)
        val known = now.map { it.cvID }.toHashSet()
        saved[routeID] = now + issues.filter { it.cvID !in known }
        changed()
    }

    fun remove(ids: Set<Int>, routeID: String) {
        val left = of(routeID).filter { it.cvID !in ids }
        if (left.isEmpty()) saved.remove(routeID) else saved[routeID] = left
        changed()
    }

    fun export(): Map<String, Any> {
        load()
        return saved.entries.associate { (route, list) ->
            "add:$route" to list.map { listOf(it.cvID.toLong(), it.series, it.volume.toLong(), it.number, it.before.toLong()) }
        }
    }

    fun restore(items: Map<String, Any?>) {
        load()
        items.forEach { (name, value) ->
            val rows = (value as? List<*>).orEmpty().mapNotNull { row ->
                val r = row as? List<*> ?: return@mapNotNull null
                val cv = (r.getOrNull(0) as? Number)?.toInt() ?: return@mapNotNull null
                AddedIssue(cv, r.getOrNull(1) as? String ?: "", (r.getOrNull(2) as? Number)?.toInt() ?: 0,
                           r.getOrNull(3) as? String ?: "", (r.getOrNull(4) as? Number)?.toInt() ?: 0)
            }
            val route = name.removePrefix("add:")
            if (rows.isEmpty()) saved.remove(route) else saved[route] = rows
        }
        changed()
    }

    private fun changed() {
        version++
        AccountProgress.changed()
        AppFiles.writeJson(file, JSONObject().apply {
            saved.forEach { (route, list) ->
                put(route, JSONArray(list.map {
                    JSONObject().put("cvID", it.cvID).put("series", it.series).put("volume", it.volume).put("number", it.number).put("before", it.before)
                }))
            }
        })
    }

    /**
     * La ruta con lo sumado en su lugar.
     * `toMerged`: dónde quedó cada posición original (contando lo sumado justo antes como parte de ella).
     * `toBase`: a qué posición original corresponde cada una de las nuevas.
     */
    class Merged(val route: RouteData, val toMerged: List<Int>, val toBase: List<Int>)

    fun merge(base: RouteData, added: List<AddedIssue>, version: Int): Merged {
        val known = base.items.map { it.cvID }.toHashSet()
        // Los que ya están en la ruta pero tu camino no muestra: quedan en su lugar, a la vista.
        val shown = added.map { it.cvID }.filter { it in known }.toHashSet()
        val series = base.series.toMutableList()
        val groups = HashMap<Int, MutableList<RouteItem>>()
        for (issue in added) {
            if (issue.cvID in known || issue.before !in known) continue
            var index = series.indexOfFirst { it.name == issue.series && it.volume == issue.volume }
            if (index < 0) { series += RouteSeries(issue.series, issue.volume); index = series.size - 1 }
            groups.getOrPut(issue.before) { ArrayList() } += RouteItem(issue.cvID, index, issue.number, 0, isAdded = true, isInserted = true)
        }
        val items = ArrayList<RouteItem>(base.items.size + added.size)
        val toMerged = ArrayList<Int>()
        val toBase = ArrayList<Int>()
        val own = ArrayList<Int>()
        base.items.forEachIndexed { index, item ->
            toMerged += items.size
            groups[item.cvID]?.sortedWith(compareBy({ it.series }, { RouteGaps.value(it.number) ?: 0.0 }))?.forEach { items += it; toBase += index }
            own += items.size
            toBase += index
            items += if (item.cvID in shown) item.copy(isAdded = true) else item
        }
        val route = RouteData(base.id, base.title, base.source, series, items,
                              base.stages.map { it.copy(i = toMerged.getOrElse(it.i) { _ -> it.i }) },
                              base.marks.map { it.copy(i = own.getOrElse(it.i) { _ -> it.i }) }, version)
        return Merged(route, toMerged, toBase)
    }
}

// MARK: - Los números de cada serie

data class SeriesIssue(val cvID: Int, val number: String, val value: Double)

/** Lo que se sabe de una serie, y si está completa. */
class KnownSeries(val list: List<SeriesIssue>, val complete: Boolean)

object SeriesNumbers {
    private class Found(val volumeID: Int, val list: List<SeriesIssue>)

    /** Cambia cuando se encuentra una serie. */
    var version by mutableIntStateOf(0)
        private set
    /** Series buscadas en Comic Vine, por "Nombre (año)" (`cache/rutas-series.json`). */
    private val found = HashMap<String, Found>()
    private var loaded = false
    /** Más de 1.000 números no se piden (serían muchas consultas). */
    private const val MAX_PAGES = 10
    private val file get() = File(AppFiles.cache, "rutas-series.json")

    /** Las series de Todo Marvel, que viene dentro de la app. */
    private val master by lazy { GuideRoutesStore.baseRoute("marvel")?.let(::index) ?: emptyMap() }

    fun index(route: RouteData): Map<String, List<SeriesIssue>> =
        route.items.mapNotNull { item -> RouteGaps.value(item.number)?.let { route.series[item.series].label to SeriesIssue(item.cvID, item.number, it) } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, list) -> list.sortedBy { it.value } }

    private fun load() {
        if (loaded) return
        loaded = true
        AppFiles.readJson(file)?.let { o ->
            o.keys().forEach { key ->
                val one = o.getJSONObject(key)
                found[key] = Found(one.getInt("volumeID"), one.getJSONArray("issues").let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        a.getJSONArray(i).let { s -> RouteGaps.value(s.getString(1))?.let { SeriesIssue(s.getInt(0), s.getString(1), it) } }
                    }
                })
            }
        }
    }

    fun volumeID(series: RouteSeries): Int? { load(); version; return found[series.label]?.volumeID }

    fun issues(series: RouteSeries): KnownSeries {
        load()
        version
        found[series.label]?.let { return KnownSeries(it.list, true) }
        return KnownSeries(master[series.label] ?: emptyList(), false)
    }

    /** Pide a Comic Vine todos los números de la serie de este número. */
    suspend fun search(series: RouteSeries, cvID: Int) {
        val volume = ComicVine.issues(listOf(cvID)).firstOrNull()?.volume?.id ?: throw IOException("Comic Vine no encontró esta serie.")
        val all = ArrayList<CVIssue>()
        for (page in 0 until MAX_PAGES) {
            val (list, total) = ComicVine.issuesOfSeries(volume, all.size, ascending = true)
            all += list
            if (list.isEmpty() || all.size >= total) break
        }
        GuideCovers.keep(all.mapNotNull { i -> i.image?.small?.let { i.id to it } }.toMap())
        found[series.label] = Found(volume, all.mapNotNull { i ->
            i.issueNumber?.let { n -> RouteGaps.value(n)?.let { SeriesIssue(i.id, n, it) } }
        }.sortedBy { it.value })
        version++
        AppFiles.writeJson(file, JSONObject().apply {
            found.forEach { (key, one) ->
                put(key, JSONObject().put("volumeID", one.volumeID).put("issues", JSONArray(one.list.map { JSONArray().put(it.cvID).put(it.number) })))
            }
        })
    }
}

// MARK: - Los huecos

/** Lo que va antes de una parada y tu camino no muestra. */
class RouteGap(
    /** Desde el número anterior que sí aparece en tu camino. */
    val near: List<SeriesIssue>,
    /** Todos los anteriores de la serie, desde el primero. */
    val all: List<SeriesIssue>,
    /** Puede haber números que la app no conoce: entre medio, o desde el principio. */
    val nearUnsure: Boolean, val allUnsure: Boolean,
    /** El último es justo el anterior al de la parada. */
    val touches: Boolean,
) {
    /** El aviso del camino: "Antes: #9–12" (solo si son pocos, van pegados a la parada y no los leíste). */
    fun notice(read: Set<Int>): String? {
        val pending = near.filter { it.cvID !in read }
        if (!touches || pending.isEmpty() || near.size > LIMIT) return null
        return "Antes: ${RouteGaps.text(pending)}"
    }

    companion object {
        /** Hasta cuántos se avisan en el camino y se muestran en la parada. */
        const val LIMIT = 12
    }
}

object RouteGaps {
    /** El número para ordenar ("½" o "Annual" no cuentan). */
    fun value(number: String): Double? =
        if (number.isEmpty() || number.any { it !in '0'..'9' && it != '.' }) null else number.toDoubleOrNull()

    /** "#9–12", "#1–7 y #9–12" o "15 números". */
    fun text(issues: List<SeriesIssue>): String {
        val runs = ArrayList<Pair<SeriesIssue, SeriesIssue>>()
        for (issue in issues) {
            val last = runs.lastOrNull()
            if (last != null && issue.value - last.second.value <= 1) runs[runs.size - 1] = last.first to issue else runs += issue to issue
        }
        if (runs.size > 2) return "${issues.size} números"
        return runs.joinToString(" y ") { (a, b) -> if (a == b) "#${a.number}" else "#${a.number}–${b.number}" }
    }

    /** Los huecos del camino, por el código del primer número de cada parada. `blocks`: el camino entero, desde el principio. */
    fun find(route: RouteData, blocks: List<RouteBlock>, known: (RouteSeries) -> KnownSeries): Map<Int, RouteGap> {
        val shown = HashSet<Int>()
        val values = HashMap<Int, MutableList<Double>>()
        for (block in blocks) for (index in block.indices) {
            val item = route.items[index]
            shown += item.cvID
            value(item.number)?.let { values.getOrPut(item.series) { ArrayList() } += it }
        }
        values.values.forEach { it.sort() }
        val result = HashMap<Int, RouteGap>()
        for (block in blocks) {
            val item = route.items[block.id]
            val first = value(item.number) ?: continue
            if (first <= 0) continue
            val mine = values[item.series] ?: emptyList<Double>()
            val previous = mine.lastOrNull { it < first } ?: 0.0
            val series = known(route.series[item.series])
            val all = series.list.filter { it.value < first && it.cvID !in shown }
            val near = all.filter { it.value > previous || (previous == 0.0 && it.value == 0.0) }
            // Sin la lista completa, se nota que falta alguno si no están todos los enteros.
            fun missing(list: List<SeriesIssue>, after: Double, have: Int): Boolean {
                val whole = list.map { it.value }.filter { it > after && it == floor(it) }.toSet().size + have
                return !series.complete && whole < ceil(first) - floor(after) - 1
            }
            val nearUnsure = missing(near, previous, 0)
            if (near.isEmpty() && !nearUnsure) continue
            val before = mine.filter { it < first && it > 0 && it == floor(it) }.toSet().size
            result[item.cvID] = RouteGap(near, all, nearUnsure, missing(all, 0.0, before),
                                         series.complete || near.lastOrNull()?.let { first - it.value <= 1 } == true)
        }
        return result
    }

    /** Dónde va cada número: justo antes del próximo de su serie que ya está en la ruta (como mucho, antes de la parada). */
    fun place(issues: List<SeriesIssue>, stop: RouteItem, route: RouteData, start: Int, added: List<AddedIssue>): List<AddedIssue> {
        val series = route.series[stop.series]
        val end = GuideRoutesStore.positions(route)[stop.cvID] ?: 0
        val limit = value(stop.number) ?: 0.0
        // Si la parada es una que sumaste, van antes del mismo número que ella.
        val last = if (stop.isInserted) added.firstOrNull { it.cvID == stop.cvID }?.before ?: stop.cvID else stop.cvID
        // Lo que sumaste antes no sirve de referencia (se podría sacar); lo que ya estaba en la ruta, sí.
        val anchors = (minOf(start, end)..end).map { route.items[it] }
            .filter { it.series == stop.series && !it.isInserted }
            .mapNotNull { item -> value(item.number)?.takeIf { it <= limit }?.let { it to item.cvID } }
            .sortedBy { it.first }
        return issues.map { issue ->
            AddedIssue(issue.cvID, series.name, series.volume, issue.number, anchors.firstOrNull { it.first > issue.value }?.second ?: last)
        }
    }
}

// MARK: - Piezas

/** "Lo sumaste vos": números que agregaste a tu ruta. */
@Composable
fun AddedBadge(modifier: Modifier = Modifier) {
    Text("Lo sumaste vos", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, maxLines = 1,
         modifier = modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF7A3FD0)).padding(horizontal = 7.dp, vertical = 2.dp))
}

/** "Antes: #9–12": la ruta se saltea esos números de la serie. */
@Composable
fun GapChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text("$text ›", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, maxLines = 1,
         modifier = modifier.clip(RoundedCornerShape(12.dp)).background(AppColors.chip.copy(alpha = 0.6f))
             .border(1.dp, AppColors.ink2.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
             .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** En la parada: los números que la ruta se saltea, con Leer y los botones para sumarlos. */
fun LazyListScope.gapSection(
    route: RouteData, block: RouteBlock, gap: RouteGap, read: Set<Int>, volumeID: Int?, searching: Boolean, error: String?,
    row: @Composable (RouteItem) -> Unit, onAdd: (List<SeriesIssue>) -> Unit, onSearch: () -> Unit,
) {
    val rows = gap.near.takeLast(RouteGap.LIMIT)
    val near = rows.filter { it.cvID !in read }
    val all = gap.all.filter { it.cvID !in read }
    item { SectionTitle("Lo que la ruta se saltea") }
    item {
        Text(when {
            gap.near.isEmpty() -> "Antes del #${block.first} puede haber números que esta ruta no tiene."
            gap.near.size > rows.size -> "La ruta se saltea ${gap.near.size} números de esta serie. Acá están los ${rows.size} más cercanos."
            else -> "Van antes de esta parada. No hacen falta para seguir la historia de la ruta."
        }, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
    items(rows, key = { "salteado-${it.cvID}" }) { issue -> row(RouteItem(issue.cvID, route.items[block.id].series, issue.number, 0)) }
    item {
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (near.isNotEmpty()) SecondaryButton("Sumar ${RouteGaps.text(near)} a mi ruta", Icons.Filled.AddCircle) { onAdd(near) }
            if (all.size > near.size && all.size <= 50 && !gap.allUnsure) {
                SecondaryButton("Desde el principio (${RouteGaps.text(all)})", Icons.Filled.SkipPrevious) { onAdd(all) }
            }
            if (volumeID != null) {
                SecondaryButton("Ver toda la serie", Icons.Filled.LibraryBooks) { Nav.push(Route.Series(volumeID, block.series.name)) }
            } else if (gap.nearUnsure || gap.near.size > rows.size) {
                SecondaryButton(if (searching) "Buscando en Comic Vine…" else "Buscar la serie completa en Comic Vine", Icons.Filled.Search) {
                    if (!searching) onSearch()
                }
                error?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
            }
            if (gap.nearUnsure && gap.near.isNotEmpty()) {
                Text("Puede faltar alguno: la app no tiene la lista completa de esta serie.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** En una parada que sumaste: el botón para sacarla. */
@Composable
fun AddedStopCard(onRemove: () -> Unit) {
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SecondaryButton("Sacar de mi ruta", Icons.Filled.RemoveCircleOutline, onClick = onRemove)
        Text("Estos números los sumaste vos y solo los ves vos. Si los sacás, lo que leíste sigue como Leído.", color = AppColors.ink2,
             style = MaterialTheme.typography.bodySmall)
    }
}

/** Recién sumados: confirmación con "Deshacer". */
@Composable
fun JustAddedCard(text: String, onUndo: () -> Unit) {
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("✓ Sumaste $text a tu ruta", color = AppColors.ink, fontWeight = FontWeight.Bold)
        SecondaryButton("Deshacer", Icons.Filled.Undo, onClick = onUndo)
        Text("Van en su orden, antes de esta parada, con la etiqueta \"Lo sumaste vos\". \"Seguí por acá\" también pasa por ellos.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}
