package com.comicunlimited.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

// Descubrir en Inicio (como Discover.swift, ForYou.swift y Genres.swift en el iPhone):
// Recién salidos, Para vos, De tus series, Series nuevas, géneros y editoriales.
// Lo último que se cargó queda guardado en la caché (solo datos y links; las portadas aparte, en RemoteImages).

/** Carpetas de la app y un "lugar" para tareas que siguen aunque cambies de pantalla. */
object AppFiles {
    lateinit var cache: File
    lateinit var files: File
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun init(context: android.content.Context) {
        cache = context.cacheDir
        files = context.filesDir
    }

    fun readJson(file: File): JSONObject? = runCatching { JSONObject(file.readText()) }.getOrNull()
    fun writeJson(file: File, o: JSONObject) = runCatching {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file)
    }
}

// MARK: - Recién salidos y categorías

object DiscoverModel {
    sealed interface State {
        data object Idle : State
        data object NoKey : State
        data object Loading : State
        data class Loaded(val issues: List<Release>) : State
        data class Failed(val message: String) : State
    }

    data class Category(val id: String, val title: String, val issues: List<Release>, val full: List<Release>)

    var state by mutableStateOf<State>(State.Idle)
        private set
    var all by mutableStateOf<List<Release>>(emptyList())
        private set
    private var updatedAt = 0L
    private var refreshing = false
    private var refreshedThisLaunch = false
    private var loadedSaved = false
    private const val LIMIT = 20
    private val file get() = File(AppFiles.cache, "inicio-recien-salidos.json")

    private fun loadSaved() {
        if (loadedSaved) return
        loadedSaved = true
        val o = AppFiles.readJson(file) ?: return
        val list = o.optJSONArray("issues")?.objectList()?.mapNotNull { runCatching { Release.fromJson(it) }.getOrNull() } ?: return
        all = list
        updatedAt = o.optLong("date")
        state = State.Loaded(pick(list))
    }

    /** Al abrir la app: muestra lo guardado y lo actualiza una vez (si tiene más de 30 minutos). */
    suspend fun load() {
        loadSaved()
        if (!Settings.hasComicVine) {
            if (state !is State.Loaded) state = State.NoKey
            return
        }
        if (refreshing || (state is State.Loaded && refreshedThisLaunch)) return
        refresh()
    }

    /** Al volver a la app después de un rato (más de 3 horas). */
    suspend fun refreshIfStale() {
        if (!Settings.hasComicVine || refreshing || !refreshedThisLaunch) return
        if (System.currentTimeMillis() - updatedAt < 3 * 60 * 60 * 1000L) return
        refresh()
    }

    private suspend fun refresh() {
        val first = !refreshedThisLaunch
        refreshedThisLaunch = true
        val hasData = state is State.Loaded
        if (first && hasData && System.currentTimeMillis() - updatedAt < 30 * 60 * 1000L) return
        refreshing = true
        if (!hasData) state = State.Loading
        val today = LocalDate.now()
        try {
            val list = ComicVine.releases(today.minusDays(7), today.minusDays(1))
            val publishers = ComicVine.publishers(list.mapNotNull { it.volumeID })
            val comics = ComicPublishers.onlyComics(list.map { r -> r.copy(publisher = r.volumeID?.let { publishers[it] }) })
            all = comics
            updatedAt = System.currentTimeMillis()
            state = State.Loaded(pick(comics))
            withContext(Dispatchers.IO) {
                AppFiles.writeJson(file, JSONObject().put("date", updatedAt).put("issues", JSONArray(comics.map { it.toJson() })))
            }
        } catch (e: Exception) {
            if (!hasData) state = State.Failed(CVText.message(e))
        }
        refreshing = false
    }

    suspend fun retry() {
        refreshedThisLaunch = false
        updatedAt = 0
        load()
    }

    /** Primero los que tienen portada y los más nuevos. */
    fun sorted(list: List<Release>) = list.sortedWith(compareByDescending<Release> { it.cover != null }.thenByDescending { it.date })
    private fun pick(list: List<Release>) = sorted(list).take(LIMIT)

    private fun category(id: String, title: String, list: List<Release>): Category? {
        if (list.isEmpty()) return null
        val s = sorted(list)
        return Category(id, title, s.take(LIMIT), s)
    }

    /** De tus series y Series nuevas (#1). */
    val topCategories: List<Category>
        get() {
            if (all.isEmpty()) return emptyList()
            val mySeries = RealLibrary.entries.values.mapNotNull { it.series?.id }.toSet() + Library.comics.mapNotNull { it.cvSeriesID }
            val result = mutableListOf<Category>()
            category("mias", "De tus series", all.filter { it.volumeID in mySeries })?.let { result += it }
            val firsts = all.filter { it.number.trim() in setOf("1", "1.0", "01", "001") }
            if (firsts.size >= 2) category("nuevas", "Series nuevas", firsts)?.let { result += it }
            return result
        }

    /** Las editoriales que más sacaron esta semana (como mucho 4) y el resto junto. */
    val publisherCategories: List<Category>
        get() {
            if (all.isEmpty()) return emptyList()
            val by = all.groupBy { it.publisher ?: "" }
            val top = by.filter { it.key.isNotEmpty() && it.value.size >= 3 }.entries.sortedByDescending { it.value.size }.take(4)
            val result = top.mapNotNull { category("ed-${it.key}", ComicPublishers.displayName(it.key), it.value) }.toMutableList()
            val shown = top.map { it.key }.toSet()
            val others = all.filter { (it.publisher ?: "") !in shown }
            if (others.size >= 3) category("otras", "Otras editoriales", others)?.let { result += it }
            return result
        }
}

// MARK: - Para vos

data class Suggestion(val id: Int, val name: String, val cover: String?, val reason: String)

object ForYouModel {
    sealed interface State {
        data object Idle : State
        data object NoKey : State
        data object NoHistory : State
        data object Loading : State
        data class Loaded(val items: List<Suggestion>) : State
        data class Failed(val message: String) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set
    private var refreshing = false
    private var lastSignature = ""
    private var updatedAt = 0L
    private var loadedSaved = false
    private val file get() = File(AppFiles.cache, "inicio-para-vos.json")

    private fun loadSaved() {
        if (loadedSaved) return
        loadedSaved = true
        val o = AppFiles.readJson(file) ?: return
        val items = o.optJSONArray("items")?.objectList()?.map {
            Suggestion(it.getInt("id"), it.optString("name"), it.str("cover"), it.optString("reason"))
        }.orEmpty()
        if (items.isEmpty()) return
        lastSignature = o.optString("signature")
        updatedAt = o.optLong("date")
        state = State.Loaded(items)
    }

    suspend fun loadIfNeeded() {
        loadSaved()
        if (!Settings.hasComicVine) { if (state !is State.Loaded) state = State.NoKey; return }
        val entries = RealLibrary.entries.values.toList()
        if (entries.none { it.weight > 0 }) { state = State.NoHistory; return }
        val signature = RealLibrary.signature
        if (refreshing || state is State.Loading) return
        if (signature == lastSignature && state is State.Loaded && System.currentTimeMillis() - updatedAt < 24 * 60 * 60 * 1000L) return
        lastSignature = signature
        load(entries, signature)
    }

    private suspend fun load(entries: List<RealEntry>, signature: String) {
        val keepOld = (state as? State.Loaded)?.items?.isNotEmpty() == true
        refreshing = true
        if (!keepOld) state = State.Loading
        val mine = entries.mapNotNull { it.series?.id }.toSet()
        val writerScore = HashMap<NamedRef, Double>()
        val characterScore = HashMap<NamedRef, Double>()
        val because = HashMap<NamedRef, Pair<String, Double>>()
        val knownWriters = entries.filter { it.kind != EntryKind.SERIES }.flatMap { it.writers }.toSet()
        for (e in entries) {
            for (ref in e.writers + e.characters) {
                if (ref in e.writers) writerScore[ref] = (writerScore[ref] ?: 0.0) + e.weight
                if (ref in e.characters) characterScore[ref] = (characterScore[ref] ?: 0.0) + e.weight
                if (e.weight > (because[ref]?.second ?: 0.0)) because[ref] = e.title to e.weight
            }
        }
        fun best(scores: Map<NamedRef, Double>) = scores.filter { it.value > 0 }.entries.sortedByDescending { it.value }.take(2).map { it.key }
        val seeds = best(writerScore).map { it to true } + best(characterScore).map { it to false }
        val results = mutableListOf<Suggestion>()
        val used = mine.toMutableSet()
        var lastError: Exception? = null
        for ((ref, isWriter) in seeds) {
            if (results.size >= 16) break
            try {
                val series = if (isWriter) ComicVine.personSeries(ref.id) else ComicVine.characterSeries(ref.id)
                val picks = series.filter { it.id !in used }.sortedByDescending { it.id }.take(4)
                val reason = if (!isWriter) "Con ${ref.name}" else if (ref in knownWriters) "Del guion de ${ref.name}" else "De ${ref.name}"
                val source = because[ref]?.let { " · porque te gustó ${it.first}" } ?: ""
                if (picks.isEmpty()) continue
                // Nombre y tapa de las sugerencias en una sola consulta.
                val info = runCatching { ComicVine.volumes(picks.map { it.id }) }.getOrDefault(emptyList()).associateBy { it.id }
                for (p in picks) {
                    used += p.id
                    results += Suggestion(p.id, info[p.id]?.name ?: p.name ?: "Serie", info[p.id]?.image?.small, reason + source)
                }
                if (!keepOld) state = State.Loaded(results.toList())
            } catch (e: Exception) {
                lastError = e
            }
        }
        when {
            results.isEmpty() && lastError != null -> if (!keepOld) state = State.Failed(CVText.message(lastError))
            results.isEmpty() && keepOld -> {}
            else -> {
                state = State.Loaded(results.toList())
                updatedAt = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    AppFiles.writeJson(file, JSONObject().put("date", updatedAt).put("signature", signature).put("items", JSONArray(results.map {
                        JSONObject().put("id", it.id).put("name", it.name).put("cover", it.cover).put("reason", it.reason)
                    })))
                }
            }
        }
        refreshing = false
    }

    suspend fun retry() {
        lastSignature = ""; updatedAt = 0; state = State.Idle
        loadIfNeeded()
    }
}

// MARK: - Géneros

/**
 * Filas por género con series de cualquier época. Comic Vine no tiene géneros; Metron sí, en la ficha de cada serie,
 * pero no deja pedir "todas las de terror". La app arma su lista de a poco (como Genres.swift): tus series y páginas
 * al azar de editoriales grandes; le pregunta a Metron de a una (3,5 s entre consultas, como mucho 90 por vez que se
 * abre la app) y pide las tapas a Comic Vine de a 100. Queda en `generos.json`.
 */
object GenreModel {
    data class SeriesItem(val id: Int, val name: String, val detail: String, val cover: String?)
    data class Row(val id: String, val title: String, val series: List<SeriesItem>, val all: List<SeriesItem>)

    private data class Info(val name: String, val yearBegan: Int?, val publisher: String?, val cvID: Int?,
                            val genres: List<String>, val cover: String?)

    private val series = HashMap<Int, Info>()
    private val queue = ArrayDeque<Pair<Int, Int?>>()
    private val checkedOwn = HashSet<Int>()
    private val pageCounts = HashMap<String, Int>()
    private val seenPages = HashMap<String, MutableList<Int>>()
    private var nextPublisher = 0
    private var loaded = false
    private var job: Job? = null
    private var budget = 0
    private var waitedForLimit = false
    private var stopped = false
    private val salt = kotlin.random.Random.nextLong()
    /** Cambia cuando hay series nuevas clasificadas (para redibujar). */
    var version by mutableStateOf(0)
        private set
    var noAccount by mutableStateOf(false)
        private set

    private val file get() = File(AppFiles.files, "generos.json")
    private val publishers = listOf("marvel", "dc comics", "image", "dark horse", "idw", "boom", "dynamite", "titan", "archie",
                                    "oni", "valiant", "rebellion", "vault", "mad cave", "ahoy", "aftershock", "awa")

    private val genreNames = listOf(
        "super-hero" to "Superhéroes", "horror" to "Terror", "science fiction" to "Ciencia ficción", "fantasy" to "Fantasía",
        "crime" to "Policiales", "mystery" to "Misterio", "action" to "Acción", "adventure" to "Aventura",
        "espionage" to "Espionaje", "war" to "Bélicos", "military" to "Bélicos", "western" to "Western", "humor" to "Humor",
        "historical" to "Históricos", "romance" to "Romance", "sport" to "Deportes", "martial arts" to "Artes marciales",
        "teen" to "Juveniles",
    )

    private fun loadSaved() {
        if (loaded) return
        loaded = true
        val o = AppFiles.readJson(file) ?: return
        o.optJSONObject("series")?.let { s ->
            s.keys().forEach { k ->
                val i = s.getJSONObject(k)
                series[k.toInt()] = Info(i.optString("name"), i.int("yearBegan"), i.str("publisher"), i.int("cvID"),
                    i.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(), i.str("cover"))
            }
        }
        o.optJSONArray("queue")?.objectList()?.forEach { queue += it.getInt("id") to it.int("cvID") }
        o.optJSONArray("checkedOwn")?.let { a -> (0 until a.length()).forEach { checkedOwn += a.getInt(it) } }
        o.optJSONObject("pageCounts")?.let { p -> p.keys().forEach { pageCounts[it] = p.getInt(it) } }
        o.optJSONObject("seenPages")?.let { p -> p.keys().forEach { k ->
            seenPages[k] = p.getJSONArray(k).let { a -> (0 until a.length()).map { a.getInt(it) }.toMutableList() }
        } }
        nextPublisher = o.optInt("nextPublisher")
    }

    private fun save() {
        val s = JSONObject()
        series.forEach { (id, i) ->
            s.put(id.toString(), JSONObject().put("name", i.name).put("yearBegan", i.yearBegan).put("publisher", i.publisher)
                .put("cvID", i.cvID).put("genres", JSONArray(i.genres)).put("cover", i.cover))
        }
        val o = JSONObject().put("series", s)
            .put("queue", JSONArray(queue.map { JSONObject().put("id", it.first).put("cvID", it.second) }))
            .put("checkedOwn", JSONArray(checkedOwn.toList()))
            .put("pageCounts", JSONObject(pageCounts as Map<*, *>))
            .put("seenPages", JSONObject().apply { seenPages.forEach { (k, v) -> put(k, JSONArray(v)) } })
            .put("nextPublisher", nextPublisher)
        AppFiles.writeJson(file, o)
    }

    /** Empieza a clasificar (una vez por vez que se abre la app). Sigue aunque cambies de pestaña. */
    fun start() {
        loadSaved()
        noAccount = !Settings.hasMetron
        if (noAccount || job != null) return
        job = AppFiles.scope.launch { run() }
    }

    private suspend fun run() {
        budget = 90
        fetchCovers()
        addOwnSeries()
        if (queue.size < 60) repeat(2) { if (!stopped) addPublisherPage() }
        var classified = 0
        while (budget > 0 && !stopped && queue.isNotEmpty()) {
            val (id, cvID) = queue.removeFirst()
            if (series.containsKey(id)) continue
            val d = get("series/$id/") ?: run { withContext(Dispatchers.IO) { save() }; null } ?: continue
            series[id] = Info(d.str("name") ?: "Serie", d.int("year_began"), d.optJSONObject("publisher")?.str("name"),
                              d.int("cv_id") ?: cvID, d.objects("genres").mapNotNull { it.str("name") }, null)
            classified++
            withContext(Dispatchers.IO) { save() }
            if (classified % 30 == 0) fetchCovers()
        }
        fetchCovers()
        withContext(Dispatchers.IO) { save() }
    }

    private suspend fun addOwnSeries() {
        val own = RealLibrary.entries.values.mapNotNull { if (it.kind == EntryKind.SERIES) it.id else it.series?.id } +
            Library.comics.mapNotNull { it.cvSeriesID }
        val known = series.values.mapNotNull { it.cvID }.toSet() + queue.mapNotNull { it.second }
        val todo = own.filter { it > 0 && it !in checkedOwn && it !in known }.distinct().take(15)
        for (cvID in todo) {
            if (stopped) break
            val page = get("series/", mapOf("cv_id" to "$cvID")) ?: continue
            checkedOwn += cvID
            page.objects("results").firstOrNull()?.let { first ->
                val id = first.getInt("id")
                if (!series.containsKey(id)) queue.addFirst(id to (first.int("cv_id") ?: cvID))
            }
        }
        withContext(Dispatchers.IO) { save() }
    }

    private suspend fun addPublisherPage() {
        val publisher = publishers[nextPublisher % publishers.size]
        nextPublisher++
        var page = 1
        val count = pageCounts[publisher]
        if (count != null && count > 1) {
            val seen = seenPages[publisher].orEmpty().toSet()
            page = (1..count).filter { it !in seen }.randomOrNull() ?: (1..count).random()
        }
        val result = get("series/", mapOf("publisher_name" to publisher, "page" to "$page")) ?: return
        seenPages.getOrPut(publisher) { mutableListOf() } += page
        val items = result.objects("results")
        val total = result.int("count")
        if (page == 1 && total != null && items.isNotEmpty()) pageCounts[publisher] = maxOf(1, (total + items.size - 1) / items.size)
        val queued = queue.map { it.first }.toSet()
        val picks = items.filter { i ->
            val id = i.int("id") ?: return@filter false
            val type = (i.optJSONObject("series_type")?.str("name") ?: "").lowercase()
            i.int("cv_id") != null && (i.int("issue_count") ?: 0) >= 3 && !series.containsKey(id) && id !in queued &&
                listOf("trade", "hardcover", "omnibus", "digital").none { type.contains(it) }
        }
        picks.shuffled().forEach { queue += it.getInt("id") to it.int("cv_id") }
        withContext(Dispatchers.IO) { save() }
    }

    private suspend fun fetchCovers() {
        if (!Settings.hasComicVine) return
        val missing = series.values.filter { it.cover == null && isShown(it) }.mapNotNull { it.cvID }
        if (missing.isEmpty()) return
        val covers = ComicVine.volumeCovers(missing.take(300))
        if (covers.isEmpty()) return
        series.entries.toList().forEach { (id, info) ->
            val url = info.cvID?.let { covers[it] }
            if (info.cover == null && url != null) series[id] = info.copy(cover = url)
        }
        withContext(Dispatchers.IO) { save() }
        version++
    }

    /** Consulta a Metron con pausa, tope por vez y una espera de un minuto si dice "demasiadas consultas". */
    private suspend fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject? {
        repeat(2) {
            if (budget <= 0 || stopped) return null
            delay(3500)
            budget--
            try {
                return Metron.get(path, params)
            } catch (e: MetronException) {
                when {
                    e.tooMany -> { if (waitedForLimit) { stopped = true; return null }; waitedForLimit = true; delay(60_000) }
                    e.badLogin -> { stopped = true; return null }
                    else -> return null
                }
            }
        }
        return null
    }

    private fun isShown(i: Info): Boolean {
        if (i.cvID == null) return false
        val lower = i.genres.map { it.lowercase() }
        if ("manga" in lower || "adult" in lower) return false
        if (i.publisher != null && !ComicPublishers.isComics(i.publisher)) return false
        return true
    }

    val rows: List<Row>
        get() {
            @Suppress("UNUSED_VARIABLE") val v = version
            loadSaved()
            val byGenre = LinkedHashMap<String, MutableList<Pair<Long, SeriesItem>>>()
            for ((metronID, info) in series) {
                if (!isShown(info)) continue
                val cv = info.cvID ?: continue
                val detail = listOfNotNull(info.yearBegan?.toString(), info.publisher?.let { ComicPublishers.displayName(it) }).joinToString(" · ")
                val item = SeriesItem(cv, info.name, detail, info.cover)
                val order = (metronID.toLong() * -7046029254386353131L) xor salt
                val added = HashSet<String>()
                for (g in info.genres) {
                    val spanish = genreNames.firstOrNull { it.first == g.lowercase() }?.second ?: continue
                    if (added.add(spanish)) byGenre.getOrPut(spanish) { mutableListOf() } += order to item
                }
            }
            return genreNames.map { it.second }.distinct().mapNotNull { name ->
                val list = byGenre[name]?.sortedBy { it.first }?.map { it.second } ?: return@mapNotNull null
                if (list.size < 3) null else Row("genero-$name", name, list.take(20), list)
            }
        }
}

// MARK: - Filas de Inicio

/** Título de una fila con "Ver todo". */
@Composable
fun HomeRowHeader(title: String, gridID: String?) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (gridID != null) AccentLink("Ver todo") { Nav.push(Route.HomeGrid(gridID)) }
    }
}

/** Tarjeta con tapa, título y una línea gris. */
@Composable
fun CoverCard(cover: String?, title: String, subtitle: String?, width: androidx.compose.ui.unit.Dp?, onClick: () -> Unit) {
    Column((if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).pressScale().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)) {
        RemoteCover(cover, Modifier.fillMaxWidth())
        Text(title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
             maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        Text(subtitle ?: " ", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun releaseSubtitle(r: Release) = r.publisher?.let { ComicPublishers.displayName(it) } ?: CVText.shortDay.format(r.date)

@Composable
fun ReleaseRow(list: List<Release>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
        items(list, key = { "${it.metronID ?: 0}-${it.id}" }) { r ->
            CoverCard(r.cover, r.title, releaseSubtitle(r), Settings.coverSize.cardWidth.dp) { openRelease(r) }
        }
    }
}

@Composable
private fun Padded(content: @Composable () -> Unit) = Column(Modifier.padding(horizontal = 18.dp)) { content() }

@Composable
fun RecentReleasesSection() {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Settings.accountsVersion) { DiscoverModel.load() }
    Padded { HomeRowHeader("Recién salidos", if (DiscoverModel.state is DiscoverModel.State.Loaded) "recent" else null) }
    when (val s = DiscoverModel.state) {
        DiscoverModel.State.Idle, DiscoverModel.State.Loading -> Padded { LoadingRow("Buscando en Comic Vine…") }
        DiscoverModel.State.NoKey -> Padded { Notice("Para ver los cómics que salen, cargá tu clave de Comic Vine."); AccountsLink() }
        is DiscoverModel.State.Failed -> Padded { Notice(s.message); AccentLink("Probar de nuevo") { scope.launch { DiscoverModel.retry() } } }
        is DiscoverModel.State.Loaded ->
            if (s.issues.isEmpty()) Padded { Notice("Comic Vine no tiene cómics cargados de la última semana.") } else ReleaseRow(s.issues)
    }
}

@Composable
fun ForYouSection() {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Settings.accountsVersion, RealLibrary.signature) { ForYouModel.loadIfNeeded() }
    Padded { HomeRowHeader("Para vos", if ((ForYouModel.state as? ForYouModel.State.Loaded)?.items?.isNotEmpty() == true) "foryou" else null) }
    when (val s = ForYouModel.state) {
        ForYouModel.State.Idle, ForYouModel.State.Loading -> Padded { LoadingRow("Buscando cómics parecidos…") }
        ForYouModel.State.NoKey -> Padded { Notice("Para sugerirte cómics, cargá tu clave de Comic Vine."); AccountsLink() }
        ForYouModel.State.NoHistory -> Padded {
            Notice("Puntuá cómics o sumalos a Leyendo o Quiero leer, y acá te sugerimos otros parecidos.")
            AccentLink("Buscar cómics", Icons.Filled.Search) { Nav.push(Route.Search) }
        }
        is ForYouModel.State.Failed -> Padded { Notice(s.message); AccentLink("Probar de nuevo") { scope.launch { ForYouModel.retry() } } }
        is ForYouModel.State.Loaded ->
            if (s.items.isEmpty()) Padded { Notice("No encontré series parecidas todavía. Puntuá o sumá a tus listas algunos cómics más.") }
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
                items(s.items, key = { it.id }) { item ->
                    CoverCard(item.cover, item.name, null, Settings.coverSize.cardWidth.dp) { Nav.push(Route.Series(item.id, item.name)) }
                }
            }
    }
}

@Composable
fun CategorySection(category: DiscoverModel.Category) {
    Padded { HomeRowHeader(category.title, "cat-${category.id}") }
    ReleaseRow(category.issues)
}

@Composable
fun GenreSections() {
    LaunchedEffect(Settings.accountsVersion) { GenreModel.start() }
    GenreModel.rows.forEach { row ->
        Padded { HomeRowHeader(row.title, row.id) }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
            items(row.series, key = { it.id }) { s ->
                CoverCard(s.cover, s.name, s.detail, Settings.coverSize.cardWidth.dp) { Nav.push(Route.Series(s.id, s.name)) }
            }
        }
    }
}

/** Barra "Buscar cómics" de Inicio. */
@Composable
fun HomeSearchBar() {
    androidx.compose.material3.Surface(
        onClick = { Nav.push(Route.Search) }, color = AppColors.card, shape = RoundedCornerShape(50),
        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.accent.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(Icons.Filled.Search, contentDescription = null, tint = AppColors.ink2)
            Text("  Buscar cómics", color = AppColors.ink2)
        }
    }
}

// MARK: - "Ver todo"

@Composable
fun HomeGridScreen(id: String) {
    data class Item(val key: String, val cover: String?, val title: String, val subtitle: String?, val open: () -> Unit)
    val title: String
    val items: List<Item>
    fun releases(list: List<Release>) = list.map { r -> Item("${r.metronID ?: 0}-${r.id}", r.cover, r.title, releaseSubtitle(r)) { openRelease(r) } }
    when {
        id == "recent" -> { title = "Recién salidos"; items = releases(DiscoverModel.sorted(DiscoverModel.all)) }
        id == "foryou" -> {
            title = "Para vos"
            items = (ForYouModel.state as? ForYouModel.State.Loaded)?.items.orEmpty().map { s ->
                Item("${s.id}", s.cover, s.name, s.reason) { Nav.push(Route.Series(s.id, s.name)) }
            }
        }
        id.startsWith("cat-") -> {
            val c = (DiscoverModel.topCategories + DiscoverModel.publisherCategories).firstOrNull { "cat-${it.id}" == id }
            title = c?.title ?: "Cómics"; items = releases(c?.full.orEmpty())
        }
        else -> {
            val row = GenreModel.rows.firstOrNull { it.id == id }
            title = row?.title ?: "Series"
            items = row?.all.orEmpty().map { s -> Item("${s.id}", s.cover, s.name, s.detail) { Nav.push(Route.Series(s.id, s.name)) } }
        }
    }
    Column(Modifier.fillMaxSize()) {
        BackBar(title) { Nav.pop() }
        LazyVerticalGrid(GridCells.Fixed(Settings.coverSize.columns), Modifier.fillMaxSize(),
                         contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
                         horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("No hay nada para mostrar.", color = AppColors.ink2) }
            items(items, key = { it.key }) { CoverCard(it.cover, it.title, it.subtitle, null, it.open) }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Datos y portadas: Comic Vine y Metron. Las portadas pertenecen a sus editoriales.", color = AppColors.ink2,
                     style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}
