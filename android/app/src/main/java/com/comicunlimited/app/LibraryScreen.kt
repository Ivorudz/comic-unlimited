package com.comicunlimited.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private enum class LibraryMode(val label: String) { TODOS("Todos"), SERIES("Series"), ARCOS("Arcos"), EDITORIALES("Editoriales"), ESTADO("Estado") }
private enum class LibrarySort(val label: String) {
    RECIENTES("Recientes"), AZ("A–Z"), NUEVOS("Más nuevos"), VIEJOS("Más viejos"), LEIDOS("Último leído")
}

/** Fecha de publicación de Comic Vine ("2016-08-01"); los que no tienen van al final. */
private fun LocalComic.dateKey() = cvCoverDate?.takeIf { it.isNotBlank() }
private enum class StatusFolder(val label: String) { SIN_EMPEZAR("Sin empezar"), LEYENDO("Leyendo"), LEIDOS("Leídos") }

private fun StatusFolder.comics() = Library.comics.filter {
    when (this) {
        StatusFolder.SIN_EMPEZAR -> !it.started
        StatusFolder.LEYENDO -> it.reading
        StatusFolder.LEIDOS -> it.finished
    }
}

@Composable
fun LibraryScreen() {
    BrowsingAs(null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf(LibraryMode.TODOS) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECIENTES) }
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf<StatusFolder?>(null) }
    val importing = Nav.importing
    val message = Nav.importMessage

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch { Nav.importFiles(context, uris) }
    }
    val importAction = { picker.launch(arrayOf("*/*")) }

    // Tocar la pestaña Biblioteca con una carpeta abierta vuelve a la Biblioteca.
    val tabTaps = Nav.scrollTopTaps(Tab.BIBLIOTECA)
    var seenTaps by remember { mutableStateOf(tabTaps) }
    androidx.compose.runtime.LaunchedEffect(tabTaps) { if (tabTaps != seenTaps) { seenTaps = tabTaps; folder = null } }

    folder?.let { open ->
        BackHandler { folder = null }
        Column(Modifier.fillMaxSize()) {
            BackBar(open.label) { folder = null }
            ComicGrid(open.comics().sortedByDescending { it.lastOpened ?: it.added }, header = {})
        }
        return
    }

    val all = Library.comics
    val shown = all
        .filter { query.isBlank() || it.displayTitle.contains(query.trim(), ignoreCase = true) }
        .let { list ->
            when (sort) {
                LibrarySort.RECIENTES -> list.sortedByDescending { it.added }
                LibrarySort.AZ -> list.sortedWith(compareBy(ComicFiles.naturalOrder) { it.displayTitle })
                LibrarySort.LEIDOS -> list.sortedByDescending { it.lastOpened ?: 0 }
                LibrarySort.NUEVOS -> list.sortedWith(compareBy<LocalComic> { it.dateKey() == null }.thenByDescending { it.dateKey() })
                LibrarySort.VIEJOS -> list.sortedWith(compareBy<LocalComic> { it.dateKey() == null }.thenBy { it.dateKey() })
            }
        }

    // Arcos: los números unidos que todavía no saben sus arcos se completan de a poco.
    androidx.compose.runtime.LaunchedEffect(mode) {
        if (mode == LibraryMode.ARCOS) AppFiles.scope.launch { Library.completeArcs() }
    }

    ComicGrid(if (mode == LibraryMode.TODOS) shown else emptyList(), tab = Tab.BIBLIOTECA) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            BigTitle("Biblioteca", Modifier.weight(1f))
            FilledIconButton(
                onClick = importAction, enabled = !importing,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent),
            ) { Icon(Icons.Filled.Add, contentDescription = "Importar cómics") }
        }
        if (importing) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), color = AppColors.accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(Nav.importStep, color = AppColors.ink2)
            }
        }
        message?.let { text ->
            Surface(color = AppColors.chip, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                    Text(text, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                    IconButton(onClick = { Nav.importMessage = null }) { Icon(Icons.Filled.Close, contentDescription = "Cerrar aviso", tint = AppColors.ink2) }
                }
            }
        }
        if (all.isEmpty() && !importing) {
            Card(Modifier.padding(top = 18.dp)) {
                Text("Todavía no hay cómics", color = AppColors.ink, fontWeight = FontWeight.Bold)
                Text("Importá tus archivos .cbz, .cbr, .cb7, .cbt o PDF (también paquetes .zip o .rar con varios cómics adentro). Quedan guardados en el teléfono.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                PrimaryButton("Importar", onClick = importAction)
            }
            Box(Modifier.padding(top = 10.dp)) { SourcesRow() }
            return@ComicGrid
        }
        val review = all.count { it.needsReview }
        if (review > 0) {
            SettingsRow(Icons.AutoMirrored.Filled.FactCheck, "Revisar fichas de Comic Vine",
                        if (review == 1) "1 ficha la eligió la app sola" else "$review fichas las eligió la app sola") {
                Nav.push(Route.ReviewLinks)
            }
        }
        CustomListStore.load()
        val lists = CustomListStore.lists.size
        Box(Modifier.padding(top = 10.dp)) {
            SettingsRow(Icons.Filled.FormatListNumbered, "Mis listas",
                        when (lists) { 0 -> "Armá tus listas o subí un orden de lectura .cbl"; 1 -> "1 lista"; else -> "$lists listas" }) {
                Nav.push(Route.CustomLists)
            }
        }
        Box(Modifier.padding(top = 10.dp)) {
            SettingsRow(Icons.Filled.Computer, "Ver en la compu",
                        if (WebShare.isOn) "Compartiendo en tu Wi-Fi" else "Leé tus cómics en el navegador de la compu") {
                Nav.push(Route.WebShare)
            }
        }
        Box(Modifier.padding(top = 10.dp)) { SourcesRow() }
        Spacer(Modifier.height(14.dp))
        ChoiceChips(LibraryMode.entries, mode, { it.label }) { mode = it }
        if (mode == LibraryMode.TODOS) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Buscar en tus cómics") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Borrar búsqueda") } },
                shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Spacer(Modifier.height(6.dp))
            ChoiceChips(LibrarySort.entries, sort, { it.label }) { sort = it }
            if (shown.isEmpty()) Text("No hay cómics con ese nombre.", color = AppColors.ink2, modifier = Modifier.padding(top = 12.dp))
        } else if (mode == LibraryMode.SERIES) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                val groups = all.filter { it.cvSeriesID != null }.groupBy { it.cvSeriesID!! }
                    .toList().sortedWith(compareBy(ComicFiles.naturalOrder) { it.second.first().seriesLabel })
                if (groups.isEmpty()) Text(if (Settings.hasComicVine) "Ningún cómic tiene ficha de Comic Vine todavía."
                                           else "Para ver tus series hace falta la clave de Comic Vine.", color = AppColors.ink2)
                groups.forEach { (id, list) ->
                    FolderRow(list.first().seriesLabel, list.sortedWith(compareBy(ComicFiles.naturalOrder) { it.cvIssueNumber ?: "" })) {
                        Nav.push(Route.SeriesFolder(id))
                    }
                }
                val loose = all.filter { it.cvSeriesID == null }
                if (loose.isNotEmpty()) FolderRow("Sin ficha de Comic Vine", loose) { Nav.push(Route.SeriesFolder(null)) }
            }
        } else if (mode == LibraryMode.ARCOS) {
            ArcFolders(all)
        } else if (mode == LibraryMode.EDITORIALES) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                val groups = all.filter { it.cvIssueID != null }.groupBy { it.cvPublisher?.takeIf { p -> p.isNotBlank() } ?: NO_PUBLISHER }
                    .toList().sortedWith(compareBy<Pair<String, List<LocalComic>>> { it.first == NO_PUBLISHER }
                                             .thenComparator { a, b -> ComicFiles.naturalOrder.compare(a.first, b.first) })
                if (groups.isEmpty()) Text(if (Settings.hasComicVine) "Ningún cómic tiene ficha de Comic Vine todavía."
                                           else "Para ver tus editoriales hace falta la clave de Comic Vine.", color = AppColors.ink2)
                groups.forEach { (name, list) ->
                    FolderRow(name, list.sortedByDescending { it.lastOpened ?: it.added }) { Nav.push(Route.PublisherFolder(name)) }
                }
                val loose = all.count { it.cvIssueID == null }
                if (loose > 0) Text(if (loose == 1) "1 cómic sin ficha no aparece acá." else "$loose cómics sin ficha no aparecen acá.",
                                    color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                StatusFolder.entries.forEach { f ->
                    val list = f.comics()
                    FolderRow(f.label, list) { folder = f }
                }
            }
        }
    }
}

private const val NO_PUBLISHER = "Sin editorial"

/** Biblioteca → Arcos: una carpeta por arco de Comic Vine (A–Z); adentro, todos sus números por fecha. */
@Composable
private fun ArcFolders(all: List<LocalComic>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
        val byArc = LinkedHashMap<Int, Pair<String, MutableList<LocalComic>>>()
        all.forEach { c -> c.cvArcs?.forEach { arc -> byArc.getOrPut(arc.id) { (arc.name ?: "Arco") to mutableListOf() }.second += c } }
        val arcs = byArc.toList().sortedWith(compareBy(ComicFiles.naturalOrder) { it.second.first })
        if (Library.arcsPending > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = AppColors.accent, strokeWidth = 2.dp)
                Text("  Buscando los arcos de tus cómics… faltan ${Library.arcsPending}", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall)
            }
        }
        if (arcs.isEmpty() && Library.arcsPending == 0) {
            Text(if (!Settings.hasComicVine) "Para ver tus arcos hace falta la clave de Comic Vine."
                 else "Ninguno de tus cómics con ficha forma parte de un arco.", color = AppColors.ink2)
        }
        arcs.forEach { (id, pair) ->
            FolderRow(pair.first, pair.second.sortedBy { it.dateKey() ?: "9999" }) { Nav.push(Route.Arc(id, pair.first)) }
        }
        val loose = all.count { it.cvIssueID == null }
        if (loose > 0) Text(if (loose == 1) "1 cómic sin ficha no aparece acá." else "$loose cómics sin ficha no aparecen acá.",
                            color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}

/** Carpeta de una editorial: tus cómics por serie y número. */
@Composable
fun PublisherFolderScreen(name: String) {
    val comics = Library.comics.filter { it.cvIssueID != null && (it.cvPublisher?.takeIf { p -> p.isNotBlank() } ?: NO_PUBLISHER) == name }
        .sortedWith(compareBy<LocalComic, String>(ComicFiles.naturalOrder) { it.seriesLabel }
                        .thenComparator { a, b -> ComicFiles.naturalOrder.compare(a.cvIssueNumber ?: "", b.cvIssueNumber ?: "") })
    Column(Modifier.fillMaxSize()) {
        BackBar(name) { Nav.pop() }
        ComicGrid(comics) {
            Text(if (comics.size == 1) "1 cómic" else "${comics.size} cómics", color = AppColors.accent, fontWeight = FontWeight.Bold)
        }
    }
}

/** Grilla de tapas con un encabezado arriba (que ocupa todo el ancho). */
@Composable
fun ComicGrid(comics: List<LocalComic>, tab: Tab? = null, header: @Composable () -> Unit) {
    val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    // En la pantalla principal de la pestaña: tocar otra vez la pestaña sube hasta arriba.
    if (tab != null) {
        val taps = Nav.scrollTopTaps(tab)
        var seen by remember { mutableStateOf(taps) }
        androidx.compose.runtime.LaunchedEffect(taps) { if (taps != seen) { seen = taps; state.animateScrollToItem(0) } }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(Settings.coverSize.columns),
        state = state,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Column { header() } }
        items(comics, key = { it.id }) { comic -> LocalComicCard(comic) }
    }
}

/** Carpeta (Sin empezar, Leyendo, Leídos) con hasta 3 tapas apiladas. */
@Composable
fun FolderRow(title: String, comics: List<LocalComic>, onClick: () -> Unit) {
    Surface(onClick = onClick, color = cardColor(), shape = RoundedCornerShape(16.dp),
            border = cardBorder(), modifier = Modifier.fillMaxWidth().pressScale()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
            Box(Modifier.width(84.dp).height(76.dp)) {
                val covers = comics.take(3)
                if (covers.isEmpty()) {
                    Icon(Icons.Filled.Folder, contentDescription = null, tint = AppColors.ink2, modifier = Modifier.size(48.dp).align(Alignment.Center))
                }
                covers.reversed().forEachIndexed { i, comic ->
                    val depth = covers.size - 1 - i
                    LocalCover(comic, showProgress = false,
                               modifier = Modifier.width(50.dp - (depth * 6).dp).align(Alignment.CenterStart)
                                   .offset(x = (depth * 14).dp).rotate(depth * 5f))
                }
            }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(if (comics.size == 1) "1 cómic" else "${comics.size} cómics", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Tapa de un archivo tuyo: recuadro 2:3 con la imagen recortada y la barrita de avance. */
@Composable
fun LocalCover(comic: LocalComic, modifier: Modifier = Modifier, showProgress: Boolean = true) {
    val image by produceState<ImageBitmap?>(CoverCache.cached(comic.id), comic.id) { value = CoverCache.load(comic) }
    Box(modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(AppColors.chip)) {
        image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (showProgress && comic.reading) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.45f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(comic.progress).background(AppColors.accent))
            }
        }
    }
}

/** Tarjeta de un cómic en la grilla: tocar abre su ficha; mantener apretado, el menú. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LocalComicCard(comic: LocalComic, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(Modifier.pressScale().combinedClickable(onClick = { Nav.showDetail(comic) }, onLongClick = { menu = true })) {
            LocalCover(comic, Modifier.fillMaxWidth())
            Text(comic.displayTitle, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                 maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(if (comic.started) comic.progressText() else "${comic.pageCount} páginas", color = AppColors.ink2,
                 style = MaterialTheme.typography.labelSmall, maxLines = 2)
        }
        ComicMenu(comic, menu, onDismiss = { menu = false })
    }
}

/** Menú de cada cómic (mantener apretado). */
@Composable
fun ComicMenu(comic: LocalComic, expanded: Boolean, onDismiss: () -> Unit, extra: @Composable (() -> Unit)? = null) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var addingToList by remember { mutableStateOf(false) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(readLabel(comic)) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null) },
                         onClick = { onDismiss(); Nav.read(comic) })
        DropdownMenuItem(text = { Text("Ver el cómic") }, leadingIcon = { Icon(Icons.Filled.Info, null) },
                         onClick = { onDismiss(); Nav.showDetail(comic) })
        extra?.invoke()
        DropdownMenuItem(text = { Text("Agregar a una lista") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                         onClick = { onDismiss(); addingToList = true })
        DropdownMenuItem(text = { Text(if (comic.cvIssueID == null) "Elegir ficha de Comic Vine" else "Cambiar ficha de Comic Vine") },
                         leadingIcon = { Icon(Icons.Filled.Link, null) },
                         onClick = { onDismiss(); Nav.push(Route.LinkPicker(comic.id)) })
        DropdownMenuItem(text = { Text(if (comic.isCollection) "Números de este TPB" else "¿Es un TPB? Elegí qué números trae") },
                         leadingIcon = { Icon(Icons.AutoMirrored.Filled.LibraryBooks, null) },
                         onClick = { onDismiss(); Nav.push(Route.TPBEditor(comic.id)) })
        DropdownMenuItem(text = { Text(if (comic.finished) "Marcar como no leído" else "Marcar como leído") },
                         leadingIcon = { Icon(if (comic.finished) Icons.Filled.RemoveDone else Icons.Filled.DoneAll, null) },
                         onClick = { onDismiss(); Library.setFinished(comic.id, !comic.finished) })
        DropdownMenuItem(text = { Text("Cambiar nombre") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                         onClick = { onDismiss(); renaming = true })
        DropdownMenuItem(text = { Text("Borrar", color = MaterialTheme.colorScheme.error) },
                         leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                         onClick = { onDismiss(); deleting = true })
    }
    if (renaming) RenameDialog(comic) { renaming = false }
    if (deleting) DeleteDialog(comic) { deleting = false }
    if (addingToList) AddToListSheet(ListItem.from(comic)) { addingToList = false }
}

fun readLabel(comic: LocalComic) = when {
    comic.finished -> "Volver a leer"
    comic.started -> "Seguir leyendo"
    else -> "Leer"
}

@Composable
private fun RenameDialog(comic: LocalComic, onDone: () -> Unit) {
    var name by remember { mutableStateOf(comic.displayTitle) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Cambiar nombre") },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, colors = fieldColors()) },
        confirmButton = { TextButton(onClick = { Library.rename(comic.id, name); onDone() }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancelar") } },
    )
}

@Composable
private fun DeleteDialog(comic: LocalComic, onDeleted: () -> Unit = {}, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("¿Borrar «${comic.displayTitle}»?") },
        text = { Text("Se borra el archivo de este teléfono.") },
        confirmButton = {
            TextButton(onClick = { Library.delete(comic.id); onDone(); onDeleted() }) { Text("Borrar", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancelar") } },
    )
}

/** Ficha de un archivo tuyo (la simple: Leer, ficha de Comic Vine, cambiar nombre y borrar). */
@Composable
fun LocalComicDetailScreen(comic: LocalComic, onBack: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BackBar("") { onBack() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
               horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LocalCover(comic, Modifier.width(190.dp))
            Text(comic.displayTitle, color = AppColors.ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
            Text(buildString {
                append("${comic.pageCount} páginas")
                if (comic.started) append(" · ${comic.progressText()}")
            }, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            PrimaryButton(readLabel(comic)) { Nav.read(comic) }
            SecondaryButton(if (comic.finished) "Marcar como no leído" else "Marcar como leído",
                            if (comic.finished) Icons.Filled.RemoveDone else Icons.Filled.DoneAll) {
                Library.setFinished(comic.id, !comic.finished)
            }
            val cv = comic.cvIssueID
            if (cv != null) {
                SecondaryButton("Ver la ficha de Comic Vine", Icons.Filled.Info) { Nav.push(Route.Issue(cv, comic.displayTitle)) }
            }
            SecondaryButton(if (cv == null) "Elegir ficha de Comic Vine" else "Cambiar ficha de Comic Vine", Icons.Filled.Link) {
                Nav.push(Route.LinkPicker(comic.id))
            }
            AddToListButton(ListItem.from(comic))
            TPBContentsButton(comic)
            comic.contents?.takeIf { it.isNotEmpty() }?.let { list ->
                Text("Trae: " + list.joinToString(", ") { it.title }, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            SecondaryButton("Cambiar nombre", Icons.Filled.Edit) { renaming = true }
            SecondaryButton("Borrar", Icons.Filled.Delete) { deleting = true }
            Text("Archivo: ${comic.title}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                 modifier = Modifier.padding(vertical = 16.dp))
        }
    }
    if (renaming) RenameDialog(comic) { renaming = false }
    if (deleting) DeleteDialog(comic, onDeleted = onBack) { deleting = false }
}

/** Nombre de la serie de un archivo con ficha ("Batman (2016)"). */
val LocalComic.seriesLabel: String
    get() = (cvSeriesName ?: displayTitle) + (cvSeriesYear?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")

/**
 * Carpeta de una serie: tus números a color y, si está prendido en Perfil, los que te faltan en gris
 * (de Comic Vine, de a 100, como mucho 500). "Tenés X de Y". `seriesID` null = los que no tienen ficha.
 */
@Composable
fun SeriesFolderScreen(seriesID: Int?) {
    val mine = Library.comics.filter { it.cvSeriesID == seriesID }
    if (seriesID == null) {
        Column(Modifier.fillMaxSize()) {
            BackBar("Sin ficha de Comic Vine") { Nav.pop() }
            ComicGrid(mine.sortedWith(compareBy(ComicFiles.naturalOrder) { it.displayTitle })) {
                Text("Mantené apretado un cómic y tocá \"Elegir ficha de Comic Vine\" para unirlo.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }
    val title = mine.firstOrNull()?.seriesLabel ?: "Serie"
    // Si leés un cómic desde acá, "Siguiente número" sigue esta serie.
    BrowsingAs(ReadContext(ReadContext.Kind.SERIES, seriesID, mine.firstOrNull()?.cvSeriesName ?: title))
    val (state, _) = rememberLoad("carpeta-$seriesID") {
        val all = mutableListOf<CVIssue>()
        var total = Int.MAX_VALUE
        while (all.size < total && all.size < 500) {
            val (page, t) = ComicVine.issuesOfSeries(seriesID, all.size, ascending = true)
            total = t
            if (page.isEmpty()) break
            all += page
        }
        all.toList()
    }
    val issues = (state as? Load.Done)?.value.orEmpty()
    Page(title) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Text(if (issues.isNotEmpty()) "Tenés ${issues.count { i -> mine.any { it.cvIssueID == i.id } || Library.collectedIssues.containsKey(i.id) }} de ${issues.size}"
                     else "${mine.size} ${if (mine.size == 1) "cómic" else "cómics"}",
                     color = AppColors.accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                AccentLink("Ficha de la serie") { Nav.push(Route.Series(seriesID, mine.firstOrNull()?.cvSeriesName ?: title)) }
            }
        }
        if (state is Load.Loading && Settings.showMissing) item { LoadingRow("Buscando los números de la serie…") }
        if (issues.isEmpty() || !Settings.showMissing) {
            items(mine.sortedWith(compareBy(ComicFiles.naturalOrder) { it.cvIssueNumber ?: "" }), key = { it.id }) { c ->
                IssueRow(CVIssue(c.cvIssueID ?: 0, c.cvIssueName, c.cvIssueNumber, c.cvCoverDate, null, CVImage(c.cvCoverURL, c.cvCoverURL))) {
                    Nav.showDetail(c)
                }
            }
        } else {
            items(issues, key = { it.id }) { issue ->
                val owned = mine.firstOrNull { it.cvIssueID == issue.id }
                IssueRow(issue, gray = owned == null && !Library.collectedIssues.containsKey(issue.id), seriesName = mine.firstOrNull()?.cvSeriesName) {
                    if (owned != null) Nav.showDetail(owned) else Nav.push(Route.Issue(issue.id, CVText.issueTitle(title, issue.issueNumber)))
                }
            }
        }
        item { AttributionFooter(null) }
    }
}

/** "Fuentes" en la Biblioteca: catálogos JSON y tu página WordPress (SourcesScreens.kt). */
@Composable
private fun SourcesRow() {
    SourceStore.load()
    WordPressSettings.load()
    val count = SourceStore.sources.size + if (WordPressClient.normalized(WordPressSettings.site) != null) 1 else 0
    SettingsRow(Icons.Filled.CloudDownload, "Fuentes",
                when (count) { 0 -> "Catálogos de cómics para descargar"; 1 -> "1 fuente"; else -> "$count fuentes" }) {
        Nav.push(Route.Sources)
    }
}
