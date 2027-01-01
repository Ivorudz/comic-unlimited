package com.comicunlimited.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Mis listas (Biblioteca → Listas), como CustomLists.swift en el iPhone:
// listas propias con tu orden, armadas a mano ("Agregar a una lista") o desde una lista .cbl
// (archivo, link o la colección pública CBL-ReadingLists). Se guardan en files/mis-listas.json
// (solo nombres, códigos de Comic Vine y links de portadas; nunca imágenes).

data class ListItem(
    /** "cv:123" (un número de Comic Vine), "file:ID" (un archivo tuyo sin ficha) o "cbl:i:título". */
    val id: String, val cvID: Int?, val localID: String?, val title: String,
    val series: String?, val number: String?, val year: String?, val cover: String?,
) {
    fun toJson() = JSONObject().apply {
        put("id", id); cvID?.let { put("cvID", it) }; localID?.let { put("localID", it) }; put("title", title)
        series?.let { put("series", it) }; number?.let { put("number", it) }; year?.let { put("year", it) }; cover?.let { put("cover", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = ListItem(o.getString("id"), o.int("cvID"), o.str("localID"), o.optString("title"),
                                                o.str("series"), o.str("number"), o.str("year"), o.str("cover"))

        fun comicVine(cvID: Int, title: String, series: String?, number: String?, year: String?, cover: String?) =
            ListItem("cv:$cvID", cvID, null, title, series, number, year, cover)

        /** Un cómic de tu Biblioteca (con su ficha de Comic Vine si la tiene). */
        fun from(comic: LocalComic): ListItem {
            comic.cvIssueID?.let { cv ->
                return comicVine(cv, comic.displayTitle, comic.cvSeriesName, comic.cvIssueNumber, comic.cvCoverDate?.take(4), comic.cvCoverURL)
            }
            val info = FileNameInfo(comic.title)
            return ListItem("file:${comic.id}", null, comic.id, comic.displayTitle, info.series, info.number, info.year?.toString(), null)
        }

        fun from(d: CVIssueDetail) = comicVine(d.id, d.title, d.volume?.name, d.issueNumber, d.coverDate?.take(4), d.image?.small)
    }
}

data class CustomList(val id: Int, val name: String, val items: List<ListItem>, val created: Long, val origin: String?) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("name", name); put("created", created); origin?.let { put("origin", it) }
        put("items", JSONArray(items.map { it.toJson() }))
    }

    companion object {
        fun fromJson(o: JSONObject) = CustomList(o.getInt("id"), o.optString("name", "Mi lista"),
                                                 o.optJSONArray("items")?.objectList()?.map(ListItem::fromJson) ?: emptyList(),
                                                 o.optLong("created"), o.str("origin"))
    }
}

object CustomListStore {
    val lists = mutableStateListOf<CustomList>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "mis-listas.json")

    fun load() {
        if (loaded) return
        loaded = true
        runCatching { JSONArray(file.readText()).objectList().forEach { runCatching { lists += CustomList.fromJson(it) } } }
    }

    fun list(id: Int): CustomList? { load(); return lists.firstOrNull { it.id == id } }

    fun create(name: String, items: List<ListItem> = emptyList(), origin: String? = null): CustomList {
        load()
        val seen = HashSet<String>()
        val list = CustomList((1..Int.MAX_VALUE).random(), name.trim().ifEmpty { "Mi lista" }, items.filter { seen.add(it.id) },
                              System.currentTimeMillis(), origin)
        lists.add(0, list)
        save()
        return list
    }

    fun rename(id: Int, name: String) { if (name.isNotBlank()) update(id) { it.copy(name = name.trim()) } }
    fun delete(id: Int) { lists.removeAll { it.id == id }; save() }
    fun contains(item: ListItem, id: Int) = list(id)?.items?.any { it.id == item.id } == true
    fun add(item: ListItem, id: Int) = update(id) { l -> if (l.items.any { it.id == item.id }) l else l.copy(items = l.items + item) }
    fun remove(item: ListItem, id: Int) = update(id) { l -> l.copy(items = l.items.filter { it.id != item.id }) }

    fun move(id: Int, from: Int, to: Int) = update(id) { l ->
        if (from !in l.items.indices || to !in l.items.indices) l
        else l.copy(items = l.items.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Completa nombres y portadas de Comic Vine (de a 100 números por consulta). */
    suspend fun fillFromComicVine(id: Int) {
        if (!Settings.hasComicVine) return
        val ids = list(id)?.items?.filter { it.cover == null }?.mapNotNull { it.cvID }?.distinct() ?: return
        if (ids.isEmpty()) return
        val found = runCatching { ComicVine.issues(ids) }.getOrNull()?.associateBy { it.id } ?: return
        update(id) { l ->
            l.copy(items = l.items.map { item ->
                val issue = item.cvID?.let(found::get) ?: return@map item
                val series = issue.volume?.name
                item.copy(cover = issue.image?.small ?: item.cover,
                          series = series ?: item.series,
                          title = if (series != null) CVText.issueTitle(series, issue.issueNumber) else item.title,
                          number = issue.issueNumber ?: item.number,
                          year = issue.coverDate?.take(4) ?: item.year)
            })
        }
    }

    /** Pasa una lista .cbl (ya leída) a una lista propia. */
    fun create(order: SavedReadingOrder, origin: String): CustomList {
        val items = order.items.mapIndexed { i, entry ->
            val title = CVText.issueTitle(entry.series, entry.number)
            val year = entry.coverDate?.take(4)
            entry.cvID?.let { ListItem.comicVine(it, title, entry.series, entry.number, year, null) }
                // Sin código de Comic Vine: igual queda en su lugar.
                ?: ListItem("cbl:$i:$title", null, null, title, entry.series, entry.number, year, null)
        }
        return create(order.name, items, origin)
    }

    private fun update(id: Int, change: (CustomList) -> CustomList) {
        load()
        val i = lists.indexOfFirst { it.id == id }
        if (i < 0) return
        lists[i] = change(lists[i])
        save()
    }

    /** Lo que llegó de tu cuenta (otro teléfono). La más nueva, arriba. */
    fun restore(put: List<CustomList>, drop: Set<Int>) {
        load()
        val ids = put.map { it.id }.toSet() + drop
        val all = (lists.filter { it.id !in ids } + put).sortedByDescending { it.created }
        lists.clear()
        lists.addAll(all)
        save()
    }

    private fun save() {
        AccountProgress.changed()
        val tmp = File(file.path + ".tmp")
        runCatching { tmp.writeText(JSONArray(lists.map { it.toJson() }).toString()); tmp.renameTo(file) }
    }

    /** El cómic tuyo que corresponde a ese elemento de la lista. */
    fun owned(item: ListItem): LocalComic? {
        // (En otro teléfono el mismo archivo tiene otro código: se busca por el nombre.)
        item.localID?.let { id -> return Library.comic(id) ?: Library.comics.firstOrNull { it.displayTitle.equals(item.title, ignoreCase = true) } }
        val cv = item.cvID ?: return null
        return Library.byIssue(cv) ?: Library.collectedIssues[cv]
    }

    fun isIn(comic: LocalComic, item: ListItem) = item.localID == comic.id || (item.cvID != null && comic.cvIssueID == item.cvID)
}

// MARK: - Biblioteca → Listas

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomListsScreen() {
    CustomListStore.load()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var naming by remember { mutableStateOf(false) }
    var askingLink by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun importCBL(origin: String, load: suspend () -> SavedReadingOrder) {
        message = null
        working = true
        scope.launch {
            try {
                val order = load()
                val list = CustomListStore.create(order, origin)
                val owned = list.items.count { CustomListStore.owned(it) != null }
                message = "Se armó \"${list.name}\": ${list.items.size} números, tenés $owned."
                working = false
                CustomListStore.fillFromComicVine(list.id)
            } catch (e: Exception) {
                working = false
                message = e.message ?: "No se pudo leer la lista."
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        importCBL("Lista .cbl") {
            withContext(Dispatchers.IO) {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw CBLException("No se pudo abrir el archivo.")
                val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringBeforeLast('.') ?: "Lista"
                CBLCatalog.fromFile(text, name)
            }
        }
    }

    Page("Mis listas") {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Nueva lista", Icons.Filled.AddCircleOutline, Modifier.weight(1f)) { naming = true }
                    Box(Modifier.weight(1f)) {
                        SecondaryButton("Subir .cbl", Icons.Filled.Download) { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Subir un archivo .cbl") }, leadingIcon = { Icon(Icons.Filled.Description, null) },
                                             onClick = { menu = false; picker.launch(arrayOf("*/*")) })
                            DropdownMenuItem(text = { Text("Pegar el link de una lista .cbl") }, leadingIcon = { Icon(Icons.Filled.Link, null) },
                                             onClick = { menu = false; askingLink = true })
                            DropdownMenuItem(text = { Text("Buscar en la colección de listas") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                                             onClick = { menu = false; searching = true })
                        }
                    }
                }
                if (working) LoadingRow("Armando la lista…")
                message?.let { Text(it, color = AppColors.ink) }
            }
        }
        if (CustomListStore.lists.isEmpty()) {
            item {
                Text("Todavía no tenés listas. Armá una con \"Nueva lista\" y sumale cómics desde el menú de cada cómic (mantenelo apretado → Agregar a una lista) o desde la ficha de cualquier número. También podés subir una lista .cbl con un orden de lectura.",
                     color = AppColors.ink2, modifier = Modifier.padding(top = 16.dp))
            }
        }
        items(CustomListStore.lists, key = { it.id }) { list ->
            Box(Modifier.padding(top = 10.dp)) { ListFolderCard(list) { Nav.push(Route.CustomList(list.id)) } }
        }
    }

    if (naming) NameDialog("Nueva lista", "", "Nombre (por ejemplo: Orden de Batman)", "Crear", { naming = false }) { CustomListStore.create(it) }
    if (askingLink) NameDialog("Link de una lista .cbl", "", "https://…/lista.cbl", "Bajar", { askingLink = false },
                               note = "Sirve el link de GitHub o el link directo al archivo.") { link ->
        importCBL("Lista .cbl (link)") { CBLCatalog.download(link) }
    }
    if (searching) {
        ModalBottomSheet(onDismissRequest = { searching = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                         containerColor = AppColors.paper) {
            CBLSearchSheet { entry ->
                searching = false
                importCBL("Colección CBL-ReadingLists") { CBLCatalog.download(entry) }
            }
        }
    }
}

/** Carpeta de una lista: hasta 3 tapas de las que tenés y "Tenés X de Y". */
@Composable
private fun ListFolderCard(list: CustomList, onClick: () -> Unit) {
    val owned = list.items.mapNotNull { CustomListStore.owned(it) }
    Surface(onClick = onClick, color = AppColors.card, shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AppColors.line), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
            Box(Modifier.width(84.dp).height(76.dp)) {
                val covers = owned.distinctBy { it.id }.take(3)
                if (covers.isEmpty()) {
                    Icon(Icons.Filled.FormatListNumbered, null, tint = AppColors.ink2, modifier = Modifier.size(44.dp).align(Alignment.Center))
                }
                covers.reversed().forEachIndexed { i, comic ->
                    val depth = covers.size - 1 - i
                    LocalCover(comic, showProgress = false, modifier = Modifier.width(50.dp - (depth * 6).dp).align(Alignment.CenterStart)
                        .offset(x = (depth * 14).dp).rotate(depth * 5f))
                }
            }
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(list.name, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                     maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (list.items.isEmpty()) "Vacía" else "Tenés ${owned.size} de ${list.items.size}",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Ventanita para escribir un nombre o un link. */
@Composable
fun NameDialog(title: String, initial: String, placeholder: String, confirm: String, onDismiss: () -> Unit,
               note: String? = null, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                note?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text(placeholder) }, colors = fieldColors())
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text); onDismiss() }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Buscar una lista en la colección pública CBL-ReadingLists. */
@Composable
private fun CBLSearchSheet(onChoose: (CBLEntry) -> Unit) {
    var query by remember { mutableStateOf("") }
    var paths by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try { paths = CBLCatalog.paths() } catch (e: Exception) { errorText = e.message ?: "No se pudo bajar el índice de listas." }
        loading = false
    }
    val results = remember(query, paths) { if (query.trim().length >= 3) CBLCatalog.search(query, paths) else emptyList() }
    LazyColumn(Modifier.fillMaxWidth().height(560.dp).imePadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Buscar una lista", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                SearchField(query, "Buscar (por ejemplo: Civil War)", { query = it })
                Text("Órdenes de lectura de CBRO, CMRO, League of Comic Geeks, Marvel Guides y otros, de la colección pública CBL-ReadingLists.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (loading) item { LoadingRow("Bajando el índice de listas…") }
        errorText?.let { t -> item { Text(t, color = AppColors.ink, modifier = Modifier.padding(top = 10.dp)) } }
        items(results, key = { it.path }) { entry ->
            Column(Modifier.fillMaxWidth().clickable { onChoose(entry) }.padding(vertical = 10.dp)) {
                Text(entry.title, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                Text(entry.folder, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                ReadingSource.name(entry.source)?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodySmall) }
            }
            Divider()
        }
        if (!loading && query.trim().length >= 3 && results.isEmpty() && errorText == null) {
            item { Text("No encontré listas con ese nombre. Probá con menos palabras.", color = AppColors.ink2, modifier = Modifier.padding(top = 10.dp)) }
        }
    }
}

// MARK: - Una lista

@Composable
fun CustomListScreen(listID: Int) {
    val list = CustomListStore.list(listID)
    var editing by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    BrowsingAs(list?.let { ReadContext(ReadContext.Kind.LIST, listID, it.name) })
    LaunchedEffect(listID) { CustomListStore.fillFromComicVine(listID) }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BackBar(list?.name ?: "Lista") { Nav.pop() } }
            if (list != null) {
                if (list.items.isNotEmpty()) TextButton(onClick = { editing = !editing }) {
                    Text(if (editing) "Listo" else "Editar", color = AppColors.accent, fontWeight = FontWeight.Bold)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más opciones", tint = AppColors.ink) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Cambiar nombre") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                         onClick = { menu = false; renaming = true })
                        DropdownMenuItem(text = { Text("Borrar lista", color = MaterialTheme.colorScheme.error) },
                                         leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                         onClick = { menu = false; deleting = true })
                    }
                }
            }
        }
        if (list == null) {
            Text("Esta lista ya no existe.", color = AppColors.ink2, modifier = Modifier.padding(18.dp))
            return@Column
        }
        val owned = list.items.count { CustomListStore.owned(it) != null }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
            item {
                Column(Modifier.padding(top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (list.items.isEmpty()) "Lista vacía" else "Tenés $owned de ${list.items.size}",
                         color = AppColors.accent, fontWeight = FontWeight.Bold)
                    list.origin?.let { Text("Salió de: $it", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
                    // El primero de la lista que tenés y no terminaste (si terminaste todos, el primero que tengas).
                    val mine = list.items.mapNotNull { CustomListStore.owned(it) }
                    val next = mine.firstOrNull { !it.finished } ?: mine.firstOrNull()
                    if (next != null) {
                        PrimaryButton(when {
                            next.finished -> "Volver a leer en orden"
                            next.started -> "Seguir leyendo en orden"
                            else -> "Leer en orden"
                        }) { Nav.read(next, ReadContext(ReadContext.Kind.LIST, listID, list.name)) }
                        Text("Abre ${next.displayTitle}. Al terminar, \"Siguiente número\" sigue esta lista.",
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                    // Bajar de tus catálogos todos los que te faltan (BulkDownload.kt).
                    MissingDownloadButton(list.name, list.items.filter { it.localID == null && CustomListStore.owned(it) == null }
                        .mapNotNull { item -> item.series?.takeIf { it.isNotBlank() }?.let { WantedIssue.of(item.cvID, it, item.number, item.year) } }
                        .distinctBy { it.id })
                    if (list.items.any { it.cvID != null }) {
                        CreateClubButton("list", "$listID", list.name, list.items.firstOrNull { it.cover != null }?.cover) {
                            list.items.mapNotNull { i -> i.cvID?.let { ClubItem(it, i.title, i.cover) } }.distinctBy { it.id }
                        }
                    }
                    if (list.items.isNotEmpty()) {
                        Text("Tocá Editar para cambiar el orden o sacar números. Para sumar cómics: mantené apretado un cómic de la Biblioteca → Agregar a una lista, o desde la ficha de cualquier número.",
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            itemsIndexed(list.items, key = { _, it -> it.id }) { index, item ->
                ListRow(item, index + 1, editing,
                        onUp = { CustomListStore.move(listID, index, index - 1) },
                        onDown = { CustomListStore.move(listID, index, index + 1) },
                        onRemove = { CustomListStore.remove(item, listID) },
                        isFirst = index == 0, isLast = index == list.items.lastIndex)
                Divider()
            }
        }
    }
    if (renaming && list != null) NameDialog("Cambiar nombre", list.name, "Nombre", "Guardar", { renaming = false }) { CustomListStore.rename(listID, it) }
    if (deleting && list != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("¿Borrar la lista \"${list.name}\"?") },
            text = { Text("Solo se borra la lista. Tus cómics siguen en la Biblioteca.") },
            confirmButton = { TextButton(onClick = { deleting = false; CustomListStore.delete(listID); Nav.pop() }) { Text("Borrar lista", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun ListRow(item: ListItem, position: Int, editing: Boolean, onUp: () -> Unit, onDown: () -> Unit, onRemove: () -> Unit,
                    isFirst: Boolean, isLast: Boolean) {
    val comic = CustomListStore.owned(item)
    val open: (() -> Unit)? = when {
        editing -> null
        item.cvID != null -> { { Nav.push(Route.Issue(item.cvID, item.title)) } }
        comic != null -> { { Nav.showDetail(comic) } }
        item.localID == null -> { { Nav.push(Route.FindInSources(item.series ?: item.title, item.number)) } }
        else -> null
    }
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().let { if (open != null) it.clickable(onClick = open) else it }.padding(vertical = 8.dp)) {
        Text("$position", color = AppColors.ink2, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
             modifier = Modifier.widthIn(min = 26.dp))
        if (comic != null) LocalCover(comic, Modifier.width(48.dp), showProgress = false)
        else RemoteCover(item.cover, Modifier.width(48.dp), gray = true)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = if (comic != null) AppColors.ink else AppColors.ink2, fontWeight = FontWeight.SemiBold, maxLines = 2,
                 overflow = TextOverflow.Ellipsis)
            when {
                comic == null -> Text(if (item.localID != null) "Ya no está en tu Biblioteca" else "Te falta · Descargar",
                                      color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                item.cvID != null && comic.cvIssueID != item.cvID -> InTPBLabel(comic)
                comic.finished -> Text("Leído ✓", color = AppColors.accent, style = MaterialTheme.typography.bodySmall)
                comic.started -> Text("Página ${(comic.lastPage ?: 0) + 1} de ${comic.pageCount}", color = AppColors.ink2,
                                      style = MaterialTheme.typography.bodySmall)
                else -> Text("Lo tenés", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (editing) {
            IconButton(onClick = onUp, enabled = !isFirst) { Icon(Icons.Filled.KeyboardArrowUp, "Subir", tint = AppColors.ink) }
            IconButton(onClick = onDown, enabled = !isLast) { Icon(Icons.Filled.KeyboardArrowDown, "Bajar", tint = AppColors.ink) }
            IconButton(onClick = onRemove) { Icon(Icons.Filled.RemoveCircleOutline, "Sacar de la lista", tint = MaterialTheme.colorScheme.error) }
        }
    }
}

// MARK: - Agregar a una lista

/** Botón "Agregar a una lista" (fichas). */
@Composable
fun AddToListButton(item: ListItem) {
    CustomListStore.load()
    var open by remember { mutableStateOf(false) }
    val count = CustomListStore.lists.count { l -> l.items.any { it.id == item.id } }
    SecondaryButton(if (count == 0) "Agregar a una lista" else "En $count ${if (count == 1) "lista" else "listas"} · Agregar a otra",
                    Icons.AutoMirrored.Filled.PlaylistAdd) { open = true }
    if (open) AddToListSheet(item) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToListSheet(item: ListItem, onDismiss: () -> Unit) {
    CustomListStore.load()
    var newName by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AppColors.paper) {
        LazyColumn(Modifier.fillMaxWidth().imePadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            item {
                Text("Agregar a una lista", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                Text(item.title, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newName, { newName = it }, singleLine = true, placeholder = { Text("Nueva lista") },
                                      shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.weight(1f))
                    TextButton(onClick = { CustomListStore.create(newName, listOf(item)); onDismiss() }, enabled = newName.isNotBlank()) {
                        Text("Crear y agregar", fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (CustomListStore.lists.isNotEmpty()) item { SectionTitle("Tus listas") }
            items(CustomListStore.lists, key = { it.id }) { list ->
                val inside = list.items.any { it.id == item.id }
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (inside) CustomListStore.remove(item, list.id) else CustomListStore.add(item, list.id)
                    }.padding(vertical = 10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(list.name, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                        Text("${list.items.size} números", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(if (inside) Icons.Filled.CheckCircle else Icons.Filled.AddCircleOutline,
                         if (inside) "Está en la lista" else "Agregar", tint = if (inside) AppColors.accent else AppColors.ink2)
                }
                Divider()
            }
        }
    }
}
