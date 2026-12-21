package com.comicunlimited.app

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.background

import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.wrapContentHeight

import androidx.compose.ui.graphics.Color

import androidx.compose.ui.graphics.Brush

import androidx.compose.ui.draw.clipToBounds

import androidx.compose.ui.draw.alpha

import androidx.compose.ui.draw.blur

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Buscador, ficha de serie, de número, de arco, de persona y de un número de Metron
// (como ComicVineBrowse.swift, People.swift y MetronIssue.swift en el iPhone).

/** Pantalla con barra de arriba y lista que se desliza. */
@Composable
fun Page(title: String, listState: LazyListState? = null, content: LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        BackBar(title) { Nav.pop() }
        LazyColumn(Modifier.fillMaxSize().imePadding(), state = listState ?: rememberLazyListState(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
            content()
        }
    }
}

private fun LazyListScope.section(title: String) = item { SectionTitle(title) }

private fun LazyListScope.loadState(state: Load<*>, loading: String, retry: () -> Unit) {
    when (state) {
        is Load.Loading -> item { LoadingRow(loading) }
        is Load.Failed -> item { ErrorNotice(state.message, retry) }
        else -> {}
    }
}

// MARK: - Buscador

@Composable
fun SearchScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(ScreenMemory.get<List<CVVolume>>("buscar")) }
    // Cuántas series encontró Comic Vine en total y la última página pedida (se cargan más al bajar).
    var total by remember { mutableStateOf(ScreenMemory.get<Int>("buscar-total") ?: 0) }
    var page by remember { mutableStateOf(ScreenMemory.get<Int>("buscar-pagina") ?: 1) }
    var loadingMore by remember { mutableStateOf(false) }
    var moreError by remember { mutableStateOf(false) }
    // Por páginas: cuántas series trae cada página (lo que devolvió la primera).
    var perPage by remember { mutableStateOf(ScreenMemory.get<Int>("buscar-porpagina") ?: 30) }
    val listState = rememberLazyListState()
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    /** `live`: mientras escribís (no esconde el teclado y deja los resultados anteriores hasta que lleguen los nuevos). */
    suspend fun runSearch(live: Boolean) {
        val q = query.trim()
        if (q.isEmpty()) return
        if (!live) focusManager.clearFocus()
        loading = true; error = null
        try {
            val (found, count) = ComicVine.searchSeriesPage(q, 1)
            // Si mientras tanto cambiaste lo escrito, esta respuesta ya no sirve.
            if (q == query.trim()) {
                results = found.also { ScreenMemory.put("buscar", it) }
                total = count; page = 1; moreError = false
                perPage = found.size.coerceAtLeast(1)
                ScreenMemory.put("buscar-total", count); ScreenMemory.put("buscar-pagina", 1)
                ScreenMemory.put("buscar-porpagina", perPage)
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

    /** La página siguiente de resultados, agregada abajo (sin repetir series). */
    suspend fun loadMore() {
        val q = query.trim()
        val current = results ?: return
        if (loadingMore || q.isEmpty() || current.size >= total) return
        loadingMore = true; moreError = false
        try {
            val (next, _) = ComicVine.searchSeriesPage(q, page + 1)
            if (q != query.trim()) return
            val seen = current.map { it.id }.toHashSet()
            val fresh = next.filter { it.id !in seen }
            page += 1
            results = (current + fresh).also { ScreenMemory.put("buscar", it) }
            // Si Comic Vine ya no devuelve nada nuevo, no hay más para pedir.
            if (fresh.isEmpty()) total = current.size
            ScreenMemory.put("buscar-total", total); ScreenMemory.put("buscar-pagina", page)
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
        if (loadingMore || q.isEmpty() || target < 1) return
        loadingMore = true; moreError = false
        try {
            val (found, count) = ComicVine.searchSeriesPage(q, target)
            if (q != query.trim()) return
            results = found.also { ScreenMemory.put("buscar", it) }
            page = target
            if (count > 0) total = count
            ScreenMemory.put("buscar-total", total); ScreenMemory.put("buscar-pagina", page)
            listState.scrollToItem(0)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            moreError = true
        } finally {
            loadingMore = false
        }
    }

    // Resultados mientras escribís: busca después de una pausa de 0,7 s y con 3 letras o más
    // (Comic Vine permite unas 200 consultas por hora; las búsquedas repetidas salen de la memoria).
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) { results = null; error = null; loading = false; return@LaunchedEffect }
        if (q.length < 3 || !Settings.hasComicVine) return@LaunchedEffect
        kotlinx.coroutines.delay(700)
        runSearch(live = true)
    }
    // Tus cómics que coinciden (al instante, sin internet).
    val q = query.trim()
    val mine = if (q.length < 2) emptyList() else Library.comics.filter { it.displayTitle.contains(q, ignoreCase = true) }.take(5)

    Page("Buscar", listState) {
        if (!Settings.hasComicVine) {
            item { NoKeyNotice() }
            return@Page
        }
        item {
            SearchField(query, "Buscar cómics", { query = it }, ::search, Modifier.padding(top = 4.dp).focusRequester(focus))
            LaunchedEffect(Unit) { if (results == null) runCatching { focus.requestFocus() } }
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
                if (list.isEmpty()) item {
                    Text("Sin resultados. Probá en inglés o con menos palabras.", color = AppColors.ink2, modifier = Modifier.padding(vertical = 20.dp))
                }
                val paged = Settings.searchPaged
                val pages = ((total + perPage - 1) / perPage).coerceAtLeast(page)
                if (list.isNotEmpty()) item {
                    Text(when {
                            paged && pages > 1 -> "$total series · página $page de $pages"
                            total > list.size -> "$total series · bajá para ver más"
                            list.size == 1 -> "1 serie"
                            else -> "${list.size} series"
                         },
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
                }
                items(list, key = { it.id }) { s -> SeriesRow(s) { Nav.push(Route.Series(s.id, s.name ?: "Serie")) } }
                if (paged) {
                    if (pages > 1) item(key = "paginas") {
                        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PageBar(page, pages, busy = loadingMore) { scope.launch { goToPage(it) } }
                            if (moreError) Text("No se pudo cargar esa página. Probá de nuevo.", color = AppColors.accent,
                                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                // Todo seguido: al llegar al final se piden las siguientes (de a una página, solo cuando bajás hasta acá).
                else if (list.size < total) item(key = "mas-${list.size}") {
                    if (moreError) {
                        OutlinedButton(onClick = { scope.launch { loadMore() } }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Text("No se pudieron cargar más. Tocá para probar de nuevo.", color = AppColors.ink)
                        }
                    } else {
                        LaunchedEffect(Unit) { loadMore() }
                        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AppColors.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("Cargando más… (${list.size} de $total)", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (list.isNotEmpty()) item {
                    Text("Datos y portadas: Comic Vine.", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall,
                         modifier = Modifier.padding(top = 20.dp))
                }
            }
        }
    }
}

/** Botones de páginas: ‹ 1 … 4 5 6 … 20 › (la actual resaltada). */
@Composable
private fun PageBar(page: Int, pages: Int, busy: Boolean, onGo: (Int) -> Unit) {
    val shown = (listOf(1, pages) + (page - 1..page + 1)).filter { it in 1..pages }.distinct().sorted()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        PageChip("‹", enabled = page > 1 && !busy, description = "Página anterior") { onGo(page - 1) }
        var previous = 0
        shown.forEach { n ->
            if (n - previous > 1) Text("…", color = AppColors.ink2)
            PageChip("$n", enabled = !busy, selected = n == page, description = "Página $n") { if (n != page) onGo(n) }
            previous = n
        }
        PageChip("›", enabled = page < pages && !busy, description = "Página siguiente") { onGo(page + 1) }
        if (busy) CircularProgressIndicator(Modifier.padding(start = 4.dp).size(16.dp), strokeWidth = 2.dp, color = AppColors.accent)
    }
}

@Composable
private fun PageChip(text: String, enabled: Boolean, selected: Boolean = false, description: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) AppColors.accent else AppColors.chip)
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(text, fontWeight = FontWeight.Bold,
             color = when { selected -> AppColors.onAccent; enabled -> AppColors.ink; else -> AppColors.ink2.copy(alpha = 0.4f) })
    }
}

/** Un cómic tuyo entre los resultados del buscador (abre su ficha de Comic Vine o la ficha simple). */
@Composable
private fun LocalMatchRow(comic: LocalComic) {
    Row(Modifier.fillMaxWidth().clickable { Nav.showDetail(comic) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        LocalCover(comic, Modifier.width(40.dp), showProgress = false)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(comic.displayTitle, color = AppColors.ink, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(if (comic.finished) "Leído" else "En tu Biblioteca", color = AppColors.accent,
                 style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppColors.ink2)
    }
    Divider()
}

// MARK: - Ficha de una serie

@Composable
fun SeriesScreen(id: Int, name: String) {
    val (state, retry) = rememberLoad("serie-$id") {
        val detail = ComicVine.series(id)
        val (issues, total) = ComicVine.issuesOfSeries(id, 0)
        Triple(detail, issues, total)
    }
    val more = remember(id) { mutableStateListOf<CVIssue>() }
    var total by remember(id) { mutableStateOf<Int?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Si leés un cómic desde acá, "Siguiente número" sigue esta serie.
    BrowsingAs(ReadContext(ReadContext.Kind.SERIES, id, name))

    Page(name) {
        if (!Settings.hasComicVine) { item { NoKeyNotice() }; return@Page }
        loadState(state, "Cargando la serie…", retry)
        val (d, first, firstTotal) = (state as? Load.Done)?.value ?: return@Page
        val issues = first + more.filter { m -> first.none { it.id == m.id } }
        val count = total ?: firstTotal
        item {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
                RemoteCover(d.image?.medium, Modifier.width(120.dp))
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(d.name ?: name, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
                    d.publisher?.name?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium) }
                    Text(CVText.join(d.startYear?.let { "Desde $it" }, d.countOfIssues?.let { if (it == 1) "1 número" else "$it números" }),
                         color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item { RealLibraryControls(RealEntry.of(d)) }
        item { ReviewSection(RealEntry.of(d)) }
        if (hasSummary(d.deck, d.description)) item { Box(Modifier.padding(top = 16.dp)) { ComicVineSummary(d.deck, d.description) } }
        section("Números")
        if (issues.isEmpty()) item { Text("Comic Vine no tiene números cargados para esta serie.", color = AppColors.ink2) }
        items(issues, key = { it.id }) { issue ->
            IssueRow(issue) { Nav.push(Route.Issue(issue.id, CVText.issueTitle(d.name ?: name, issue.issueNumber))) }
        }
        if (issues.size < count) item {
            SecondaryButton(if (loadingMore) "Cargando…" else "Ver más números (${count - issues.size} más)", modifier = Modifier.padding(top = 14.dp)) {
                if (loadingMore) return@SecondaryButton
                scope.launch {
                    loadingMore = true
                    runCatching { ComicVine.issuesOfSeries(id, issues.size) }.getOrNull()?.let { (page, t) ->
                        more += page
                        total = if (page.isEmpty()) issues.size else t
                    }
                    loadingMore = false
                }
            }
        }
        item { AttributionFooter(d.siteUrl) }
    }
}

// MARK: - Ficha de un número

@Composable
fun IssueScreen(id: Int, title: String) {
    val (state, retry) = rememberLoad("numero-$id") { ComicVine.issue(id) }
    Page(title) {
        if (!Settings.hasComicVine) { item { NoKeyNotice() }; return@Page }
        loadState(state, "Cargando el cómic…", retry)
        val d = (state as? Load.Done)?.value ?: return@Page
        issueContent(d)
    }
}

private fun LazyListScope.issueContent(d: CVIssueDetail) {
    item {
        Box {
        DetailBackdrop(d.image?.medium)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            RemoteCover(d.image?.medium, Modifier.padding(top = 12.dp).width(210.dp), corner = 10.dp)
            Text(d.title, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall,
                 textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
            d.name?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Text(it, color = AppColors.ink, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
            Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CVText.fullDate(d.storeDate)?.let { Text("Salida en comiquerías: $it", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                CVText.monthYear(d.coverDate)?.let { Text("Fecha de tapa: $it", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            }
            d.volume?.let { v -> AccentLink("Ver toda la serie", Icons.AutoMirrored.Filled.LibraryBooks) { Nav.push(Route.Series(v.id, v.name ?: "Serie")) } }
        }
        }
    }
    item { LibraryAvailability(d) }
    // Leer en Marvel Comics (solo cómics de Marvel y si está prendido; ver MarvelScreen.kt).
    item {
        MarvelReadButton(d.id, d.volume?.id, MarvelQuery(d.volume?.name ?: "", d.issueNumber ?: "", MarvelQuery.year(d.coverDate),
                                                         d.image?.medium, d.volume?.id, d.storyArcCredits.map { it.id }))
    }
    if (hasSummary(d.deck, d.description)) {
        section("De qué se trata")
        item { ComicVineSummary(d.deck, d.description) }
    }
    item {
        // Si ya estaba en tus listas sin guionistas ni personajes (viene de un archivo), se completan.
        LaunchedEffect(d.id) { RealLibrary.completeCredits(RealEntry.of(d)) }
        RealLibraryControls(RealEntry.of(d))
    }
    item { Box(Modifier.padding(top = 12.dp)) { AddToListButton(ListItem.from(d)) } }
    item { MetronCommunityRating(d.id) }
    item { ReviewSection(RealEntry.of(d)) }
    val credits = CVText.groupCredits(d.personCredits)
    if (credits.isNotEmpty()) {
        section("Autores")
        item { PeopleStrip(credits, d.volume?.id) }
    }
    if (d.characterCredits.isNotEmpty()) {
        section("Personajes")
        item { CharacterStrip(d.characterCredits) }
    }
    if (d.storyArcCredits.isNotEmpty()) {
        section("Forma parte de")
        item { ArcStrip(d.storyArcCredits) }
    }
    item { AttributionFooter(d.siteUrl) }
}

/**
 * "Leer" si ya lo tenés (suelto o dentro de un TPB); si no, "Descargar" y "¿Ya lo tenés? Elegí el archivo".
 */
@Composable
private fun LibraryAvailability(d: CVIssueDetail) {
    val mine = Library.byIssue(d.id)
    val inside = Library.collections(d.id)
    var choosing by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (mine != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(readLabel(mine), modifier = Modifier.weight(1f)) { Nav.read(mine) }
                SecondaryButton("Ver en la Biblioteca", modifier = Modifier.weight(1f)) { Nav.push(Route.SeriesFolder(mine.cvSeriesID)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Verified, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(16.dp))
                Text(" En biblioteca", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            }
            if (inside.isNotEmpty()) {
                Text("También lo tenés en: " + inside.joinToString(", ") { it.displayTitle }, color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall)
            }
            TPBContentsButton(mine)
            AccentLink("Opciones del archivo") { Nav.push(Route.LocalDetail(mine.id)) }
        } else if (inside.isNotEmpty()) {
            val tpb = inside.first()
            val start = tpb.contents?.firstOrNull { it.cvID == d.id }?.startPage
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(if (start != null) "Leer este número" else "Leer el TPB", modifier = Modifier.weight(1f)) { Nav.readIssue(d.id) }
                SecondaryButton("Ver el TPB", modifier = Modifier.weight(1f)) { Nav.showDetail(tpb) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Verified, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(16.dp))
                Text(" En biblioteca, dentro de: " + inside.joinToString(", ") { it.displayTitle }, color = AppColors.accent,
                     fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            }
            if (start == null) Text("Para ir directo a este número, abrí el TPB y en ⚙︎ → \"Números de este TPB\" tocá \"Empieza acá\" en su primera página.",
                                    color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        } else {
            DownloadFromSourcesButton(d.volume?.name ?: d.name ?: "", d.issueNumber)
            if (Library.comics.any { it.cvIssueID == null }) SecondaryButton("¿Ya lo tenés? Elegí el archivo") { choosing = true }
        }
    }
    if (choosing) ChooseFileDialog(d) { choosing = false }
}

/** Elegir cuál de tus archivos sin ficha es este número (primero los de nombre parecido). */
@Composable
private fun ChooseFileDialog(d: CVIssueDetail, onDone: () -> Unit) {
    val target = CVText.normalize(d.volume?.name ?: "")
    val options = Library.comics.filter { it.cvIssueID == null }.sortedByDescending { c ->
        val info = FileNameInfo(c.title)
        (if (CVText.normalize(info.series).let { it.isNotEmpty() && (target.contains(it) || it.contains(target)) }) 2 else 0) +
            (if (info.number == d.issueNumber) 1 else 0)
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("¿Cuál de tus archivos es?") },
        text = {
            LazyColumn {
                items(options, key = { it.id }) { c ->
                    Text(c.displayTitle, color = AppColors.ink, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                        val volume = d.volume ?: return@clickable
                        Library.link(c.id, CVVolume(volume.id, volume.name, null, null, null, null),
                                     CVIssue(d.id, d.name, d.issueNumber, d.coverDate, d.storeDate, d.image), reviewed = true)
                        onDone()
                    }.padding(vertical = 12.dp))
                    Divider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Cancelar") } },
    )
}

// MARK: - Arco

@Composable
fun ArcScreen(id: Int, name: String) {
    val (state, retry) = rememberLoad("arco-$id") {
        val arc = ComicVine.storyArc(id)
        // Datos de cada número (tapa y fecha), para ordenarlos por fecha de tapa.
        val issues = ComicVine.issues(arc.issues.take(300).map { it.id })
            .sortedWith(compareBy({ it.coverDate ?: "9999" }, { it.id }))
        // Para "Siguiente número": los números del arco por fecha.
        ArcIssues.remember(id, issues.map { it.id })
        arc to issues
    }
    // Si leés un cómic desde acá, "Siguiente número" sigue este arco.
    BrowsingAs(ReadContext(ReadContext.Kind.ARC, id, (state as? Load.Done)?.value?.first?.name ?: name))
    val order = ReadingOrderStore.order(id)
    val useOrder = ReadingOrderStore.usesOrder(id)
    // Datos de Comic Vine de los números de la lista que no están en el arco (como mucho 300).
    val listed = remember(id) { mutableStateMapOf<Int, CVIssue>() }
    LaunchedEffect(order?.listID, state is Load.Done) {
        val known = (state as? Load.Done)?.value?.second?.map { it.id }?.toSet() ?: return@LaunchedEffect
        val wanted = order?.items?.mapNotNull { it.cvID }?.filter { it !in known && it !in listed }?.distinct()?.take(300) ?: return@LaunchedEffect
        if (wanted.isEmpty()) return@LaunchedEffect
        runCatching { ComicVine.issues(wanted) }.getOrNull()?.forEach { listed[it.id] = it }
    }
    Page(name) {
        if (!Settings.hasComicVine) { item { NoKeyNotice() }; return@Page }
        loadState(state, "Cargando el arco…", retry)
        val (arc, byDate) = (state as? Load.Done)?.value ?: return@Page
        // En orden de lectura: los de la lista, en su orden; abajo, los del arco que la lista no trae.
        val byID = byDate.associateBy { it.id } + listed
        val inOrder = if (useOrder && order != null) order.items.map { item ->
            item.cvID?.let { byID[it] } ?: CVIssue(item.cvID ?: -1, null, item.number, item.coverDate, null, null,
                                                   CVRef(-1, item.series))
        }.distinctBy { if (it.id < 0) it.hashCode() else it.id } else null
        val extra = if (inOrder != null) byDate.filter { i -> inOrder.none { it.id == i.id } } else emptyList()
        val issues = inOrder ?: byDate
        // "Tenés X de Y" cuenta también los del arco que la lista no trae.
        val owned = (issues + extra).count { it.id > 0 && Library.owns(it.id) }
        item {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
                RemoteCover(arc.image?.medium, Modifier.width(110.dp))
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ARCO", color = AppColors.accent, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelMedium)
                    Text(arc.name ?: name, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
                    Text(CVText.join(arc.publisher?.name, "${arc.issues.size} números"), color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                    if (owned > 0) Text("Tenés $owned de ${issues.size + extra.size}", color = AppColors.accent, fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item { RealLibraryControls(RealEntry.of(arc)) }
        item { ReadingOrderControls(id, arc.name ?: name) }
        // Club de lectura con amigos (los números en el orden que se está usando).
        item {
            CreateClubButton("arc", "$id", arc.name ?: name, arc.image?.medium) {
                (issues + extra).filter { it.id > 0 }.distinctBy { it.id }.map { i ->
                    ClubItem(i.id, i.volume?.name?.let { CVText.issueTitle(it, i.issueNumber) } ?: i.issueNumber?.let { "#$it" }, i.image?.small)
                }
            }
        }
        if (hasSummary(arc.deck, arc.description)) item { Box(Modifier.padding(top = 16.dp)) { ComicVineSummary(arc.deck, arc.description) } }
        section(if (inOrder != null) "Números, en orden de lectura" else "Números, por fecha de tapa")
        arcRows(issues, "o")
        if (extra.isNotEmpty()) {
            section("Del arco, pero no están en esta lista")
            arcRows(extra, "x")
        }
        if (order != null && inOrder != null) item {
            Text(if (order.origin == "cbl") "Orden de lectura: lista \"${order.name}\" (colección pública de listas .cbl, github.com/DieselTech/CBL-ReadingLists)."
                 else "Orden de lectura: lista \"${order.name}\" de Metron. Datos: Metron y Comic Vine.",
                 color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 14.dp))
        }
        item { AttributionFooter(arc.siteUrl) }
    }
}

// MARK: - Persona

@Composable
fun PersonScreen(id: Int, name: String) {
    val (state, retry) = rememberLoad("persona-$id") { ComicVine.person(id) }
    var filter by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable { mutableStateOf(30) }
    val volumes = remember(id) { mutableStateMapOf<Int, CVVolume>() }
    val person = (state as? Load.Done)?.value
    val works = (person?.volumeCredits ?: emptyList()).sortedByDescending { it.id }
        .filter { filter.isBlank() || (it.name ?: "").lowercase().contains(filter.trim().lowercase()) }
    val visible = works.take(shown)

    // Año, editorial y tapa de las series que se ven (una consulta por tanda).
    LaunchedEffect(person != null, shown, filter) {
        if (person == null) return@LaunchedEffect
        delay(400)
        val missing = visible.map { it.id }.filter { it !in volumes }
        if (missing.isEmpty()) return@LaunchedEffect
        runCatching { ComicVine.volumes(missing.take(100)) }.getOrNull()?.forEach { volumes[it.id] = it }
    }

    Column(Modifier.fillMaxSize()) {
        BackBar(name) { Nav.pop() }
        val columns = Settings.coverSize.columns
        LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().imePadding(),
                         contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
                         horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            val full: (@Composable () -> Unit) -> Unit = { c -> item(span = { GridItemSpan(maxLineSpan) }) { c() } }
            if (!Settings.hasComicVine) { full { NoKeyNotice() }; return@LazyVerticalGrid }
            when (state) {
                is Load.Loading -> full { LoadingRow("Cargando…") }
                is Load.Failed -> full { ErrorNotice(state.message, retry) }
                else -> {}
            }
            val d = person ?: return@LazyVerticalGrid
            full {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        RemoteCircle(d.image?.medium, d.name ?: name, 104.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(d.name ?: name, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
                            val born = d.birth?.takeIf { it.length >= 4 }?.let { "Nació en ${it.take(4)}" }
                            CVText.join(born, d.country).takeIf { it.isNotEmpty() }?.let {
                                Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                            }
                            val s = d.volumeCredits.size
                            val n = d.issueCredits.size
                            Text(CVText.join(if (s > 0) "$s ${if (s == 1) "serie" else "series"}" else null,
                                             if (n > 0) "$n ${if (n == 1) "número" else "números"}" else null),
                                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (hasSummary(d.deck, d.description)) Box(Modifier.padding(top = 16.dp)) { ComicVineSummary(d.deck, d.description) }
                    SectionTitle("Sus obras")
                    if (d.volumeCredits.isEmpty()) {
                        Text("Comic Vine no tiene obras cargadas para esta persona.", color = AppColors.ink2)
                    } else {
                        Text("Tocá una serie para ver qué hizo ahí y en qué números.", color = AppColors.ink2,
                             style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 10.dp))
                        if (d.volumeCredits.size > 12) SearchField(filter, "Buscar en sus obras", { filter = it; shown = 30 })
                        if (works.isEmpty()) Text("Ninguna serie se llama así.", color = AppColors.ink2, modifier = Modifier.padding(top = 10.dp))
                    }
                }
            }
            items(visible, key = { it.id }) { ref ->
                val v = volumes[ref.id]
                val roles = PersonRoles.roles(id, ref.id)
                Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    Nav.push(Route.PersonWork(id, d.name ?: name, ref.id, ref.name ?: "Serie"))
                }) {
                    RemoteCover(v?.image?.small, Modifier.fillMaxWidth())
                    Text(v?.name ?: ref.name ?: "Serie", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
                         maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(CVText.join(v?.startYear, v?.publisher?.name).ifEmpty { " " }, color = AppColors.ink2,
                         style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (roles.isNotEmpty()) Text(roles.joinToString(", "), color = AppColors.accent, fontWeight = FontWeight.SemiBold,
                                                 style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (works.size > shown) full {
                SecondaryButton("Ver más obras (${works.size - shown} más)") { shown += 30 }
            }
            full { AttributionFooter(d.siteUrl) }
        }
    }
}

// MARK: - Qué hizo una persona en una serie

private data class PersonWork(val series: CVVolumeDetail, val issues: List<CVIssue>, val stoppedEarly: Boolean)

@Composable
fun PersonWorkScreen(personID: Int, personName: String, volumeID: Int, volumeName: String) {
    val maxPages = 5
    val (state, retry) = rememberLoad("obra-$personID-$volumeID") {
        val detail = ComicVine.series(volumeID)
        val person = ComicVine.person(personID)
        val mine = person.issueCredits.map { it.id }.toSet()
        val expected = detail.personCredits.firstOrNull { it.id == personID }?.count ?: 0
        val found = mutableListOf<CVIssue>()
        var offset = 0
        var total = Int.MAX_VALUE
        var pages = 0
        while (offset < total && pages < maxPages) {
            val (items, t) = ComicVine.issuesOfSeries(volumeID, offset, ascending = true)
            pages++
            total = t
            if (items.isEmpty()) break
            offset += items.size
            found += items.filter { it.id in mine }
            if (expected > 0 && found.size >= expected) break
        }
        PersonWork(detail, found, offset < total && pages >= maxPages && !(expected > 0 && found.size >= expected))
    }
    var roles by remember { mutableStateOf(PersonRoles.roles(personID, volumeID)) }
    var checking by remember { mutableStateOf(false) }
    val work = (state as? Load.Done)?.value

    // Mira la ficha de hasta 3 de sus números (el primero, uno del medio y el último) para saber qué hizo.
    LaunchedEffect(work) {
        val issues = work?.issues ?: return@LaunchedEffect
        if (PersonRoles.sampled(personID, volumeID) || issues.isEmpty()) return@LaunchedEffect
        checking = true
        val found = mutableListOf<String>()
        for (i in setOf(0, issues.size / 2, issues.size - 1).sorted()) {
            val detail = runCatching { ComicVine.issue(issues[i].id) }.getOrNull() ?: continue
            detail.personCredits.filter { it.id == personID }.forEach { c -> CVText.roleLabels(c.role).forEach { if (it !in found) found += it } }
        }
        PersonRoles.add(found, personID, volumeID, sampled = true)
        roles = PersonRoles.roles(personID, volumeID)
        checking = false
    }

    Page(personName) {
        loadState(state, "Cargando…", retry)
        val w = work ?: return@Page
        val d = w.series
        item {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
                RemoteCover(d.image?.medium, Modifier.width(110.dp))
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(personName, color = AppColors.accent, fontWeight = FontWeight.Bold)
                    Text("en", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    Text(d.name ?: volumeName, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
                    Text(CVText.join(d.startYear?.let { "Desde $it" }, d.publisher?.name), color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        section("Qué hizo")
        item {
            when {
                roles.isNotEmpty() -> FlowChips(roles)
                checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("  Revisando sus números…", color = AppColors.ink2)
                }
                else -> Text("Comic Vine no dice qué hizo en esta serie.", color = AppColors.ink2)
            }
        }
        section(if (w.issues.isEmpty()) "Números" else "Números en los que trabajó (${w.issues.size})")
        if (w.issues.isEmpty()) item {
            Text(if (w.stoppedEarly) "No aparece en los primeros ${maxPages * 100} números de la serie."
                 else "Comic Vine no tiene cargado en qué números trabajó.", color = AppColors.ink2)
        }
        items(w.issues, key = { it.id }) { issue ->
            IssueRow(issue) { Nav.push(Route.Issue(issue.id, CVText.issueTitle(d.name ?: volumeName, issue.issueNumber))) }
        }
        if (w.stoppedEarly && w.issues.isNotEmpty()) item {
            Text("Revisé los primeros ${maxPages * 100} números de la serie.", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        item {
            SecondaryButton("Ver la serie completa", modifier = Modifier.padding(top = 20.dp)) {
                Nav.push(Route.Series(volumeID, d.name ?: volumeName))
            }
        }
        item { AttributionFooter(d.siteUrl) }
    }
}

// MARK: - Número de Metron (Próximos)

@Composable
fun MetronIssueScreen(metronID: Int) {
    val (state, retry) = rememberLoad("metron-$metronID") { Metron.issueDetail(metronID) }
    val d = (state as? Load.Done)?.value
    // Si Metron sabe su código de Comic Vine, se muestra la ficha de Comic Vine.
    val cv = d?.cvID
    if (cv != null && Settings.hasComicVine) {
        IssueScreen(cv, d.issueTitle)
        return
    }
    Page(d?.issueTitle ?: "Cómic") {
        if (!Settings.hasMetron) {
            item { Card { Text("Cargá tu usuario de Metron para ver esta ficha.", color = AppColors.ink2); AccountsLink() } }
            return@Page
        }
        loadState(state, "Cargando…", retry)
        if (d == null) return@Page
        // Para tus listas: con número negativo (todavía no está en Comic Vine).
        val template = RealEntry(-d.id, EntryKind.ISSUE, d.issueTitle, d.image, null,
            writers = d.credits.filter { c -> c.second.any { it.lowercase().contains("writer") } }
                .take(3).mapIndexed { i, c -> NamedRef(-(i + 1), c.first) })
        item {
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                RemoteCover(d.image, Modifier.width(130.dp))
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.publisher?.let { Text(it.uppercase(), color = AppColors.accent, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelMedium) }
                    Text(d.issueTitle, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                    if (d.names.isNotEmpty()) Text(d.names.joinToString(" · "), color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                    CVText.fullDate(d.storeDate)?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = AppColors.ink, modifier = Modifier.size(16.dp))
                            Text(" Sale el $it", color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(CVText.join(d.price?.let { "${d.currency ?: "USD"} $it" }, d.pages?.let { "$it páginas" },
                                     d.seriesYear?.let { "Serie de $it" }), color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    d.rating?.let { r ->
                        Text("Comunidad de Metron: ★ $r" + (d.ratingCount?.let { " ($it votos)" } ?: ""), color = AppColors.ink2,
                             style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item { RealLibraryControls(template) }
        item { ReviewSection(template) }
        d.desc?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
            section("De qué se trata")
            item { LongText(desc) }
        }
        val groups = LinkedHashMap<String, MutableList<String>>()
        d.credits.forEach { (name, roles) -> roles.ifEmpty { listOf("Otros") }.forEach { r ->
            val label = CVText.roleLabels(r).firstOrNull() ?: r
            groups.getOrPut(label) { mutableListOf() }.let { if (name !in it) it += name }
        } }
        if (groups.isNotEmpty()) {
            section("Autores")
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEach { (role, names) ->
                        Row {
                            Text(role, color = AppColors.ink, fontWeight = FontWeight.Bold, modifier = Modifier.width(100.dp))
                            Text(names.joinToString(", "), color = AppColors.ink2)
                        }
                    }
                }
            }
        }
        item {
            Text("Comic Vine todavía no tiene este número. Cuando lo cargue, se va a abrir su ficha de Comic Vine.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 20.dp))
        }
        item { AttributionFooter(null, "Metron") }
    }
}

/** Números de un arco: los que tenés a color; los que no, en gris (si está prendido en Perfil). */
private fun LazyListScope.arcRows(issues: List<CVIssue>, prefix: String) {
    itemsIndexed(issues, key = { i, it -> "$prefix-${if (it.id < 0) "n$i" else it.id}" }) { _, issue ->
        val gray = Settings.showMissing && !Library.owns(issue.id)
        IssueRow(issue, gray = gray, showSeries = true) {
            if (issue.id > 0) Nav.push(Route.Issue(issue.id, CVText.issueTitle(issue.volume?.name ?: "Cómic", issue.issueNumber)))
        }
    }
}

/** Estilo moderno: la tapa difuminada arriba de la ficha, que se funde con el fondo (Android 12 o más nuevo). */
@Composable
fun DetailBackdrop(url: String?) {
    if (!Appearance.modern || android.os.Build.VERSION.SDK_INT < 31 || url == null) return
    Box(Modifier.bleed(18.dp).fillMaxWidth().height(360.dp).clipToBounds()) {
        RemoteCover(url, Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).blur(36.dp).alpha(0.5f), corner = 0.dp)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, AppColors.paper))))
    }
}
