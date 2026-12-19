package com.comicunlimited.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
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

/** Hacia dónde ir desde cualquier pestaña: abrir el lector o la ficha de un cómic tuyo. */
object Nav {
    var reader by mutableStateOf<String?>(null)
    var libraryDetail by mutableStateOf<String?>(null)
    /** Pestaña pedida antes de que se arme la pantalla (por ejemplo, al abrir un archivo desde otra app). */
    var pendingTab: Tab? = null
    var selectTab: (Tab) -> Unit = { pendingTab = it }

    fun read(comic: LocalComic) {
        Library.opened(comic.id)
        reader = comic.id
    }

    /** Importar (desde el botón ＋ o desde "Abrir con" de otra app). */
    var importing by mutableStateOf(false)
    var importMessage by mutableStateOf<String?>(null)

    suspend fun importFiles(context: android.content.Context, uris: List<android.net.Uri>) {
        if (uris.isEmpty() || importing) return
        importing = true
        importMessage = null
        importMessage = Library.import(context, uris).message
        importing = false
    }

    fun showDetail(comic: LocalComic) {
        libraryDetail = comic.id
        selectTab(Tab.BIBLIOTECA)
    }
}

private enum class LibraryMode(val label: String) { TODOS("Todos"), ESTADO("Estado") }
private enum class LibrarySort(val label: String) { RECIENTES("Recientes"), AZ("A–Z"), LEIDOS("Último leído") }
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
    val detail = Nav.libraryDetail?.let { Library.comic(it) }
    if (detail != null) {
        BackHandler { Nav.libraryDetail = null }
        LocalComicDetailScreen(detail, onBack = { Nav.libraryDetail = null })
        return
    }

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
            }
        }

    ComicGrid(if (mode == LibraryMode.TODOS) shown else emptyList()) {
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
                Text("Importando…", color = AppColors.ink2)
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
            return@ComicGrid
        }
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

/** Grilla de tapas con un encabezado arriba (que ocupa todo el ancho). */
@Composable
private fun ComicGrid(comics: List<LocalComic>, header: @Composable () -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(Settings.coverSize.columns),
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
private fun FolderRow(title: String, comics: List<LocalComic>, onClick: () -> Unit) {
    Surface(onClick = onClick, color = AppColors.card, shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AppColors.line), modifier = Modifier.fillMaxWidth()) {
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
        Column(Modifier.combinedClickable(onClick = { Nav.showDetail(comic) }, onLongClick = { menu = true })) {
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
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(readLabel(comic)) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null) },
                         onClick = { onDismiss(); Nav.read(comic) })
        DropdownMenuItem(text = { Text("Ver el cómic") }, leadingIcon = { Icon(Icons.Filled.Info, null) },
                         onClick = { onDismiss(); Nav.showDetail(comic) })
        extra?.invoke()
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

/** Ficha de un archivo tuyo (sin ficha de Comic Vine todavía: llega en la etapa 3). */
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
            SecondaryButton("Cambiar nombre", Icons.Filled.Edit) { renaming = true }
            SecondaryButton("Borrar", Icons.Filled.Delete) { deleting = true }
            Text("La ficha de Comic Vine (autores, de qué se trata, arcos) llega en la próxima etapa.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 16.dp))
        }
    }
    if (renaming) RenameDialog(comic) { renaming = false }
    if (deleting) DeleteDialog(comic, onDeleted = onBack) { deleting = false }
}
