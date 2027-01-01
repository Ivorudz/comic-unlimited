package com.comicunlimited.app

import androidx.compose.foundation.layout.widthIn
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// Perfil (0.11): estadísticas de lectura, medallas, meta del año, "Tu año en cómics" y favoritos
// (como ProfileStats.swift del iPhone). Todo sale de lo guardado en el teléfono (tus listas, tus archivos
// y el historial); a internet solo se le piden las fotos de los favoritos.

// MARK: - Datos

/** Un cómic que terminaste (de tus listas o de tus archivos). */
data class ReadItem(
    val id: String, val date: Long, val title: String, val cover: String?, val series: NamedRef?,
    val publisher: String?, val writers: List<NamedRef>, val characters: List<NamedRef>, val rating: Int?,
    /** Leído en una versión vieja que no guardaba el día: cuenta en el año, pero no en el calendario ni en las rachas. */
    val undated: Boolean = false,
)

class ReadingStats(val reads: List<ReadItem>, val sessions: List<ReadingSession>) {
    enum class TopKind(val title: String) { SERIES("Series"), WRITERS("Guionistas"), CHARACTERS("Personajes"), PUBLISHERS("Editoriales") }
    data class Count(val key: String, val refID: Int?, val name: String, val count: Int)

    companion object {
        private val spanish: Locale = Locale.forLanguageTag("es")
        val thisYear get() = LocalDate.now().year
        fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        fun number(n: Int): String = NumberFormat.getIntegerInstance(spanish).format(n)
        fun hoursText(seconds: Long): String {
            val hours = seconds / 3600.0
            return when {
                seconds == 0L -> "0"
                hours < 10 -> String.format(spanish, "%.1f", hours)
                else -> "${Math.round(hours)}"
            }
        }
        fun monthName(month: Int): String =
            java.time.Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, spanish).replaceFirstChar { it.uppercase() }

        /** Lo leído: los números en "Leído" de tus listas + tus archivos terminados que no están ahí. */
        fun current(): ReadingStats {
            ReadingHistory.load()
            val local = Library.comics.toList()
            val bySeries = HashMap<Int, String>()
            val byIssue = HashMap<Int, String>()
            local.forEach { c ->
                val name = c.cvPublisher?.takeIf { it.isNotEmpty() } ?: return@forEach
                c.cvSeriesID?.let { bySeries[it] = name }
                c.cvIssueID?.let { byIssue[it] = name }
            }
            // Las editoriales que se le preguntaron a Comic Vine para "Leer en Marvel Comics".
            val asked = runCatching { JSONObject(Settings.prefs.getString("marvel.publisherByVolume", "{}") ?: "{}") }.getOrDefault(JSONObject())
            // Si no se sabe: lo abriste en Marvel Comics, o es de una ruta de Marvel.
            fun fromMarvel(issue: Int) = MarvelLinks.id(issue) != null ||
                marvelRoutes.any { id -> GuideRoutesStore.route(id)?.let { issue in GuideRoutesStore.positions(it) } == true }
            fun publisher(issue: Int?, series: Int?): String? =
                issue?.let { byIssue[it] } ?: series?.let { bySeries[it] ?: asked.optString(it.toString()).takeIf { s -> s.isNotEmpty() } }
                    ?: issue?.takeIf { fromMarvel(it) }?.let { "Marvel" }

            // La serie de cada número, para los que se guardaron sin ella: de tus archivos o de las rutas.
            val seriesOfFile = HashMap<Int, NamedRef>()
            local.forEach { c ->
                val issue = c.cvIssueID ?: return@forEach
                c.cvSeriesID?.let { seriesOfFile.putIfAbsent(issue, NamedRef(it, c.cvSeriesName ?: c.displayTitle)) }
            }
            fun seriesOf(issue: Int, known: NamedRef?) = known ?: seriesOfFile[issue] ?: routeIssue(issue)?.let { NamedRef(0, it.first) }

            val items = ArrayList<ReadItem>()
            val seen = HashSet<Int>()
            RealLibrary.entries.values.filter { it.isIssue && it.status == ReadStatus.READ }.forEach { e ->
                seen.add(e.id)
                val series = seriesOf(e.id, e.series)
                items.add(ReadItem(e.key, e.finishedAt, e.title, e.coverURL, series, publisher(e.id, series?.id),
                                   e.writers.ifEmpty { IssueCast.writers(e.id) }, IssueCast.characters(e.id) ?: e.characters, e.rating))
            }
            local.filter { it.finished }.forEach { c ->
                val cv = c.cvIssueID
                if (cv != null && !seen.add(cv)) return@forEach
                items.add(ReadItem("local-${c.id}", c.lastOpened ?: c.added, c.displayTitle, c.cvCoverURL,
                                   c.cvSeriesID?.let { NamedRef(it, c.cvSeriesName ?: c.displayTitle) }, c.cvPublisher,
                                   emptyList(), emptyList(), null))
            }
            // Lo que está marcado en las rutas desde versiones viejas (la app empezó en 2026 y no guardaba el día).
            GuideProgress.markedIDs.forEach { id ->
                if (id in seen) return@forEach
                val (series, number) = routeIssue(id) ?: return@forEach
                seen.add(id)
                items.add(ReadItem("ruta-$id", 1_796_083_200_000, CVText.issueTitle(series, number), null, seriesOf(id, null),
                                   publisher(id, seriesOfFile[id]?.id), IssueCast.writers(id), IssueCast.characters(id).orEmpty(), null, undated = true))
            }
            items.sortByDescending { it.date }
            return ReadingStats(items, ReadingHistory.sessions.toList())
        }

        /** Serie y número de un cómic que está en alguna ruta. */
        private fun routeIssue(cvID: Int): Pair<String, String>? {
            RouteInfo.all.forEach { info ->
                val route = GuideRoutesStore.route(info.id) ?: return@forEach
                val item = route.items[GuideRoutesStore.positions(route)[cvID] ?: return@forEach]
                return route.series[item.series].name to item.number
            }
            return null
        }
    }

    fun reads(year: Int?) = if (year == null) reads else reads.filter { day(it.date).year == year }
    fun sessions(year: Int?) = if (year == null) sessions else sessions.filter { day(it.start).year == year }
    fun pages(year: Int?) = sessions(year).sumOf { it.pages }
    fun seconds(year: Int?) = sessions(year).sumOf { it.seconds.toLong() }

    val years: List<Int> get() = (reads.map { day(it.date).year } + sessions.map { day(it.start).year } + thisYear).distinct().sortedDescending()

    val minutesByDay: Map<LocalDate, Double> by lazy {
        val result = HashMap<LocalDate, Double>()
        sessions.forEach { s -> result[day(s.start)] = (result[day(s.start)] ?: 0.0) + s.seconds / 60.0 }
        result
    }

    val activeDays: Set<LocalDate> by lazy { (sessions.map { day(it.start) } + reads.filter { !it.undated }.map { day(it.date) }).toSet() }

    /** Días seguidos hasta hoy (si hoy todavía no leíste, cuenta hasta ayer). */
    val currentStreak: Int get() {
        var cursor = LocalDate.now()
        if (cursor !in activeDays) cursor = cursor.minusDays(1)
        var count = 0
        while (cursor in activeDays) { count++; cursor = cursor.minusDays(1) }
        return count
    }

    fun longestStreak(year: Int? = null): Int {
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        activeDays.filter { year == null || it.year == year }.sorted().forEach { d ->
            run = if (previous?.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            previous = d
        }
        return best
    }

    fun top(kind: TopKind, year: Int?, limit: Int = 5): List<Count> {
        val counts = LinkedHashMap<String, Count>()
        // Sin código (0), la serie se junta con la del mismo nombre si hay una sola que ya lo tenga.
        val idsByName = HashMap<String, HashSet<Int>>()
        if (kind == TopKind.SERIES) reads.forEach { r ->
            r.series?.takeIf { it.id != 0 }?.let { idsByName.getOrPut(it.name.lowercase()) { HashSet() } += it.id }
        }
        fun add(key: String, id: Int?, name: String) {
            counts[key] = counts[key]?.let { it.copy(count = it.count + 1) } ?: Count(key, id, name, 1)
        }
        reads(year).forEach { r ->
            when (kind) {
                TopKind.SERIES -> r.series?.let { s ->
                    val id = if (s.id != 0) s.id else idsByName[s.name.lowercase()]?.singleOrNull()
                    if (id != null) add("s$id", id, s.name) else add("n" + s.name.lowercase(), null, s.name)
                }
                TopKind.WRITERS -> r.writers.forEach { add("w${it.id}", it.id, it.name) }
                TopKind.CHARACTERS -> r.characters.forEach { add("c${it.id}", it.id, it.name) }
                TopKind.PUBLISHERS -> r.publisher?.let { add("p" + it.lowercase(), null, it) }
            }
        }
        return counts.values.sortedWith(compareByDescending<Count> { it.count }.thenBy { it.name }).take(limit)
    }
}

/** Meta de cómics para cada año (0 = sin meta). */
object ReadingGoal {
    var version by mutableStateOf(0); private set
    private fun key(year: Int) = "profile.goal.$year"
    fun goal(year: Int = ReadingStats.thisYear): Int { version; return Settings.prefs.getInt(key(year), 0) }
    fun set(value: Int, year: Int = ReadingStats.thisYear) {
        Settings.prefs.edit().putInt(key(year), value.coerceAtLeast(0)).apply()
        version++
        AccountProgress.changed()
    }
    /** Año → meta, las que pusiste. */
    fun saved(): Map<Int, Int> = Settings.prefs.all.mapNotNull { (k, v) ->
        if (k.startsWith("profile.goal.") && v is Int && v > 0) k.removePrefix("profile.goal.").toIntOrNull()?.let { it to v } else null
    }.toMap()
}

// MARK: - Medallas

data class Medal(val id: String, val icon: ImageVector, val title: String, val detail: String, val earned: Boolean, val progress: String? = null,
                 /** Nivel de la medalla de una historia (0 a 3; null en las demás). StoryMedals.kt. */
                 val level: Int? = null)

object Medals {
    fun all(stats: ReadingStats, route: GuideProgress.Score?): List<Medal> {
        val list = ArrayList<Medal>()
        val count = stats.reads.size
        listOf(1 to "Primer cómic", 10 to "Diez cómics", 50 to "Medio centenar", 100 to "Cien cómics",
               250 to "Biblioteca andante", 500 to "Leyenda lectora").forEach { (n, name) ->
            list.add(Medal("leidos-$n", Icons.Filled.LibraryBooks, name, if (n == 1) "Terminaste tu primer cómic." else "Leíste $n cómics.",
                           count >= n, if (count >= n) null else "$count de $n"))
        }
        val streak = stats.longestStreak()
        listOf(3 to "Tres días seguidos", 7 to "Una semana entera", 30 to "Un mes sin parar").forEach { (n, name) ->
            list.add(Medal("racha-$n", Icons.Filled.LocalFireDepartment, name, "Leíste $n días seguidos.",
                           streak >= n, if (streak >= n) null else "Tu mejor racha: $streak días"))
        }
        val record = (stats.minutesByDay.values.maxOrNull() ?: 0.0).toInt()
        list.add(Medal("maraton", Icons.Filled.Timer, "Maratón", "Leíste 2 horas en un mismo día.",
                       record >= 120, if (record >= 120) null else "Tu récord: $record min"))
        val hours = stats.sessions.map { Instant.ofEpochMilli(it.start).atZone(ZoneId.systemDefault()).hour }
        list.add(Medal("noche", Icons.Filled.Bedtime, "Noctámbulo", "Leíste entre la medianoche y las 5 de la mañana.", hours.any { it < 5 }))
        list.add(Medal("manana", Icons.Filled.WbTwilight, "Madrugador", "Leíste entre las 5 y las 8 de la mañana.", hours.any { it in 5..7 }))
        val entries = RealLibrary.entries.values.toList()
        val closed = entries.count { !it.isIssue && it.status == ReadStatus.READ }
        list.add(Medal("serie", Icons.Filled.Verified, "Hasta el final", "Marcaste una serie o un arco entero como Leído.", closed >= 1))
        val reviews = RealLibrary.reviews.size
        list.add(Medal("comentarista", Icons.Filled.ChatBubble, "Comentarista", "Escribiste 10 comentarios.",
                       reviews >= 10, if (reviews >= 10) null else "$reviews de 10"))
        val rated = entries.count { it.rating != null || it.thumbs != null }
        list.add(Medal("critico", Icons.Filled.Star, "Crítico", "Puntuaste 25 cómics, series o arcos.",
                       rated >= 25, if (rated >= 25) null else "$rated de 25"))
        val publishers = stats.reads.mapNotNull { it.publisher?.lowercase() }.toSet().size
        list.add(Medal("explorador", Icons.Filled.Public, "Explorador", "Leíste cómics de 5 editoriales distintas.",
                       publishers >= 5, if (publishers >= 5) null else "$publishers de 5"))
        val goal = ReadingGoal.goal()
        val thisYear = stats.reads(ReadingStats.thisYear).size
        list.add(Medal("meta", Icons.Filled.TrackChanges, "Meta cumplida", "Llegaste a tu meta de cómics del año.",
                       goal > 0 && thisYear >= goal,
                       if (goal == 0) "Poné una meta en Estadísticas" else if (thisYear >= goal) null else "$thisYear de $goal"))
        if (route != null) {
            list.add(Medal("era", Icons.Filled.Map, "Primera era", "Completaste lo esencial de una era en Rutas.",
                           route.medals >= 1, if (route.medals >= 1) "${route.medals} eras completas" else null))
            list.add(Medal("ruta", Icons.Filled.Flag, "Ruta completa", "Leíste todo lo esencial de una ruta.", route.routesDone >= 1))
        }
        return list
    }

    /** Las medallas de las historias que empezaste: primero las ganadas (de mayor a menor nivel). */
    fun stories(): List<Medal> {
        val read = GuideProgress.readSet()
        if (read.isEmpty()) return emptyList()
        return RouteStories.withMedal.map { it to StoryProgress(it, read) }.filter { it.second.read[2] > 0 }
            .sortedWith(compareByDescending<Pair<RouteStory, StoryProgress>> { it.second.level }
                            .thenByDescending { it.second.read[2].toDouble() / maxOf(it.second.total, 1) })
            .map { (story, progress) -> StoryMedals.medal(story, progress.level, progress.nextText) }
    }
}

// MARK: - Favoritos

enum class FavoriteKind(val raw: String, val label: String, val plural: String) {
    SERIES("series", "Serie", "Series"), PERSON("person", "Autor", "Autores"), CHARACTER("character", "Personaje", "Personajes")
}

data class FavoriteItem(val kind: FavoriteKind, val cvID: Int, val name: String, val image: String? = null) {
    val key get() = "${kind.raw}-$cvID"
    fun toJson() = JSONObject().put("kind", kind.raw).put("cvID", cvID).put("name", name).apply { image?.let { put("image", it) } }
}

/** Hasta 4 favoritos (series, autores o personajes), guardados solo en el teléfono. */
object ProfileFavorites {
    const val LIMIT = 4
    private const val KEY = "profile.favorites"
    val items = mutableStateListOf<FavoriteItem>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val array = JSONArray(Settings.prefs.getString(KEY, "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val kind = FavoriteKind.entries.firstOrNull { it.raw == o.optString("kind") } ?: continue
                items.add(FavoriteItem(kind, o.getInt("cvID"), o.optString("name"), o.optString("image").takeIf { it.isNotEmpty() }))
            }
        }
    }

    private fun save() {
        Settings.prefs.edit().putString(KEY, JSONArray(items.map { it.toJson() }).toString()).apply()
        AccountProgress.changed()
    }

    /** Lo que llegó de tu cuenta (otro teléfono). */
    fun restore(list: List<FavoriteItem>) {
        load()
        items.clear()
        items.addAll(list.take(LIMIT))
        save()
    }

    fun contains(item: FavoriteItem) = items.any { it.key == item.key }
    val isFull get() = items.size >= LIMIT

    fun toggle(item: FavoriteItem) {
        if (contains(item)) items.removeAll { it.key == item.key } else if (!isFull) items.add(item)
        save()
    }

    fun remove(key: String) { items.removeAll { it.key == key }; save() }

    data class Candidate(val item: FavoriteItem, val count: Int)

    /** Para elegir: lo que aparece en tus listas y tus archivos (lo que más se repite primero). */
    fun candidates(kind: FavoriteKind): List<Candidate> {
        val found = LinkedHashMap<Int, Candidate>()
        fun add(id: Int, name: String, image: String?) {
            if (id <= 0) return
            val c = found[id]
            found[id] = if (c == null) Candidate(FavoriteItem(kind, id, name, image), 1)
                        else c.copy(item = if (c.item.image == null) c.item.copy(image = image) else c.item, count = c.count + 1)
        }
        RealLibrary.entries.values.forEach { e ->
            when (kind) {
                FavoriteKind.SERIES -> {
                    if (e.kind == EntryKind.SERIES) add(e.id, e.title, e.coverURL)
                    if (e.isIssue) e.series?.let { add(it.id, it.name, null) }
                }
                FavoriteKind.PERSON -> e.writers.forEach { add(it.id, it.name, null) }
                FavoriteKind.CHARACTER -> e.characters.forEach { add(it.id, it.name, null) }
            }
        }
        if (kind == FavoriteKind.SERIES) {
            Library.comics.forEach { c -> c.cvSeriesID?.let { add(it, c.cvSeriesName ?: c.displayTitle, null) } }
        } else {
            // Los personajes y autores de las series que tenés (ficha de cada serie, guardada en el teléfono).
            yourSeries().forEach { series ->
                val cast = SeriesCast.saved[series] ?: return@forEach
                (if (kind == FavoriteKind.CHARACTER) cast.characters else cast.people).forEach { add(it.first, it.second, null) }
            }
        }
        return found.values.sortedWith(compareByDescending<Candidate> { it.count }.thenBy { it.item.name })
    }

    /** Las series de tus listas, de los números de tus listas y de tu Biblioteca (las que más aparecen primero). */
    fun yourSeries(): List<Int> = candidates(FavoriteKind.SERIES).map { it.item.cvID }

    /** Completa las fotos y tapas que faltan (una consulta a Comic Vine por tipo). */
    suspend fun loadImages() {
        if (!Settings.hasComicVine) return
        val missing = items.filter { it.image == null }
        if (missing.isEmpty()) return
        val images = HashMap<String, String>()
        val people = missing.filter { it.kind == FavoriteKind.PERSON }.map { it.cvID }
        if (people.isNotEmpty()) runCatching { ComicVine.people(people) }.getOrNull()?.forEach { p ->
            (p.image?.medium ?: p.image?.small)?.let { images["person-${p.id}"] = it }
        }
        val characters = missing.filter { it.kind == FavoriteKind.CHARACTER }.map { it.cvID }
        if (characters.isNotEmpty()) runCatching { ComicVine.characters(characters) }.getOrNull()?.forEach { c ->
            (c.image?.medium ?: c.image?.small)?.let { images["character-${c.id}"] = it }
        }
        val series = missing.filter { it.kind == FavoriteKind.SERIES }.map { it.cvID }
        if (series.isNotEmpty()) runCatching { ComicVine.volumes(series) }.getOrNull()?.forEach { v ->
            (v.image?.small ?: v.image?.medium)?.let { images["series-${v.id}"] = it }
        }
        if (images.isEmpty()) return
        for (i in items.indices) {
            val item = items[i]
            if (item.image == null) images[item.key]?.let { items[i] = item.copy(image = it) }
        }
        save()
    }
}

/** Personajes y autores principales de cada serie (de su ficha en Comic Vine), en `cache/series-elenco.json`.
 *  Se piden como mucho 10 series por vez. */
object SeriesCast {
    class Cast(val characters: List<Pair<Int, String>>, val people: List<Pair<Int, String>>, val date: Long)

    val saved = androidx.compose.runtime.mutableStateMapOf<Int, Cast>()
    var loading by mutableStateOf(false)
        private set
    private var loaded = false
    private val file get() = java.io.File(AppFiles.cache, "series-elenco.json")

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val o = JSONObject(file.readText())
            fun list(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { i -> a!!.getJSONArray(i).let { it.getInt(0) to it.getString(1) } }
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                saved[k.toInt()] = Cast(list(e.optJSONArray("c")), list(e.optJSONArray("p")), e.optLong("t"))
            }
        }
    }

    /** Pide la ficha de las series que todavía no tienen elenco (o que tienen más de 30 días). */
    suspend fun fill(series: List<Int>) {
        load()
        if (loading || !Settings.hasComicVine) return
        val old = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        val missing = series.filter { id -> id > 0 && (saved[id]?.let { it.date < old } ?: true) }.take(10)
        if (missing.isEmpty()) return
        loading = true
        try {
            for (id in missing) {
                val detail = runCatching { ComicVine.series(id) }.getOrNull() ?: continue
                fun top(list: List<CVCountRef>, limit: Int) =
                    list.sortedByDescending { it.count }.take(limit).mapNotNull { r -> r.name?.let { r.id to it } }
                saved[id] = Cast(top(detail.characterCredits, 12), top(detail.personCredits, 8), System.currentTimeMillis())
                save()
            }
        } finally {
            loading = false
        }
    }

    fun ensureLoaded() = load()

    private fun save() {
        runCatching {
            val o = JSONObject()
            fun arr(l: List<Pair<Int, String>>) = JSONArray(l.map { JSONArray().put(it.first).put(it.second) })
            saved.forEach { (k, v) -> o.put("$k", JSONObject().put("c", arr(v.characters)).put("p", arr(v.people)).put("t", v.date)) }
            file.writeText(o.toString())
        }
    }
}

// MARK: - Piezas del Perfil

@Composable
fun StatBox(value: String, label: String, modifier: Modifier = Modifier, detail: String? = null) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(cardColor()).border(cardBorder(), RoundedCornerShape(12.dp))
               .padding(10.dp)) {
        Text(value, color = AppColors.ink, fontWeight = FontWeight.Black, style = titleStyle(MaterialTheme.typography.titleLarge), maxLines = 1)
        Text(label, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 2)
        if (detail != null) Text(detail, color = AppColors.accent, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** Aro de avance (meta del año). */
@Composable
fun GoalRing(progress: Float, modifier: Modifier = Modifier) {
    val track = AppColors.line
    val accent = AppColors.accent
    Canvas(modifier) {
        val stroke = 8.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        drawArc(accent, -90f, 360f * progress.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Fila de favoritos en el Perfil. */
@Composable
fun FavoritesShowcase(onEdit: () -> Unit) {
    ProfileFavorites.load()
    val items = ProfileFavorites.items.toList()
    LaunchedEffect(items.joinToString(",") { it.key }) { ProfileFavorites.loadImages() }
    Column {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Favoritos", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onEdit) { Text(if (items.isEmpty()) "Elegir" else "Editar", color = AppColors.accent, fontWeight = FontWeight.SemiBold) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (index in 0 until ProfileFavorites.LIMIT) {
                val item = items.getOrNull(index)
                if (item == null) {
                    Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, AppColors.line, RoundedCornerShape(10.dp)).clickable(onClick = onEdit)
                            .semantics { contentDescription = "Agregar un favorito" },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, null, tint = AppColors.ink2)
                    }
                } else {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable {
                        when (item.kind) {
                            FavoriteKind.SERIES -> Nav.push(Route.Series(item.cvID, item.name))
                            FavoriteKind.PERSON -> Nav.push(Route.Person(item.cvID, item.name))
                            FavoriteKind.CHARACTER -> Nav.push(Route.Character(item.cvID, item.name))
                        }
                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (item.kind == FavoriteKind.SERIES) {
                            RemoteCover(item.image, Modifier.fillMaxWidth())
                        } else {
                            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                                RemoteCircle(item.image, item.name, 64.dp)
                            }
                        }
                        Text(item.name, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium,
                             maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                             modifier = Modifier.padding(top = 5.dp))
                        Text(item.kind.label, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (items.isEmpty()) {
            Text("Elegí hasta 4 series, autores o personajes para mostrar acá.", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** Elegir los favoritos (hoja de abajo). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesEditor(onDismiss: () -> Unit) {
    var kind by remember { mutableStateOf(FavoriteKind.SERIES) }
    var query by remember { mutableStateOf("") }
    var webResults by remember { mutableStateOf<List<Pair<FavoriteItem, String>>>(emptyList()) }
    var webSearching by remember { mutableStateOf(false) }
    var webFailed by remember { mutableStateOf(false) }
    SeriesCast.ensureLoaded()
    val all = ProfileFavorites.candidates(kind)
    val trimmed = query.trim()
    val shown = if (trimmed.isEmpty()) all else all.filter { it.item.name.contains(trimmed, ignoreCase = true) }
    val shownKeys = shown.map { it.item.key }.toSet()
    val fromWeb = webResults.filter { it.first.key !in shownKeys }
    LaunchedEffect(kind) { if (kind != FavoriteKind.SERIES) SeriesCast.fill(ProfileFavorites.yourSeries()) }
    LaunchedEffect(kind, trimmed) {
        webFailed = false
        if (trimmed.length < 3 || !Settings.hasComicVine) { webResults = emptyList(); webSearching = false; return@LaunchedEffect }
        webSearching = true
        kotlinx.coroutines.delay(600)
        val resource = when (kind) { FavoriteKind.SERIES -> "volume"; FavoriteKind.PERSON -> "person"; FavoriteKind.CHARACTER -> "character" }
        val result = runCatching { ComicVine.searchPage(trimmed, resource, 1).first }
        webResults = result.getOrDefault(emptyList()).mapNotNull { r ->
            val name = r.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val image = if (kind == FavoriteKind.SERIES) (r.image?.small ?: r.image?.medium) else (r.image?.medium ?: r.image?.small)
            val detail = listOfNotNull(r.realName?.takeIf { it.isNotBlank() && it != name }, r.startYear?.takeIf { it.isNotBlank() }, r.publisher?.name)
                .joinToString(" · ")
            FavoriteItem(kind, r.id, name, image) to detail
        }
        webFailed = result.isFailure
        webSearching = false
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.card) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Text("Favoritos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = AppColors.ink)
                Text("Tus favoritos (${ProfileFavorites.items.size} de ${ProfileFavorites.LIMIT})", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            items(ProfileFavorites.items.toList(), key = { "fav-" + it.key }) { item ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, color = AppColors.ink)
                        Text(item.kind.label, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.IconButton(onClick = { ProfileFavorites.remove(item.key) }) {
                        Icon(Icons.Filled.RemoveCircle, "Sacar ${item.name}", tint = Color(0xFFE53935))
                    }
                }
            }
            item {
                Box(Modifier.padding(top = 10.dp)) { ChoiceChips(FavoriteKind.entries, kind, { it.plural }) { kind = it } }
                OutlinedTextField(query, { query = it }, singleLine = true, colors = fieldColors(),
                                  placeholder = { Text(when (kind) { FavoriteKind.CHARACTER -> "Buscar personajes"; FavoriteKind.PERSON -> "Buscar autores"; else -> "Buscar series" }) },
                                  modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                Text(if (ProfileFavorites.isFull) "Ya tenés ${ProfileFavorites.LIMIT}. Sacá uno para elegir otro."
                     else "Salen de tus listas, tu Biblioteca y las series que tenés. Si no está, escribí su nombre para buscarlo en Comic Vine.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
            if (trimmed.length >= 3) {
                item {
                    Text("En Comic Vine", color = AppColors.ink2, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium,
                         modifier = Modifier.padding(top = 10.dp))
                    val note = when {
                        !Settings.hasComicVine -> "Cargá tu clave de Comic Vine para buscar más."
                        webSearching && fromWeb.isEmpty() -> "Buscando en Comic Vine…"
                        webFailed -> "No se pudo buscar en Comic Vine."
                        fromWeb.isEmpty() -> "Comic Vine no encontró otros."
                        else -> null
                    }
                    if (note != null) Text(note, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                }
                items(fromWeb, key = { "web-" + it.first.key }) { (item, detail) -> FavoriteRow(item, detail = detail) }
            }
            item {
                Text("De tus cómics", color = AppColors.ink2, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium,
                     modifier = Modifier.padding(top = 10.dp))
                if (SeriesCast.loading && kind != FavoriteKind.SERIES) {
                    Text(if (kind == FavoriteKind.CHARACTER) "Sumando los personajes de tus series…" else "Sumando los autores de tus series…",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
                } else if (shown.isEmpty()) {
                    Text(if (all.isEmpty()) when (kind) {
                        FavoriteKind.SERIES -> "Todavía no hay series en tus listas ni en tu Biblioteca."
                        FavoriteKind.PERSON -> "Todavía no hay autores de tus cómics. Escribí un nombre para buscarlo en Comic Vine."
                        FavoriteKind.CHARACTER -> "Todavía no hay personajes de tus cómics. Escribí un nombre para buscarlo en Comic Vine."
                    } else "No hay coincidencias en tus cómics.", color = AppColors.ink2, modifier = Modifier.padding(vertical = 8.dp))
                }
            }
            items(shown, key = { "cand-" + it.item.key }) { candidate -> FavoriteRow(candidate.item, count = candidate.count) }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@Composable
private fun FavoriteRow(item: FavoriteItem, count: Int? = null, detail: String? = null) {
    val chosen = ProfileFavorites.contains(item)
    val enabled = chosen || !ProfileFavorites.isFull
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { ProfileFavorites.toggle(item) }.padding(vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(item.name, color = if (enabled) AppColors.ink else AppColors.ink2)
            if (!detail.isNullOrBlank()) Text(detail, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                              overflow = TextOverflow.Ellipsis)
        }
        if (count != null) Text("$count", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp))
        Icon(if (chosen) Icons.Filled.CheckCircle else Icons.Outlined.Circle, null,
             tint = if (chosen) AppColors.accent else AppColors.ink2)
    }
}

// MARK: - Estadísticas

@Composable
fun ProfileStatsScreen() {
    var allTime by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf(false) }
    val stats = ReadingStats.current()
    val year = if (allTime) null else ReadingStats.thisYear
    val reads = stats.reads(year)
    BackBar("Estadísticas") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp)) {
        ChoiceChips(listOf(false, true), allTime, { if (it) "Siempre" else "En ${ReadingStats.thisYear}" }) { allTime = it }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox(ReadingStats.number(reads.size), "Cómics leídos", Modifier.weight(1f))
                StatBox(ReadingStats.number(stats.pages(year)), "Páginas", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox(ReadingStats.hoursText(stats.seconds(year)), "Horas leyendo", Modifier.weight(1f))
                StatBox("${stats.longestStreak(year)}", "Racha más larga (días)", Modifier.weight(1f),
                        detail = stats.currentStreak.takeIf { it > 0 }?.let { "Ahora: $it días seguidos" })
            }
        }
        if (!allTime) GoalCard(reads.size) { editingGoal = true }
        SectionTitle("Últimas 18 semanas")
        ReadingHeatmap(stats)
        ReadingStats.TopKind.entries.forEach { kind ->
            val all = stats.top(kind, year, Int.MAX_VALUE)
            if (all.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionTitle(kind.title) }
                    if (all.size > 5) TextButton(onClick = { Nav.push(Route.StatsTop(kind, year)) },
                                                 modifier = Modifier.semantics { contentDescription = "Ver todos: ${kind.title}" }) {
                        Text("Ver todos (${all.size})", color = AppColors.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
                TopList(kind, all.take(5))
            }
        }
        Text("Cuentan los números que están en Leído en tus listas y tus archivos terminados. Las páginas y las horas salen del historial de lectura (tus archivos y Marvel Comics; lo que leíste en Marvel antes de la 0.19.4 cuenta como leído, pero sus páginas y su tiempo no se habían guardado). La serie, los guionistas y los personajes que falten se completan solos con Comic Vine, de a poco, cada vez que abrís esta pantalla.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 22.dp, bottom = 24.dp))
    }
    if (editingGoal) GoalDialog { editingGoal = false }
    LaunchedEffect(Unit) { RealLibrary.completeMissing() }
}

/** "Ver todos": la lista completa de series, guionistas, personajes o editoriales. */
@Composable
fun StatsTopScreen(kind: ReadingStats.TopKind, year: Int?) {
    val items = ReadingStats.current().top(kind, year, Int.MAX_VALUE)
    val most = items.firstOrNull()?.count ?: 1
    BackBar(kind.title) { Nav.pop() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(if (year == null) "Siempre" else "En $year", color = AppColors.ink2) }
        items(items.size, key = { items[it].key }) { index -> TopRow(kind, index, items[index], most) }
    }
}

@Composable
private fun GoalCard(done: Int, onEdit: () -> Unit) {
    val goal = ReadingGoal.goal()
    Box(Modifier.padding(top = 12.dp)) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                    GoalRing(if (goal > 0) done.toFloat() / goal else 0f, Modifier.fillMaxSize())
                    Text(if (goal > 0) "${minOf(100, done * 100 / goal)}%" else "–", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
                         style = MaterialTheme.typography.labelMedium)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Meta de ${ReadingStats.thisYear}", color = AppColors.ink, fontWeight = FontWeight.Bold)
                    Text(if (goal > 0) (if (done >= goal) "¡Cumplida! $done de $goal cómics." else "$done de $goal cómics. Te faltan ${goal - done}.")
                         else "Ponete una meta de cómics para este año.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = onEdit) { Text(if (goal > 0) "Cambiar" else "Poner", color = AppColors.accent) }
            }
        }
    }
}

@Composable
private fun GoalDialog(onDismiss: () -> Unit) {
    val current = ReadingGoal.goal()
    var value by remember { mutableStateOf(if (current > 0) current else 24) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.card,
        title = { Text("Meta de ${ReadingStats.thisYear}", color = AppColors.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { value = maxOf(1, value - if (value <= 20) 1 else 5) }) { Text("−", color = AppColors.ink) }
                    Text("$value cómics", color = AppColors.ink, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                         style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { value = minOf(1000, value + if (value < 20) 1 else 5) }) { Text("+", color = AppColors.ink) }
                }
                ChoiceChips(listOf(12, 24, 52, 100), value, { "$it" }) { value = it }
                Text("12 es uno por mes, 52 uno por semana.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { ReadingGoal.set(value); onDismiss() }) { Text("Guardar", color = AppColors.accent) } },
        dismissButton = {
            Row {
                if (current > 0) TextButton(onClick = { ReadingGoal.set(0); onDismiss() }) { Text("Sacar la meta", color = Color(0xFFE53935)) }
                TextButton(onClick = onDismiss) { Text("Cancelar", color = AppColors.ink2) }
            }
        },
    )
}

/** Calendario de las últimas 18 semanas: más color = más minutos leídos ese día. */
@Composable
fun ReadingHeatmap(stats: ReadingStats) {
    val weeks = 18
    val today = LocalDate.now()
    val first = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks((weeks - 1).toLong())
    val minutes = stats.minutesByDay
    val active = stats.activeDays
    val count = (0 until weeks * 7).map { first.plusDays(it.toLong()) }.count { !it.isAfter(today) && it in active }
    val accent = AppColors.accent
    val empty = AppColors.line.copy(alpha = 0.6f)
    fun color(m: Double?): Color = when {
        m == null -> Color.Transparent
        m < 0.5 -> empty
        m < 15 -> accent.copy(alpha = 0.3f)
        m < 45 -> accent.copy(alpha = 0.55f)
        m < 90 -> accent.copy(alpha = 0.8f)
        else -> accent
    }
    Card {
        Row(Modifier.fillMaxWidth().semantics { contentDescription = "Leíste $count días en las últimas $weeks semanas" },
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (week in 0 until weeks) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (weekday in 0 until 7) {
                        val date = first.plusDays((week * 7 + weekday).toLong())
                        val m = if (date.isAfter(today)) null else minutes[date] ?: if (date in active) 1.0 else 0.0
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(3.dp)).background(color(m)))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$count días con lectura", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text("Menos", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
            listOf(0.0, 5.0, 20.0, 50.0, 100.0).forEach { Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color(it))) }
            Text("Más", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Lo que más leés, con una barrita. */
@Composable
private fun TopList(kind: ReadingStats.TopKind, items: List<ReadingStats.Count>) {
    val most = items.firstOrNull()?.count ?: 1
    Card { items.forEachIndexed { index, item -> TopRow(kind, index, item, most) } }
}

@Composable
private fun TopRow(kind: ReadingStats.TopKind, index: Int, item: ReadingStats.Count, most: Int) {
    val id = item.refID
    val click: (() -> Unit)? = when {
        id != null && kind == ReadingStats.TopKind.SERIES -> { { Nav.push(Route.Series(id, item.name)) } }
        id != null && kind == ReadingStats.TopKind.WRITERS -> { { Nav.push(Route.Person(id, item.name)) } }
        id != null && kind == ReadingStats.TopKind.CHARACTERS -> { { Nav.push(Route.Character(id, item.name)) } }
        else -> null
    }
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().let { if (click != null) it.clickable(onClick = click) else it }) {
        Text("${index + 1}", color = AppColors.ink2, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
             modifier = Modifier.widthIn(min = 24.dp).padding(end = 6.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, color = AppColors.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth(item.count.toFloat() / maxOf(most, 1)).height(5.dp).clip(CircleShape).background(AppColors.accent.copy(alpha = 0.8f)))
        }
        Text("${item.count}", color = AppColors.ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
    }
}

// MARK: - Medallas

/** La medalla que elegiste para mostrar en tu perfil (la ven tus amigos si compartís tus estadísticas). */
object FeaturedMedal {
    private const val KEY = "profile.featuredMedal"
    var id by mutableStateOf<String?>(null)
        private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        id = Settings.prefs.getString(KEY, null)
    }

    fun set(newID: String?) {
        load()
        id = newID
        Settings.prefs.edit().putString(KEY, newID).apply()
        AccountProgress.changed()
        AppFiles.scope.launch { SharedStatsStore.sync() }
    }

    /** Lo que llegó de tu cuenta (otro teléfono). */
    fun restore(newID: String?) {
        load()
        id = newID
        Settings.prefs.edit().putString(KEY, newID).apply()
    }

    /** La medalla elegida, solo si la seguís teniendo. */
    fun medal(medals: List<Medal>): Medal? {
        load()
        val wanted = id ?: return null
        if (wanted.startsWith(StoryMedals.PREFIX)) return Medals.stories().firstOrNull { it.id == wanted && it.earned }
        return medals.firstOrNull { it.id == wanted && it.earned }
    }
}

@Composable
fun MedalsScreen() {
    val score = GuideProgress.total(GuideProgress.readSet())
    val medals = Medals.all(ReadingStats.current(), score)
    FeaturedMedal.load()
    var choosing by remember { mutableStateOf<Medal?>(null) }
    var openStory by remember { mutableStateOf<RouteStory?>(null) }
    val stories = Medals.stories()
    BackBar("Medallas") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
           verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${medals.count { it.earned }} de ${medals.size} medallas", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
             style = MaterialTheme.typography.titleMedium)
        if (medals.any { it.earned }) {
            Text("Tocá una medalla ganada para mostrarla en tu perfil.", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        }
        medals.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { medal ->
                    val tap = if (medal.earned) Modifier.clip(RoundedCornerShape(14.dp)).clickable { choosing = medal } else Modifier
                    MedalCard(medal, Modifier.weight(1f).then(tap), featured = FeaturedMedal.id == medal.id)
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        SectionTitle("Historias de las rutas")
        Text("Cada historia tiene una medalla con tres niveles: La historia, Completa y Todo. Ganaste ${stories.count { it.earned }} de ${RouteStories.withMedal.size}.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        stories.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { medal ->
                    MedalCard(medal, Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { openStory = StoryMedals.storyOf(medal) },
                              featured = medal.earned && FeaturedMedal.id == medal.id)
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("Las medallas salen de lo que leés en la app (tus listas, tus archivos y el historial) y de las Rutas. La que elegís para tu perfil (y las demás, si compartís tus estadísticas) la ven tus amigos de la comunidad.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
    }
    openStory?.let { StoryMedalSheet(it, null) { openStory = null } }
    choosing?.let { medal ->
        val isFeatured = FeaturedMedal.id == medal.id
        AlertDialog(
            onDismissRequest = { choosing = null }, containerColor = AppColors.card,
            title = { Text(medal.title, color = AppColors.ink) },
            text = { Text("Se ve al lado de tu nombre en tu perfil, y tus amigos la ven en el tuyo.", color = AppColors.ink2) },
            confirmButton = {
                TextButton(onClick = { FeaturedMedal.set(if (isFeatured) null else medal.id); choosing = null }) {
                    Text(if (isFeatured) "Sacar de mi perfil" else "Mostrar en mi perfil",
                         color = if (isFeatured) AppColors.danger else AppColors.accent)
                }
            },
            dismissButton = { TextButton(onClick = { choosing = null }) { Text("Cancelar", color = AppColors.ink2) } },
        )
    }
}

/** Cada medalla con sus propios colores (claro → oscuro, para la gema), los mismos que en el iPhone. */
val Medal.colors: List<Color>
    get() {
        val pair = when (id) {
            "leidos-1" -> 0xFF93C5FD to 0xFF3B82F6
            "leidos-10" -> 0xFF60A5FA to 0xFF1D4ED8
            "leidos-50" -> 0xFFA5B4FC to 0xFF6D28D9
            "leidos-100" -> 0xFFD8B4FE to 0xFF9333EA
            "leidos-250" -> 0xFFF9A8D4 to 0xFFDB2777
            "leidos-500" -> 0xFFFDE68A to 0xFFF59E0B
            "racha-3" -> 0xFFFDBA74 to 0xFFF97316
            "racha-7" -> 0xFFFDBA74 to 0xFFEF4444
            "racha-30" -> 0xFFFCA5A5 to 0xFFDC2626
            "maraton" -> 0xFF86EFAC to 0xFF16A34A
            "noche" -> 0xFFA5B4FC to 0xFF7C3AED
            "manana" -> 0xFFFDE68A to 0xFFF97316
            "serie" -> 0xFF5EEAD4 to 0xFF0D9488
            "comentarista" -> 0xFFF9A8D4 to 0xFFDB2777
            "critico" -> 0xFFFDE68A to 0xFFF59E0B
            "explorador" -> 0xFF6EE7B7 to 0xFF059669
            "meta" -> 0xFFFCA5A5 to 0xFFE11D48
            "era" -> 0xFFC4B5FD to 0xFF7C3AED
            "ruta" -> 0xFFFDBA74 to 0xFFEA580C
            else -> if (level != null) StoryMedals.colors(id) else 0xFFC4B5FD to 0xFFDB2777
        }
        return listOf(Color(pair.first), Color(pair.second))
    }

/** 1 = gema sola, 2 = marco de bronce, 3 = plata, 4 = oro con gema doble, 5 = gema estrella en oro con rayos,
 *  6 = diamante arcoíris en platino con corona (igual que en el iPhone).
 *  Las de historias: La historia = bronce, Completa = plata, Todo = oro. */
val Medal.tier: Int
    get() = if (level != null) level + 1 else when (id) {
        "leidos-1" -> 1
        "leidos-10", "racha-3", "noche", "manana" -> 2
        "leidos-50", "racha-7", "maraton", "serie", "comentarista", "critico", "explorador" -> 3
        "leidos-100", "meta", "era" -> 4
        "leidos-250", "racha-30" -> 5
        "leidos-500", "ruta" -> 6
        else -> 3
    }

@Composable
private fun MedalCard(medal: Medal, modifier: Modifier, featured: Boolean = false) {
    val colors = medal.colors
    val shape = RoundedCornerShape(14.dp)
    val tinted = if (medal.earned)
        Modifier.background(Brush.verticalGradient(listOf(colors[0].copy(alpha = 0.22f), colors[1].copy(alpha = 0.05f))))
            .border(1.5.dp, Brush.linearGradient(listOf(colors[0].copy(alpha = 0.9f), colors[1].copy(alpha = 0.5f))), shape)
    else Modifier.border(cardBorder(), shape)
    Column(modifier.heightIn(min = 180.dp).clip(shape).background(cardColor()).then(tinted).padding(12.dp)
               .semantics(mergeDescendants = true) {},
           horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MedalBadge(medal, 84.dp)
        Text(medal.title, color = if (medal.earned) AppColors.ink else AppColors.ink2, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(medal.detail, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        medal.progress?.let { Text(it, color = colors[1], style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                                   textAlign = TextAlign.Center) }
        Spacer(Modifier.weight(1f, fill = false))
        if (featured) {
            Text("★ En tu perfil", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold,
                 modifier = Modifier.clip(CircleShape).background(Brush.horizontalGradient(colors)).padding(horizontal = 10.dp, vertical = 3.dp))
        } else if (medal.earned) {
            Text("Ganada", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold,
                 modifier = Modifier.clip(CircleShape).background(Brush.horizontalGradient(colors)).padding(horizontal = 10.dp, vertical = 3.dp))
        } else {
            Text("Todavía no", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** La medalla: una joya tallada que mejora con su nivel ([Medal.tier]). Sin ganar: gris, con marco y remaches. */
@Composable
fun MedalBadge(medal: Medal, size: androidx.compose.ui.unit.Dp) {
    val tier = if (medal.earned) medal.tier else 0
    val colors = medal.colors
    Box(Modifier.size(size, size * MedalArt.HEIGHT / MedalArt.WIDTH), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val k = this.size.width / MedalArt.WIDTH
            translate(this.size.width / 2, this.size.height / 2) {
                scale(k, k, pivot = Offset.Zero) { MedalArt.draw(this, tier, colors[0], colors[1]) }
            }
        }
        Icon(medal.icon, null,
             tint = when { tier == 6 -> colors[1]; medal.earned -> Color.White; else -> Color(0xFFA3A8B5) },
             modifier = Modifier.size(size * (if (tier == 5) 0.17f else 0.23f)))
    }
}

/** El dibujo de las medallas (como `MedalArt` del iPhone): de -80 a 80 de ancho y -84 a 84 de alto, centro en 0,0. */
object MedalArt {
    const val WIDTH = 160f
    const val HEIGHT = 168f
    private val BRONZE = listOf(Color(0xFFF6D2B0), Color(0xFFB0703C), Color(0xFF6E3F1C))
    private val SILVER = listOf(Color(0xFFFFFFFF), Color(0xFFC3CAD6), Color(0xFF6B7584))
    private val GOLD = listOf(Color(0xFFFFF4C2), Color(0xFFF2B705), Color(0xFF9A6A00))
    private val PLATINUM = listOf(Color(0xFFFFFFFF), Color(0xFFDDE4EE), Color(0xFF7D8797))
    private val GRAY_METAL = listOf(Color(0xFF9AA0AD), Color(0xFF5B606C), Color(0xFF3A3E48))

    fun draw(d: DrawScope, tier: Int, a: Color, b: Color) = with(d) {
        when (tier) {
            0 -> { frame(GRAY_METAL, 50f, true); jewel(Color(0xFF7A7F8E), Color(0xFF3F4350), 42f, bright = false) }
            1 -> { glow(b, 48f); jewel(a, b, 44f); sparkle(Offset(30f, -34f), 6f) }
            2 -> { glow(b, 50f); frame(BRONZE, 50f, false); jewel(a, b, 42f); sparkle(Offset(30f, -34f), 6f) }
            3 -> { glow(b, 52f); frame(SILVER, 50f, true); jewel(a, b, 42f); sparkle(Offset(30f, -34f), 6f); sparkle(Offset(-36f, 30f), 4f) }
            4 -> {
                glow(b, 60f); frame(GOLD, 52f, true); jewel(a, b, 44f); jewel(b, a, 24f)
                sparkle(Offset(32f, -36f), 6f); sparkle(Offset(-38f, 30f), 4f)
            }
            5 -> {
                rays(b, 12, 74f, 5f); glow(b, 60f)
                val outer = (0 until 12).map { point(-90f + it * 30f, if (it % 2 == 0) 66f else 46f) }
                drawPath(polygon(outer), metal(GOLD, 66f))
                drawPath(polygon(outer), GOLD[2], style = Stroke(1.3f, join = StrokeJoin.Round))
                val inner = (0 until 12).map { point(-90f + it * 30f, if (it % 2 == 0) 56f else 40f) }
                drawPath(polygon(inner), Brush.linearGradient(listOf(a, b), Offset(-56f, -56f), Offset(56f, 56f)))
                val shades = listOf(.35f, .2f, .05f, -.1f, -.2f, -.25f, -.2f, -.1f, .05f, .2f, .3f, .4f)
                for (k in 0 until 12) drawPath(polygon(listOf(Offset.Zero, inner[k], inner[(k + 1) % 12])), shade(shades[k]))
                drawPath(polygon(inner), Color.White, style = Stroke(1.4f, join = StrokeJoin.Round))
                jewel(a, b, 22f)
                sparkle(Offset(36f, -40f), 6f); sparkle(Offset(-42f, 34f), 4f)
            }
            else -> {
                rays(Color.White, 16, 80f, 3f)
                drawCircle(Brush.radialGradient(0.4f to Color(0xE6C7F9FF), 0.7f to Color(0x66F0ABFC), 1f to Color(0x00F0ABFC),
                                                center = Offset.Zero, radius = 66f), radius = 66f, center = Offset.Zero)
                frame(PLATINUM, 54f, true)
                val v = hexagon(45f); val t = hexagon(23f)
                val rainbow = listOf(0xFFFFE4F3, 0xFFC7F9FF, 0xFFFFF6C2, 0xFFD9CCFF, 0xFFC9FFE0, 0xFFFFD6E0).map { Color(it) }
                drawPath(polygon(v), Brush.linearGradient(rainbow, Offset(-45f, -45f), Offset(45f, 45f)))
                val tints = listOf(0xFFFBCFE8, 0xFFBAE6FD, 0xFFFEF08A, 0xFFDDD6FE, 0xFFBBF7D0, 0xFFFECACA).map { Color(it) }
                for (k in 0 until 6) {
                    drawPath(polygon(listOf(v[k], v[(k + 1) % 6], t[(k + 1) % 6], t[k])), tints[k].copy(alpha = 0.55f))
                    drawPath(polygon(listOf(v[k], t[(k + 1) % 6], t[k])), Color.White.copy(alpha = 0.35f))
                }
                drawPath(polygon(t), Color.White.copy(alpha = 0.85f))
                drawPath(polygon(v), Color.White, style = Stroke(1.8f))
                crown(PLATINUM, a, b, -66f, 1.3f)
                sparkle(Offset(36f, -38f), 7f); sparkle(Offset(-40f, 30f), 5f); sparkle(Offset(42f, 26f), 3.5f)
            }
        }
    }

    private fun point(deg: Float, r: Float, c: Offset = Offset.Zero): Offset {
        val rad = Math.toRadians(deg.toDouble())
        return Offset(c.x + r * kotlin.math.cos(rad).toFloat(), c.y + r * kotlin.math.sin(rad).toFloat())
    }
    private fun hexagon(r: Float, c: Offset = Offset.Zero) = (0 until 6).map { point(-90f + 60f * it, r, c) }
    private fun polygon(p: List<Offset>) = Path().apply { moveTo(p[0].x, p[0].y); p.drop(1).forEach { lineTo(it.x, it.y) }; close() }
    private fun shade(v: Float) = if (v > 0) Color.White.copy(alpha = v) else Color(0f, 0f, 0.12f, -v)
    private fun metal(t: List<Color>, r: Float) = Brush.linearGradient(0f to t[0], 0.5f to t[1], 1f to t[2], start = Offset(-r, -r), end = Offset(r, r))

    /** Gema hexagonal tallada: caras con luz y sombra, mesa en el centro y borde claro. */
    private fun DrawScope.jewel(a: Color, b: Color, r: Float, c: Offset = Offset.Zero, bright: Boolean = true) {
        val v = hexagon(r, c); val t = hexagon(r * 0.52f, c)
        val m = (0 until 6).map { k ->
            Offset(c.x + ((v[k].x - c.x) + (v[(k + 1) % 6].x - c.x)) / 2 * 0.78f, c.y + ((v[k].y - c.y) + (v[(k + 1) % 6].y - c.y)) / 2 * 0.78f)
        }
        val fill = Brush.radialGradient(listOf(a, b), center = Offset(c.x - r * 0.2f, c.y - r * 0.3f), radius = r * 1.3f)
        drawPath(polygon(v), fill)
        val light = listOf(.42f, .22f, 0f, -.25f, -.12f, .3f)
        for (k in 0 until 6) {
            val n = (k + 1) % 6
            drawPath(polygon(listOf(v[k], m[k], t[k])), shade(light[k]))
            drawPath(polygon(listOf(m[k], v[n], t[n])), shade(light[k] - .08f))
            drawPath(polygon(listOf(t[k], m[k], t[n])), shade(light[k] + .1f))
        }
        drawPath(polygon(t), fill, alpha = 0.85f)
        drawPath(polygon(listOf(t[5], t[0], t[1], c)), Color.White.copy(alpha = 0.28f))
        drawPath(polygon(v), Color.White.copy(alpha = if (bright) 0.9f else 0.3f), style = Stroke(1.4f, join = StrokeJoin.Round))
    }

    /** Marco hexagonal de metal, con remaches en las puntas. */
    private fun DrawScope.frame(t: List<Color>, r: Float, rivets: Boolean) {
        drawPath(polygon(hexagon(r)), metal(t, r))
        drawPath(polygon(hexagon(r)), t[2], style = Stroke(1.3f, join = StrokeJoin.Round))
        drawPath(polygon(hexagon(r - 4)), Color.White.copy(alpha = 0.55f), style = Stroke(1f))
        drawPath(polygon(hexagon(r - 7)), t[2].copy(alpha = 0.7f))
        if (!rivets) return
        for (k in 0 until 6) {
            val p = point(-90f + 60f * k, r - 5)
            drawCircle(metal(t, r), radius = 3.6f, center = p)
            drawCircle(t[2], radius = 3.6f, center = p, style = Stroke(0.8f))
        }
    }

    private fun DrawScope.glow(color: Color, r: Float) =
        drawCircle(Brush.radialGradient(0.45f to color.copy(alpha = 0.75f), 1f to color.copy(alpha = 0f), center = Offset.Zero, radius = r),
                   radius = r, center = Offset.Zero)

    private fun DrawScope.rays(color: Color, count: Int, r: Float, spread: Float) {
        val brush = Brush.radialGradient(listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0f)), center = Offset.Zero, radius = r)
        for (k in 0 until count) {
            val angle = k * 360f / count
            drawPath(polygon(listOf(Offset.Zero, point(angle - spread, r), point(angle + spread, r))), brush)
        }
    }

    private fun DrawScope.sparkle(c: Offset, s: Float) =
        drawPath(polygon((0 until 8).map { point(it * 45f, if (it % 2 == 0) s else s * 0.32f, c) }), Color.White)

    /** Corona de metal con una gemita arriba. */
    private fun DrawScope.crown(t: List<Color>, a: Color, b: Color, y: Float, s: Float) {
        translate(0f, y) {
            scale(s, s, pivot = Offset.Zero) {
                val shape = polygon(listOf(Offset(-16f, 8f), Offset(-12f, -8f), Offset(-5f, 1f), Offset(0f, -12f), Offset(5f, 1f), Offset(12f, -8f), Offset(16f, 8f)))
                drawPath(shape, metal(t, 16f))
                drawPath(shape, t[2], style = Stroke(1.2f, join = StrokeJoin.Round))
                drawRoundRect(metal(t, 16f), Offset(-16f, 6f), androidx.compose.ui.geometry.Size(32f, 5f), androidx.compose.ui.geometry.CornerRadius(1.5f))
                drawCircle(Color.White, 1.8f, Offset(-12f, -8f)); drawCircle(Color.White, 1.8f, Offset(12f, -8f))
                jewel(a, b, 4.2f, Offset(0f, -12f))
            }
        }
    }
}

// MARK: - Tu año en cómics

class YearSummary(stats: ReadingStats, val year: Int) {
    val count: Int
    val lines: List<Pair<String, String>>

    init {
        val reads = stats.reads(year)
        count = reads.size
        val result = mutableListOf(
            "Cómics leídos" to ReadingStats.number(count),
            "Páginas" to ReadingStats.number(stats.pages(year)),
            "Horas leyendo" to ReadingStats.hoursText(stats.seconds(year)),
        )
        val streak = stats.longestStreak(year)
        if (streak > 1) result.add("Racha más larga" to "$streak días")
        reads.filter { !it.undated }.groupingBy { ReadingStats.day(it.date).monthValue }.eachCount()
            .maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
            ?.let { result.add("Mes con más lecturas" to "${ReadingStats.monthName(it.key)} (${it.value})") }
        stats.top(ReadingStats.TopKind.SERIES, year, 1).firstOrNull()?.let { result.add("Serie más leída" to it.name) }
        stats.top(ReadingStats.TopKind.WRITERS, year, 1).firstOrNull()?.let { result.add("Guionista favorito" to it.name) }
        stats.top(ReadingStats.TopKind.CHARACTERS, year, 1).firstOrNull()?.let { result.add("Personaje que más viste" to it.name) }
        stats.top(ReadingStats.TopKind.PUBLISHERS, year, 1).firstOrNull()?.let { result.add("Editorial" to it.name) }
        reads.filter { it.rating != null }.maxWithOrNull(compareBy<ReadItem> { it.rating }.thenBy { it.date })
            ?.let { best -> result.add("Mejor puntuado" to "${best.title} · ${"★".repeat(best.rating ?: 0)}") }
        lines = result
    }

    val shareText get() = "Mi $year en cómics\n" + lines.joinToString("\n") { "${it.first}: ${it.second}" } + "\n\nCómic Unlimited"
}

@Composable
fun YearReviewScreen() {
    val context = LocalContext.current
    val stats = ReadingStats.current()
    var year by remember { mutableStateOf(ReadingStats.thisYear) }
    val summary = YearSummary(stats, year)
    BackBar("Tu año en cómics") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
           verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (stats.years.size > 1) ChoiceChips(stats.years, year, { "$it" }) { year = it }
        val accent = AppColors.accent
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                   .background(Brush.linearGradient(listOf(accent, Color(0xFF5C33BF)))).padding(22.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Mi $year en cómics", color = Color.White, fontWeight = FontWeight.Black, style = titleStyle(MaterialTheme.typography.titleLarge))
            Text("${ReadingStats.number(summary.count)} cómics leídos", color = Color.White, fontWeight = FontWeight.Black,
                 style = titleStyle(MaterialTheme.typography.headlineMedium))
            summary.lines.drop(1).forEach { (label, value) ->
                Column {
                    Text(label.uppercase(), color = Color.White.copy(alpha = 0.75f), fontWeight = FontWeight.ExtraBold,
                         style = MaterialTheme.typography.labelSmall)
                    Text(value, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text("Cómic Unlimited", color = Color.White.copy(alpha = 0.7f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        }
        if (summary.count == 0) {
            Text("Todavía no terminaste cómics en $year. Cuando termines uno (o lo marques como Leído), aparece acá.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        }
        SecondaryButton("Compartir", Icons.Filled.Share) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, summary.shareText)
            context.startActivity(Intent.createChooser(send, "Compartir"))
        }
        Spacer(Modifier.height(16.dp))
    }
}

// MARK: - Listas y comentarios

@Composable
fun ProfileListScreen(status: ReadStatus) {
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(0) }
    val all = RealLibrary.entries.values.filter { it.status == status }
    val filtered = if (query.isBlank()) all else all.filter { it.title.contains(query.trim(), ignoreCase = true) }
    val list = when (sort) {
        1 -> filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        2 -> filtered.sortedWith(compareByDescending<RealEntry> { it.rating ?: 0 }.thenByDescending { it.updated })
        else -> filtered.sortedByDescending { it.updated }
    }
    BackBar("${status.listTitle} (${all.size})") { Nav.pop() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        item {
            OutlinedTextField(query, { query = it }, placeholder = { Text("Buscar en la lista") }, singleLine = true,
                              colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            Box(Modifier.padding(vertical = 8.dp)) { ChoiceChips(listOf(0, 1, 2), sort, { listOf("Recientes", "A–Z", "Puntaje")[it] }) { sort = it } }
            if (list.isEmpty()) Text(if (query.isBlank()) "No hay nada en esta lista." else "No hay coincidencias.", color = AppColors.ink2)
        }
        items(list, key = { it.key }) { EntryLine(it) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

val ReadStatus.listTitle get() = if (this == ReadStatus.READ) "Leídos" else label

@Composable
private fun EntryLine(e: RealEntry) {
    Column(Modifier.fillMaxWidth().clickable { openEntry(e) }) {
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoteCover(e.coverURL, Modifier.width(48.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (e.kind != EntryKind.ISSUE) {
                    Text(if (e.kind == EntryKind.ARC) "Arco" else "Serie", color = AppColors.onAccent, fontWeight = FontWeight.Bold,
                         style = MaterialTheme.typography.labelSmall,
                         modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(AppColors.accent).padding(horizontal = 6.dp, vertical = 2.dp))
                }
                Text(e.title, color = AppColors.ink, fontWeight = FontWeight.Bold)
                val score = listOfNotNull(e.rating?.let { "★".repeat(it) }, e.thumbs?.let { if (it < 0) "👎" else if (it == 1) "👍" else "👍👍" })
                if (score.isNotEmpty()) Text(score.joinToString("  "), color = AppColors.current.star, style = MaterialTheme.typography.bodySmall)
                else e.writers.firstOrNull()?.let { Text(if (e.kind == EntryKind.SERIES) "De ${it.name}" else "Guion: ${it.name}",
                                                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Divider()
    }
}

@Composable
fun MyReviewsScreen() {
    BackBar("Mis comentarios") { Nav.pop() }
    val reviews = RealLibrary.reviews
    val me = Community.myID
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (reviews.isEmpty()) item {
            Text("Todavía no comentaste ningún cómic. Al terminar uno, aparece \"¿Qué te pareció?\".", color = AppColors.ink2,
                 modifier = Modifier.padding(vertical = 18.dp))
        }
        items(reviews, key = { it.key }) {
            Column {
                ReviewRow(it)
                if (me != null && Community.social) SocialBar(me, it.key, it.title)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
