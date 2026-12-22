package com.comicunlimited.app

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
            fun publisher(issue: Int?, series: Int?): String? =
                issue?.let { byIssue[it] } ?: series?.let { bySeries[it] ?: asked.optString(it.toString()).takeIf { s -> s.isNotEmpty() } }

            val items = ArrayList<ReadItem>()
            val seen = HashSet<Int>()
            RealLibrary.entries.values.filter { it.isIssue && it.status == ReadStatus.READ }.forEach { e ->
                seen.add(e.id)
                items.add(ReadItem(e.key, e.finishedAt, e.title, e.coverURL, e.series, publisher(e.id, e.series?.id),
                                   e.writers, e.characters, e.rating))
            }
            local.filter { it.finished }.forEach { c ->
                val cv = c.cvIssueID
                if (cv != null && !seen.add(cv)) return@forEach
                items.add(ReadItem("local-${c.id}", c.lastOpened ?: c.added, c.displayTitle, c.cvCoverURL,
                                   c.cvSeriesID?.let { NamedRef(it, c.cvSeriesName ?: c.displayTitle) }, c.cvPublisher,
                                   emptyList(), emptyList(), null))
            }
            items.sortByDescending { it.date }
            return ReadingStats(items, ReadingHistory.sessions.toList())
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

    val activeDays: Set<LocalDate> by lazy { (sessions.map { day(it.start) } + reads.map { day(it.date) }).toSet() }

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
        fun add(key: String, id: Int?, name: String) {
            counts[key] = counts[key]?.let { it.copy(count = it.count + 1) } ?: Count(key, id, name, 1)
        }
        reads(year).forEach { r ->
            when (kind) {
                TopKind.SERIES -> r.series?.let { add("s${it.id}", it.id, it.name) }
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
    }
}

// MARK: - Medallas

data class Medal(val id: String, val icon: ImageVector, val title: String, val detail: String, val earned: Boolean, val progress: String? = null)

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
            val top = stats.top(kind, year)
            if (top.isNotEmpty()) {
                SectionTitle(kind.title)
                TopList(kind, top)
            }
        }
        Text("Cuentan los números que están en Leído en tus listas y tus archivos terminados. Las páginas y las horas salen del historial de lectura de tus archivos. Guionistas y personajes aparecen al abrir la ficha de cada número.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 22.dp, bottom = 24.dp))
    }
    if (editingGoal) GoalDialog { editingGoal = false }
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
    val most = (items.firstOrNull()?.count ?: 1).toFloat()
    Card {
        items.forEachIndexed { index, item ->
            val id = item.refID
            val click: (() -> Unit)? = when {
                id != null && kind == ReadingStats.TopKind.SERIES -> { { Nav.push(Route.Series(id, item.name)) } }
                id != null && kind == ReadingStats.TopKind.WRITERS -> { { Nav.push(Route.Person(id, item.name)) } }
                else -> null
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().let { if (click != null) it.clickable(onClick = click) else it }) {
                Text("${index + 1}", color = AppColors.ink2, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(24.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.name, color = AppColors.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.fillMaxWidth(item.count / most).height(5.dp).clip(CircleShape).background(AppColors.accent.copy(alpha = 0.8f)))
                }
                Text("${item.count}", color = AppColors.ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

// MARK: - Medallas

@Composable
fun MedalsScreen() {
    val score = GuideProgress.total(GuideProgress.readSet())
    val medals = Medals.all(ReadingStats.current(), score)
    BackBar("Medallas") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
           verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${medals.count { it.earned }} de ${medals.size} medallas", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
             style = MaterialTheme.typography.titleMedium)
        medals.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { MedalCard(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("Las medallas salen de lo que leés en la app (tus listas, tus archivos y el historial) y de las Rutas. Quedan solo en este teléfono.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
    }
}

/** Cada medalla con sus propios colores (dos tonos para el degradado), los mismos que en el iPhone. */
val Medal.colors: List<Color>
    get() {
        val pair = when (id) {
            "leidos-1" -> 0xFF60A5FA to 0xFF22D3EE
            "leidos-10" -> 0xFF3B82F6 to 0xFF06B6D4
            "leidos-50" -> 0xFF2563EB to 0xFF7C3AED
            "leidos-100" -> 0xFF7C3AED to 0xFFEC4899
            "leidos-250" -> 0xFFF59E0B to 0xFFEF4444
            "leidos-500" -> 0xFFFACC15 to 0xFFF97316
            "racha-3" -> 0xFFFDBA74 to 0xFFF97316
            "racha-7" -> 0xFFFB923C to 0xFFEF4444
            "racha-30" -> 0xFFF43F5E to 0xFFB91C1C
            "maraton" -> 0xFF4ADE80 to 0xFF0D9488
            "noche" -> 0xFF6366F1 to 0xFF8B5CF6
            "manana" -> 0xFFFDE047 to 0xFFFB923C
            "serie" -> 0xFF2DD4BF to 0xFF0EA5E9
            "comentarista" -> 0xFFF472B6 to 0xFFDB2777
            "critico" -> 0xFFFCD34D to 0xFFF59E0B
            "explorador" -> 0xFF38BDF8 to 0xFF10B981
            "meta" -> 0xFFF87171 to 0xFFEC4899
            "era" -> 0xFFC084FC to 0xFF6366F1
            "ruta" -> 0xFFFB7185 to 0xFFF97316
            else -> 0xFFA78BFA to 0xFFEC4899
        }
        return listOf(Color(pair.first), Color(pair.second))
    }

@Composable
private fun MedalCard(medal: Medal, modifier: Modifier) {
    val colors = medal.colors
    val shape = RoundedCornerShape(14.dp)
    val tinted = if (medal.earned)
        Modifier.background(Brush.verticalGradient(listOf(colors[0].copy(alpha = 0.22f), colors[1].copy(alpha = 0.05f))))
            .border(1.5.dp, Brush.linearGradient(listOf(colors[0].copy(alpha = 0.9f), colors[1].copy(alpha = 0.5f))), shape)
    else Modifier.border(cardBorder(), shape)
    Column(modifier.heightIn(min = 180.dp).clip(shape).background(cardColor()).then(tinted).padding(12.dp)
               .semantics(mergeDescendants = true) {},
           horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MedalBadge(medal, 62.dp)
        Text(medal.title, color = if (medal.earned) AppColors.ink else AppColors.ink2, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(medal.detail, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        medal.progress?.let { Text(it, color = colors[1], style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                                   textAlign = TextAlign.Center) }
        Spacer(Modifier.weight(1f, fill = false))
        if (medal.earned) {
            Text("Ganada", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold,
                 modifier = Modifier.clip(CircleShape).background(Brush.horizontalGradient(colors)).padding(horizontal = 10.dp, vertical = 3.dp))
        } else {
            Text("Todavía no", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** El círculo de la medalla: ganada = degradado con sus colores, aro claro y brillo; si falta = gris con un aro punteado de su color. */
@Composable
fun MedalBadge(medal: Medal, size: androidx.compose.ui.unit.Dp) {
    val colors = medal.colors
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (medal.earned) {
            androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                val r = this.size.minDimension / 2
                drawCircle(Brush.radialGradient(listOf(colors[1].copy(alpha = 0.45f), Color.Transparent), radius = r * 1.0f), radius = r)
                drawCircle(Brush.linearGradient(colors, start = androidx.compose.ui.geometry.Offset.Zero,
                                                end = androidx.compose.ui.geometry.Offset(this.size.width, this.size.height)), radius = r * 0.92f)
                // Brillo arriba, como metal pulido.
                drawCircle(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent), startY = 0f, endY = this.size.height / 2),
                           radius = r * 0.86f)
                drawCircle(Color.White.copy(alpha = 0.7f), radius = r * 0.78f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
            }
            Icon(medal.icon, null, tint = Color.White, modifier = Modifier.size(size * 0.42f))
        } else {
            val ring = colors[0].copy(alpha = 0.6f)
            val fill = AppColors.line.copy(alpha = 0.5f)
            androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
                val r = this.size.minDimension / 2
                drawCircle(fill, radius = r)
                drawCircle(ring, radius = r - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
            }
            Icon(medal.icon, null, tint = AppColors.ink2.copy(alpha = 0.7f), modifier = Modifier.size(size * 0.42f))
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
        reads.groupingBy { ReadingStats.day(it.date).monthValue }.eachCount()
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
