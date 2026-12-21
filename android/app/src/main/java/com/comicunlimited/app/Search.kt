package com.comicunlimited.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Buscador de cómics reales (Comic Vine), como Search.swift en el iPhone.
// - Antes de escribir: tus búsquedas recientes y las categorías (series, números, personajes, autores, arcos y rutas).
// - Mientras escribís: resultados del tipo elegido, con orden y filtros que cambian según lo que buscás.
// Los filtros y el orden se aplican a lo que ya llegó; si hay más, se cargan solos hasta 150
// (5 consultas como mucho, para no pasar el límite de unas 200 por hora).

/** Qué se busca en Comic Vine. */
enum class SearchKind(
    val raw: String, val title: String, val placeholder: String, val resource: String,
    private val singular: String, private val plural: String,
) {
    SERIES("series", "Series", "Buscar series", "volume", "serie", "series"),
    ISSUES("issues", "Números", "Buscar números", "issue", "número", "números"),
    CHARACTERS("characters", "Personajes", "Buscar personajes", "character", "personaje", "personajes"),
    PEOPLE("people", "Autores", "Buscar autores", "person", "autor", "autores"),
    ARCS("arcs", "Arcos", "Buscar arcos", "story_arc", "arco", "arcos");

    fun count(n: Int) = if (n == 1) "1 $singular" else "$n $plural"

    val icon: ImageVector
        get() = when (this) {
            SERIES -> Icons.AutoMirrored.Filled.LibraryBooks
            ISSUES -> Icons.Filled.Book
            CHARACTERS -> Icons.Filled.Groups
            PEOPLE -> Icons.Filled.Draw
            ARCS -> Icons.Filled.Timeline
        }

    val sorts: List<SearchSort>
        get() = when (this) {
            SERIES -> listOf(SearchSort.RELEVANCE, SearchSort.NEWEST, SearchSort.OLDEST, SearchSort.AZ, SearchSort.MOST_ISSUES)
            ISSUES -> listOf(SearchSort.RELEVANCE, SearchSort.NEWEST, SearchSort.OLDEST, SearchSort.AZ)
            CHARACTERS -> listOf(SearchSort.RELEVANCE, SearchSort.AZ, SearchSort.MOST_APPEARANCES)
            PEOPLE, ARCS -> listOf(SearchSort.RELEVANCE, SearchSort.AZ)
        }

    /** Filtro por grupo: editorial (o serie, en los números). Los autores no tienen. */
    val groupLabel: String?
        get() = when (this) {
            SERIES, CHARACTERS, ARCS -> "Editorial"
            ISSUES -> "Serie"
            PEOPLE -> null
        }

    val hasDecade get() = this == SERIES || this == ISSUES
    val hasComicsOnly get() = this == SERIES || this == CHARACTERS || this == ARCS
    val hasOneShots get() = this == SERIES
    val hasFilters get() = groupLabel != null || hasDecade || hasComicsOnly
}

enum class SearchSort(val title: String) {
    RELEVANCE("Relevancia"), NEWEST("Más nuevos"), OLDEST("Más viejos"), AZ("A–Z"),
    MOST_ISSUES("Más números"), MOST_APPEARANCES("Más apariciones")
}

enum class SearchDecade(val start: Int, val title: String) {
    ALL(0, "Todas"), FROM_2020(2020, "2020 en adelante"), FROM_2010(2010, "2010–2019"), FROM_2000(2000, "2000–2009"),
    FROM_1990(1990, "1990–1999"), FROM_1980(1980, "1980–1989"), OLDER(1, "Antes de 1980");

    fun contains(year: Int?): Boolean = when (this) {
        ALL -> true
        OLDER -> (year ?: 9999) < 1980
        FROM_2020 -> (year ?: 0) >= 2020
        else -> year != null && year >= start && year < start + 10
    }
}

/** Orden y filtros elegidos. */
data class SearchRefine(
    val sort: SearchSort = SearchSort.RELEVANCE,
    val group: String? = null,
    val decade: SearchDecade = SearchDecade.ALL,
    val comicsOnly: Boolean = false,
    val hideOneShots: Boolean = false,
) {
    val filterCount get() = listOf(group != null, decade != SearchDecade.ALL, comicsOnly, hideOneShots).count { it }
    val isActive get() = sort != SearchSort.RELEVANCE || filterCount > 0
}

data class RecentSearch(val text: String, val kind: SearchKind) {
    val key get() = kind.raw + "|" + text.lowercase()
}

/** Lo último que buscaste (hasta 12), guardado solo en el teléfono. */
object RecentSearches {
    private const val KEY = "search.recent"
    private const val LIMIT = 12
    val items = mutableStateListOf<RecentSearch>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val array = JSONArray(Settings.prefs.getString(KEY, "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val kind = SearchKind.entries.firstOrNull { it.raw == o.optString("kind") } ?: continue
                val text = o.optString("text").takeIf { it.isNotBlank() } ?: continue
                items.add(RecentSearch(text, kind))
            }
        }
    }

    fun add(text: String, kind: SearchKind) {
        load()
        val clean = text.trim()
        if (clean.length < 2) return
        val item = RecentSearch(clean, kind)
        items.removeAll { it.key == item.key }
        items.add(0, item)
        while (items.size > LIMIT) items.removeAt(items.lastIndex)
        save()
    }

    fun remove(item: RecentSearch) { items.removeAll { it.key == item.key }; save() }
    fun clear() { items.clear(); save() }

    private fun save() {
        Settings.prefs.edit().putString(KEY, JSONArray(items.map {
            JSONObject().put("text", it.text).put("kind", it.kind.raw)
        }).toString()).apply()
    }
}

private const val REFINE_CAP = 150

/** "Amazing Spider-Man #15". */
private fun issueTitle(item: CVSearchItem): String {
    val title = listOfNotNull(item.volume?.name, item.issueNumber?.let { "#$it" }).joinToString(" ")
    return title.ifEmpty { item.name ?: "Número" }
}

/** Editorial (o serie, en los números) de un resultado. */
private fun groupName(kind: SearchKind, item: CVSearchItem): String? =
    (if (kind == SearchKind.ISSUES) item.volume?.name else item.publisher?.name)?.takeIf { it.isNotBlank() }

/** Los resultados con los filtros y el orden elegidos (los empates quedan como los dio Comic Vine). */
private fun refined(kind: SearchKind, items: List<CVSearchItem>, r: SearchRefine): List<CVSearchItem> {
    val list = items.filter { item ->
        (r.group == null || groupName(kind, item) == r.group) &&
            r.decade.contains(item.year).let { r.decade == SearchDecade.ALL || it } &&
            (!r.comicsOnly || ComicPublishers.isComics(item.publisher?.name)) &&
            (!r.hideOneShots || (item.countOfIssues ?: 2) > 1)
    }
    // sortedWith es estable: los empates quedan en el orden de Comic Vine.
    return when (r.sort) {
        SearchSort.RELEVANCE -> list
        SearchSort.NEWEST -> list.sortedWith(compareByDescending { it.year ?: Int.MIN_VALUE })
        SearchSort.OLDEST -> list.sortedWith(compareBy { it.year ?: Int.MAX_VALUE })
        SearchSort.AZ -> list.sortedWith { a, b ->
            NaturalOrder.compare(if (kind == SearchKind.ISSUES) issueTitle(a) else a.name ?: "",
                                 if (kind == SearchKind.ISSUES) issueTitle(b) else b.name ?: "")
        }
        SearchSort.MOST_ISSUES -> list.sortedWith(compareByDescending { it.countOfIssues ?: -1 })
        SearchSort.MOST_APPEARANCES -> list.sortedWith(compareByDescending { it.appearances ?: -1 })
    }
}

/** Orden "natural" sin distinguir mayúsculas: "Batman 2" antes que "Batman 10". */
private object NaturalOrder : Comparator<String> {
    private val parts = Regex("\\d+|\\D+")
    override fun compare(a: String, b: String): Int {
        val pa = parts.findAll(a.lowercase()).map { it.value }.toList()
        val pb = parts.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(pa.size, pb.size)) {
            val x = pa[i]; val y = pb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                val nx = x.trimStart('0'); val ny = y.trimStart('0')
                if (nx.length != ny.length) nx.length - ny.length else nx.compareTo(ny)
            } else x.compareTo(y)
            if (c != 0) return c
        }
        return pa.size - pb.size
    }
}

/** Tapas (o fotos) para las categorías: lo último de tus listas y tus favoritos. */
private fun categoryArt(): Map<SearchKind, String> {
    val art = HashMap<SearchKind, String>()
    val entries = RealLibrary.entries.values.sortedByDescending { it.updated }.filter { it.coverURL != null }
    val issue = entries.firstOrNull { it.kind == EntryKind.ISSUE }?.coverURL
    (entries.firstOrNull { it.kind == EntryKind.SERIES }?.coverURL ?: issue)?.let { art[SearchKind.SERIES] = it }
    (entries.firstOrNull { it.kind == EntryKind.ISSUE && it.coverURL != art[SearchKind.SERIES] }?.coverURL ?: issue)
        ?.let { art[SearchKind.ISSUES] = it }
    entries.firstOrNull { it.kind == EntryKind.ARC }?.coverURL?.let { art[SearchKind.ARCS] = it }
    ProfileFavorites.load()
    ProfileFavorites.items.firstOrNull { it.kind == FavoriteKind.CHARACTER && it.image != null }?.image?.let { art[SearchKind.CHARACTERS] = it }
    ProfileFavorites.items.firstOrNull { it.kind == FavoriteKind.PERSON && it.image != null }?.image?.let { art[SearchKind.PEOPLE] = it }
    return art
}

// MARK: - Pantalla

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen() {
    RecentSearches.load()
    var kindRaw by rememberSaveable { mutableStateOf(SearchKind.SERIES.raw) }
    val kind = SearchKind.entries.firstOrNull { it.raw == kindRaw } ?: SearchKind.SERIES
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(ScreenMemory.get<List<CVSearchItem>>("buscar")) }
    // Cuántos encontró Comic Vine en total y la última página pedida (se cargan más al bajar).
    var total by remember { mutableStateOf(ScreenMemory.get<Int>("buscar-total") ?: 0) }
    var page by remember { mutableStateOf(ScreenMemory.get<Int>("buscar-pagina") ?: 1) }
    var loadingMore by remember { mutableStateOf(false) }
    var moreError by remember { mutableStateOf(false) }
    // Por páginas: cuántos trae cada página (lo que devolvió la primera).
    var perPage by remember { mutableStateOf(ScreenMemory.get<Int>("buscar-porpagina") ?: 30) }
    var refine by remember { mutableStateOf(ScreenMemory.get<SearchRefine>("buscar-filtros") ?: SearchRefine()) }
    var showFilters by remember { mutableStateOf(false) }
    // Cambia con cada tanda nueva de resultados (para volver a completar lo que hace falta al filtrar).
    var searchID by remember { mutableIntStateOf(0) }
    val art = remember { categoryArt() }
    val listState = rememberLazyListState()
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val paged = Settings.searchPaged

    fun setResults(list: List<CVSearchItem>?) {
        results = list
        ScreenMemory.put("buscar", list)
        ScreenMemory.put("buscar-total", total); ScreenMemory.put("buscar-pagina", page)
        ScreenMemory.put("buscar-porpagina", perPage)
    }

    /** `live`: mientras escribís (no esconde el teclado y deja los resultados anteriores hasta que lleguen los nuevos). */
    suspend fun runSearch(live: Boolean) {
        val q = query.trim()
        val k = kind
        if (q.isEmpty()) return
        if (!live) { focusManager.clearFocus(); RecentSearches.add(q, k) }
        loading = true; error = null
        try {
            val (found, count) = ComicVine.searchPage(q, k.resource, 1)
            // Si mientras tanto cambiaste lo escrito o el tipo, esta respuesta ya no sirve.
            if (q == query.trim() && k.raw == kindRaw) {
                total = count; page = 1; moreError = false
                perPage = found.size.coerceAtLeast(1)
                setResults(found)
                searchID++
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = CVText.message(e)
        } finally {
            loading = false
        }
    }

    fun search() { scope.launch { runSearch(live = false) } }

    /** La página siguiente de resultados, agregada abajo (sin repetir). */
    suspend fun loadMore() {
        val q = query.trim()
        val k = kind
        val current = results ?: return
        if (loadingMore || q.isEmpty() || current.size >= total) return
        loadingMore = true; moreError = false
        try {
            val (next, _) = ComicVine.searchPage(q, k.resource, page + 1)
            if (q != query.trim() || k.raw != kindRaw) return
            val seen = current.map { it.id }.toHashSet()
            val fresh = next.filter { it.id !in seen }
            page += 1
            // Si Comic Vine ya no devuelve nada nuevo, no hay más para pedir.
            if (fresh.isEmpty()) total = current.size
            setResults(current + fresh)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            moreError = true
        } finally {
            loadingMore = false
        }
    }

    /** Por páginas: muestra solo la página [target] (vuelve arriba de la lista). */
    suspend fun goToPage(target: Int) {
        val q = query.trim()
        val k = kind
        if (loadingMore || q.isEmpty() || target < 1) return
        loadingMore = true; moreError = false
        try {
            val (found, count) = ComicVine.searchPage(q, k.resource, target)
            if (q != query.trim() || k.raw != kindRaw) return
            page = target
            if (count > 0) total = count
            setResults(found)
            searchID++
            listState.scrollToItem(0)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            moreError = true
        } finally {
            loadingMore = false
        }
    }

    fun changeKind(k: SearchKind) {
        if (k == kind) return
        kindRaw = k.raw
        refine = SearchRefine().also { ScreenMemory.put("buscar-filtros", it) }
        error = null
        setResults(null)
    }

    fun changeRefine(new: SearchRefine) {
        val wasActive = refine.isActive
        refine = new
        ScreenMemory.put("buscar-filtros", new)
        // Por páginas: al ordenar o filtrar se junta desde la primera página (y al sacarlo, vuelve a la primera).
        if (paged && results != null && wasActive != new.isActive) scope.launch { goToPage(1) }
    }

    fun changeQuery(text: String) {
        if (text != query && refine.group != null) changeRefine(refine.copy(group = null))
        query = text
    }

    // Resultados mientras escribís: busca después de una pausa de 0,7 s y con 3 letras o más
    // (Comic Vine permite unas 200 consultas por hora; las búsquedas repetidas salen de la memoria).
    LaunchedEffect(query, kindRaw) {
        val q = query.trim()
        if (q.isEmpty()) { setResults(null); error = null; loading = false; return@LaunchedEffect }
        if (q.length < 3 || !Settings.hasComicVine) return@LaunchedEffect
        delay(700)
        runSearch(live = true)
    }
    // Con orden o filtros: trae más resultados (hasta 150) para que el orden sirva.
    LaunchedEffect(searchID, refine.isActive) {
        if (!refine.isActive || results == null) return@LaunchedEffect
        delay(600)
        var rounds = 0
        while (refine.isActive && !moreError && rounds < 40) {
            val current = results ?: break
            if (current.size >= minOf(total, REFINE_CAP)) break
            rounds++
            if (loadingMore) { delay(300); continue }
            loadMore()
        }
    }

    // Lo buscado queda guardado al irte (a un resultado o atrás), si encontró algo.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            val q = query.trim()
            if (q.isNotEmpty() && !results.isNullOrEmpty()) RecentSearches.add(q, kind)
        }
    }

    // Tus cómics que coinciden (al instante, sin internet). Solo al buscar series o números.
    val q = query.trim()
    val mine = if (q.length < 2 || (kind != SearchKind.SERIES && kind != SearchKind.ISSUES)) emptyList()
               else Library.comics.filter { it.displayTitle.contains(q, ignoreCase = true) }.take(5)

    Page("Buscar", listState) {
        if (!Settings.hasComicVine) {
            item { NoKeyNotice() }
            return@Page
        }
        item {
            SearchField(query, kind.placeholder, ::changeQuery, ::search, Modifier.padding(top = 4.dp).focusRequester(focus))
        }
        if (q.isEmpty()) {
            // Antes de escribir: búsquedas recientes y categorías.
            val recent = RecentSearches.items.toList()
            if (recent.isNotEmpty()) item(key = "recientes") {
                Column {
                    Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Búsquedas recientes", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
                             style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { RecentSearches.clear() }) { Text("Borrar todo", color = AppColors.ink2) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        recent.forEach { item ->
                            RecentChip(item, onClick = { changeKind(item.kind); changeQuery(item.text) },
                                       onRemove = { RecentSearches.remove(item) })
                        }
                    }
                }
            }
            item(key = "categorias") {
                Column {
                    Text("Categorías", color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
                         style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 26.dp, bottom = 10.dp))
                    val tiles: List<Triple<String, ImageVector, () -> Unit>> = SearchKind.entries.map { k ->
                        Triple(k.title, k.icon) { changeKind(k); runCatching { focus.requestFocus() }; Unit }
                    } + Triple("Rutas de lectura", Icons.Filled.Map) { Nav.selectTab(Tab.RUTAS) }
                    tiles.chunked(2).forEachIndexed { row, pair ->
                        Row(Modifier.fillMaxWidth().padding(top = if (row > 0) 12.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEachIndexed { col, (title, icon, action) ->
                                val k = SearchKind.entries.getOrNull(row * 2 + col)
                                CategoryTile(title, icon, if (k != null) art[k] else null, selected = k == kind,
                                             onClick = action, modifier = Modifier.weight(1f))
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Text("Tocá una categoría y escribí lo que buscás.", color = AppColors.ink2,
                         style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
                }
            }
            return@Page
        }
        // Series · Números · Personajes · Autores · Arcos.
        item(key = "tipos") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 18.dp),
                    modifier = Modifier.bleed(18.dp).fillMaxWidth().padding(top = 12.dp)) {
                items(SearchKind.entries.toList(), key = { it.raw }) { k ->
                    val selected = k == kind
                    Text(k.title, color = if (selected) AppColors.onAccent else AppColors.ink, fontWeight = FontWeight.SemiBold,
                         style = MaterialTheme.typography.bodyMedium,
                         modifier = Modifier.clip(CircleShape).background(if (selected) AppColors.accent else AppColors.chip)
                             .clickable(role = Role.Tab) { changeKind(k) }.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }
        if (mine.isNotEmpty()) {
            item {
                Text("En tu Biblioteca", color = AppColors.ink2, fontWeight = FontWeight.Bold,
                     style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 14.dp))
            }
            items(mine, key = { "local-" + it.id }) { comic -> LocalMatchRow(comic) }
            item {
                Text("En Comic Vine", color = AppColors.ink2, fontWeight = FontWeight.Bold,
                     style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 14.dp))
            }
        }
        when {
            loading && results.isNullOrEmpty() -> item { LoadingRow("Buscando en Comic Vine…") }
            error != null -> item { ErrorNotice(error!!) { search() } }
            results != null -> {
                val list = results!!
                if (list.isEmpty()) {
                    item {
                        Text("Sin resultados. Probá en inglés o con menos palabras.", color = AppColors.ink2, modifier = Modifier.padding(vertical = 20.dp))
                    }
                    return@Page
                }
                val shown = if (refine.isActive) refined(kind, list, refine) else list
                val pages = ((total + perPage - 1) / perPage).coerceAtLeast(page)
                item(key = "orden") {
                    Column(Modifier.padding(top = 12.dp)) {
                        RefineBar(kind, refine, ::changeRefine) { showFilters = true }
                        Text(when {
                                refine.isActive -> kind.count(shown.size) + if (total > list.size) " · de ${list.size} cargados" else ""
                                paged && pages > 1 -> "${kind.count(total)} · página $page de $pages"
                                total > list.size -> "${kind.count(total)} · bajá para ver más"
                                else -> kind.count(list.size)
                             },
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                        if (shown.isEmpty()) {
                            Text("Ningún resultado con estos filtros.", color = AppColors.ink2, modifier = Modifier.padding(top = 16.dp))
                            AccentLink("Quitar filtros") { changeRefine(SearchRefine(sort = refine.sort)) }
                        }
                    }
                }
                items(shown, key = { it.id }) { item -> SearchResultRow(kind, item) }
                if (refine.isActive) {
                    val target = minOf(total, REFINE_CAP)
                    if (list.size < target) item(key = "juntando") {
                        if (moreError) {
                            OutlinedButton(onClick = { moreError = false; searchID++ }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                                Text("No se pudieron cargar más. Tocá para probar de nuevo.", color = AppColors.ink)
                            }
                        } else {
                            LoadingMoreRow("Buscando más para ordenar y filtrar… (${list.size} de $target)")
                        }
                    } else if (total > list.size) item(key = "tope") {
                        Text("Se ordenaron y filtraron los primeros ${list.size} de $total. Escribí más palabras para encontrar el resto.",
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 14.dp))
                    }
                } else if (paged) {
                    if (pages > 1) item(key = "paginas") {
                        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PageBar(page, pages, busy = loadingMore) { scope.launch { goToPage(it) } }
                            if (moreError) Text("No se pudo cargar esa página. Probá de nuevo.", color = AppColors.accent,
                                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                // Todo seguido: al llegar al final se piden los siguientes (de a una página, solo cuando bajás hasta acá).
                else if (list.size < total) item(key = "mas-${list.size}") {
                    if (moreError) {
                        OutlinedButton(onClick = { scope.launch { loadMore() } }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Text("No se pudieron cargar más. Tocá para probar de nuevo.", color = AppColors.ink)
                        }
                    } else {
                        LaunchedEffect(Unit) { loadMore() }
                        LoadingMoreRow("Cargando más… (${list.size} de $total)")
                    }
                }
                item {
                    Text("Datos y portadas: Comic Vine.", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall,
                         modifier = Modifier.padding(top = 20.dp))
                }
            }
        }
    }

    if (showFilters) {
        val groups = remember(results, kind) {
            (results ?: emptyList()).mapNotNull { groupName(kind, it) }.groupingBy { it }.eachCount()
                .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(15).map { it.key to it.value }
        }
        SearchFiltersSheet(kind, refine, groups, ::changeRefine) { showFilters = false }
    }
}

// MARK: - Piezas

@Composable
private fun LoadingMoreRow(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AppColors.accent)
        Spacer(Modifier.width(8.dp))
        Text(text, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}

/** Una búsqueda reciente: tocarla la repite, la ✕ la saca. */
@Composable
private fun RecentChip(item: RecentSearch, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.clip(CircleShape).border(1.dp, AppColors.line, CircleShape), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clickable(onClickLabel = "Buscar") { onClick() }.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (item.kind != SearchKind.SERIES) {
                Icon(item.kind.icon, contentDescription = item.kind.title, tint = AppColors.ink2, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
            }
            Text(item.text, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                 overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
        }
        Box(Modifier.size(34.dp).clickable(onClickLabel = "Quitar") { onRemove() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Close, contentDescription = "Quitar ${item.text}", tint = AppColors.ink2, modifier = Modifier.size(16.dp))
        }
    }
}

/** Cuadro de una categoría: nombre arriba y una tapa inclinada (o un dibujo) abajo a la derecha. */
@Composable
private fun CategoryTile(title: String, icon: ImageVector, art: String?, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.height(104.dp).clip(shape).background(cardColor())
            .border(if (selected) BorderStroke(2.dp, AppColors.accent) else BorderStroke(1.dp, AppColors.line), shape)
            .pressScale().clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.align(Alignment.BottomEnd).offset(x = (-12).dp, y = 22.dp).rotate(-9f)) {
            if (art != null) {
                RemoteCover(art, Modifier.width(66.dp).shadow(6.dp, RoundedCornerShape(6.dp)))
            } else {
                Box(Modifier.size(width = 66.dp, height = 84.dp).clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(listOf(AppColors.accent, AppColors.accent.copy(alpha = 0.55f)))),
                    contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = AppColors.onAccent, modifier = Modifier.size(28.dp))
                }
            }
        }
        Text(title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall,
             maxLines = 2, modifier = Modifier.padding(14.dp))
    }
}

/** Ordenar · Filtros, y los filtros puestos (con ✕ para sacarlos). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RefineBar(kind: SearchKind, refine: SearchRefine, onChange: (SearchRefine) -> Unit, onFilters: () -> Unit) {
    var sortMenu by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            RefineChip(Icons.Filled.SwapVert, refine.sort.title, refine.sort != SearchSort.RELEVANCE) { sortMenu = true }
            DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                kind.sorts.forEach { sort ->
                    DropdownMenuItem(text = { Text(sort.title, fontWeight = if (sort == refine.sort) FontWeight.Bold else FontWeight.Normal) },
                                     onClick = { sortMenu = false; onChange(refine.copy(sort = sort)) })
                }
            }
        }
        if (kind.hasFilters) {
            RefineChip(Icons.Filled.FilterList, if (refine.filterCount > 0) "Filtros (${refine.filterCount})" else "Filtros",
                       refine.filterCount > 0, onFilters)
        }
    }
    if (refine.filterCount > 0) {
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            refine.group?.let { ActiveFilter(it) { onChange(refine.copy(group = null)) } }
            if (refine.decade != SearchDecade.ALL) ActiveFilter(refine.decade.title) { onChange(refine.copy(decade = SearchDecade.ALL)) }
            if (refine.comicsOnly) ActiveFilter("Solo editoriales de cómics") { onChange(refine.copy(comicsOnly = false)) }
            if (refine.hideOneShots) ActiveFilter("Sin series de un número") { onChange(refine.copy(hideOneShots = false)) }
        }
    }
}

@Composable
private fun RefineChip(icon: ImageVector, text: String, active: Boolean, onClick: () -> Unit) {
    val color = if (active) AppColors.accent else AppColors.ink
    Row(Modifier.clip(CircleShape).background(AppColors.chip)
            .border(if (active) 1.5.dp else 0.dp, if (active) AppColors.accent else AppColors.chip, CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(text, color = color, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ActiveFilter(text: String, onRemove: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(AppColors.accent.copy(alpha = 0.12f))
            .clickable(onClickLabel = "Quitar filtro", onClick = onRemove).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(text, color = AppColors.accent, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall,
             maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        Icon(Icons.Filled.Close, contentDescription = "Quitar filtro $text", tint = AppColors.accent, modifier = Modifier.size(14.dp))
    }
}

/** Un resultado: tapa (o foto redonda para personajes y autores), nombre y datos. */
@Composable
private fun SearchResultRow(kind: SearchKind, item: CVSearchItem) {
    val title = if (kind == SearchKind.ISSUES) issueTitle(item) else item.name ?: "Sin nombre"
    val subtitle = when (kind) {
        SearchKind.SERIES -> CVText.join(item.startYear, item.publisher?.name,
                                         item.countOfIssues?.let { if (it == 1) "1 número" else "$it números" })
        SearchKind.ISSUES -> CVText.join(item.name, item.year?.toString())
        SearchKind.CHARACTERS -> CVText.join(item.realName?.takeIf { it != item.name }, item.publisher?.name,
                                             item.appearances?.takeIf { it > 0 }?.let { "$it apariciones" })
        SearchKind.PEOPLE -> CVText.plain(item.deck) ?: ""
        SearchKind.ARCS -> CVText.join(item.publisher?.name)
    }
    Row(Modifier.fillMaxWidth().clickable {
            Nav.push(when (kind) {
                SearchKind.SERIES -> Route.Series(item.id, item.name ?: "Serie")
                SearchKind.ISSUES -> Route.Issue(item.id, title)
                SearchKind.CHARACTERS -> Route.Character(item.id, item.name ?: "Personaje")
                SearchKind.PEOPLE -> Route.Person(item.id, item.name ?: "Autor")
                SearchKind.ARCS -> Route.Arc(item.id, item.name ?: "Arco")
            })
        }.padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        if (kind == SearchKind.CHARACTERS || kind == SearchKind.PEOPLE) {
            RemoteCircle(item.image?.small, item.name ?: "?", 56.dp)
        } else {
            RemoteCover(item.image?.small, Modifier.width(56.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = AppColors.ink, fontWeight = FontWeight.Bold)
            if (subtitle.isNotEmpty()) Text(subtitle, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppColors.ink2)
    }
    Divider()
}

/** Orden y filtros del buscador (cambian según lo que buscás). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchFiltersSheet(kind: SearchKind, refine: SearchRefine, groups: List<Pair<String, Int>>,
                               onChange: (SearchRefine) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AppColors.paper) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp)
                   .navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filtros", color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge,
                     modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Listo", color = AppColors.accent, fontWeight = FontWeight.Bold) }
            }
            FilterLabel("Ordenar")
            ChoiceChips(kind.sorts, refine.sort, { it.title }) { onChange(refine.copy(sort = it)) }
            kind.groupLabel?.let { label ->
                FilterLabel(label)
                val options = listOf<String?>(null) + groups.map { it.first } +
                    listOfNotNull(refine.group?.takeIf { g -> groups.none { it.first == g } })
                val counts = groups.toMap()
                ChoiceChips(options, refine.group, { g -> if (g == null) "Todas" else counts[g]?.let { "$g ($it)" } ?: g }) {
                    onChange(refine.copy(group = it))
                }
                Text("Salen de los resultados que ya se cargaron.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                     modifier = Modifier.padding(top = 4.dp))
            }
            if (kind.hasDecade) {
                FilterLabel("Época")
                ChoiceChips(SearchDecade.entries.toList(), refine.decade, { it.title }) { onChange(refine.copy(decade = it)) }
            }
            if (kind.hasComicsOnly) {
                FilterSwitch("Solo editoriales de cómics", "Saca el manga, las ediciones de otros países y las editoriales chicas.",
                             refine.comicsOnly) { onChange(refine.copy(comicsOnly = it)) }
            }
            if (kind.hasOneShots) {
                FilterSwitch("Sin series de un solo número", null, refine.hideOneShots) { onChange(refine.copy(hideOneShots = it)) }
            }
            if (refine.isActive) {
                Box(Modifier.padding(top = 18.dp)) {
                    SecondaryButton("Quitar filtros y orden") { onChange(SearchRefine()) }
                }
            }
        }
    }
}

@Composable
private fun FilterLabel(text: String) {
    Text(text, color = AppColors.ink2, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
         modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

@Composable
private fun FilterSwitch(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).clickable(role = Role.Switch) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
            if (detail != null) Text(detail, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent))
    }
}
