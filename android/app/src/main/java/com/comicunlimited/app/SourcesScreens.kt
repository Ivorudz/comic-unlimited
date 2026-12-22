package com.comicunlimited.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.Normalizer

// Pantallas de "Fuentes" (Biblioteca → Fuentes), como SourcesViews.swift, WordPress.swift y
// FindInSourcesView del iPhone: tus fuentes, agregar una con su link, ver y descargar sus cómics,
// "Mi página WordPress" y "Buscar en tus fuentes" (botón Descargar de las fichas).

private const val SOURCES_NOTICE = "Agregá solo fuentes que tengan permiso para compartir esos cómics (por ejemplo, de dominio público o con licencia libre)."

private fun UriHandler.tryOpen(url: String) { runCatching { openUri(url) } }

private fun fold(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

private fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format("%.1f GB", bytes / 1e9)
    bytes >= 1_000_000 -> String.format("%.0f MB", bytes / 1e6)
    bytes >= 1_000 -> String.format("%.0f KB", bytes / 1e3)
    else -> "$bytes bytes"
}

// MARK: - Lista de fuentes

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SourcesScreen() {
    SourceStore.load()
    var adding by remember { mutableStateOf(false) }
    var toRemove by remember { mutableStateOf<SavedSource?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { SourceStore.checkForUpdates() }
    Page("Fuentes") {
        item {
            Text("Catálogos de cómics que agregás con el link de un JSON. Lo que descargues queda en tu Biblioteca.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        }
        item { Box(Modifier.padding(top = 16.dp)) { WordPressSiteCard() } }
        item {
            Box(Modifier.padding(top = 16.dp)) {
                PrimaryButton("Agregar fuente (JSON)", modifier = Modifier.fillMaxWidth()) { adding = true }
            }
        }
        errorText?.let { text -> item { Text(text, color = AppColors.accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp)) } }
        if (SourceStore.sources.isEmpty()) {
            item { Text("Todavía no agregaste fuentes.", color = AppColors.ink2, modifier = Modifier.padding(top = 20.dp)) }
        } else {
            items(SourceStore.sources.toList(), key = { it.url }) { source ->
                Box(Modifier.padding(top = 12.dp)) {
                    SourceCard(source.manifest, source.url, source.availableVersion,
                               Modifier.combinedClickable(onClick = { Nav.push(Route.Source(source.url)) },
                                                          onLongClick = { menuFor = source.url }))
                    DropdownMenu(expanded = menuFor == source.url, onDismissRequest = { menuFor = null }) {
                        if (source.availableVersion != null) {
                            DropdownMenuItem(text = { Text("Actualizar fuente") }, leadingIcon = { Icon(Icons.Filled.Download, null) }, onClick = {
                                menuFor = null
                                scope.launch {
                                    errorText = try { SourceStore.update(source.url); null } catch (e: Exception) { e.message }
                                }
                            })
                        }
                        DropdownMenuItem(text = { Text("Quitar fuente") }, leadingIcon = { Icon(Icons.Filled.Close, null) }, onClick = {
                            menuFor = null
                            toRemove = source
                        })
                    }
                }
            }
            item {
                Text("Mantené apretada una fuente para actualizarla o quitarla.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
            }
        }
        item { Text(SOURCES_NOTICE, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 24.dp)) }
        item {
            Text("Cómo armar una fuente: archivo FUENTES.md en el repositorio de la app.", color = AppColors.ink2,
                 style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (adding) AddSourceDialog { adding = false }
    toRemove?.let { source ->
        AlertDialog(
            onDismissRequest = { toRemove = null },
            title = { Text("¿Quitar esta fuente?") },
            text = { Text("Los cómics que ya descargaste siguen en tu Biblioteca.") },
            confirmButton = { TextButton(onClick = { SourceStore.remove(source.url); toRemove = null }) { Text("Quitar", color = AppColors.danger) } },
            dismissButton = { TextButton(onClick = { toRemove = null }) { Text("Cancelar") } },
        )
    }
}

/** Ficha de una fuente: nombre, versión, autor, licencia y cantidad de cómics. */
@Composable
private fun SourceCard(manifest: SourceManifest, link: String, newVersion: String?, modifier: Modifier = Modifier) {
    Surface(color = AppColors.card, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, AppColors.line),
            modifier = Modifier.fillMaxWidth().then(modifier)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(manifest.name, color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium,
                     modifier = Modifier.weight(1f, fill = false))
                manifest.version?.let { Text("  v$it", color = AppColors.ink2, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.weight(1f))
                newVersion?.let {
                    Surface(color = AppColors.accent, shape = RoundedCornerShape(50)) {
                        Text("Nueva: v$it", color = AppColors.onAccent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
                             modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                    }
                }
            }
            manifest.description?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium) }
            Text(CVText.join(manifest.author, manifest.license?.let { "Licencia: $it" },
                             "${manifest.comics.size} ${if (manifest.comics.size == 1) "cómic" else "cómics"}"),
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            Text(link, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// MARK: - Agregar una fuente

@Composable
private fun AddSourceDialog(onDone: () -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<SourceManifest, String>?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Agregar fuente") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text("Pegá el link del JSON de la fuente. Antes de agregarla vas a ver de qué se trata.",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                }
                item {
                    OutlinedTextField(link, { link = it; preview = null; errorText = null }, singleLine = true,
                                      placeholder = { Text("https://…/fuente.json") }, colors = fieldColors(),
                                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                      shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                }
                item {
                    SecondaryButton(if (checking) "Revisando…" else "Revisar fuente", modifier = Modifier.fillMaxWidth()) {
                        if (checking || link.isBlank()) return@SecondaryButton
                        checking = true
                        errorText = null
                        preview = null
                        scope.launch {
                            try { preview = SourceStore.fetch(link) } catch (e: Exception) { errorText = e.message }
                            checking = false
                        }
                    }
                }
                errorText?.let { text -> item { Text(text, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) } }
                preview?.let { (manifest, _) ->
                    item { SourceCard(manifest, link.trim(), null) }
                    manifest.repository?.takeIf { it.startsWith("http") }?.let { repo -> item { AccentLink("Ver repositorio") { uri.tryOpen(repo) } } }
                    manifest.homepage?.takeIf { it.startsWith("http") }?.let { home -> item { AccentLink("Ver página de la fuente") { uri.tryOpen(home) } } }
                    item { Text(SOURCES_NOTICE, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = {
            val ready = preview
            TextButton(onClick = {
                if (ready != null) {
                    SourceStore.add(link, ready.first, ready.second)
                    onDone()
                }
            }, enabled = ready != null) { Text("Agregar fuente", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancelar") } },
    )
}

// MARK: - Cómics de una fuente

@Composable
fun SourceDetailScreen(url: String) {
    SourceStore.load()
    val source = SourceStore.source(url)
    var query by rememberSaveable { mutableStateOf("") }
    Page(source?.manifest?.name ?: "Fuente") {
        if (source == null) {
            item { Text("Esta fuente ya no está.", color = AppColors.ink2, modifier = Modifier.padding(top = 16.dp)) }
            return@Page
        }
        val q = fold(query.trim())
        val comics = source.manifest.comics.filter { c ->
            q.isEmpty() || fold("${c.title} ${c.series ?: ""} ${c.publisher ?: ""} ${c.year ?: ""}").contains(q)
        }
        item { Box(Modifier.padding(top = 6.dp)) { SourceCard(source.manifest, source.url, source.availableVersion) } }
        item { SearchField(query, "Buscar en esta fuente") { query = it } }
        if (comics.isEmpty()) {
            item {
                Text(if (source.manifest.comics.isEmpty()) "Esta fuente no tiene cómics." else "No hay cómics que coincidan.",
                     color = AppColors.ink2, modifier = Modifier.padding(top = 16.dp))
            }
        } else {
            items(comics, key = { it.download }) { comic -> SourceComicRow(comic) }
        }
        item {
            Text("Datos de la fuente \"${source.manifest.name}\". Las portadas se cargan de internet y pertenecen a sus dueños.",
                 color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 20.dp))
        }
    }
}

@Composable
private fun SearchField(value: String, placeholder: String, onSearch: (() -> Unit)? = null, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, contentDescription = "Borrar búsqueda") } },
        keyboardOptions = KeyboardOptions(imeAction = if (onSearch != null) ImeAction.Search else ImeAction.Done),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
        shape = RoundedCornerShape(14.dp), colors = fieldColors(),
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
    )
}

/** Botón redondo de descarga: avance, ✓ si ya está en la Biblioteca, o descargar / reintentar. */
@Composable
private fun DownloadButton(comic: SourceComic) {
    val key = comic.download
    val value = SourceStore.progress[key]
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        when {
            value != null -> {
                if (value < 0f) CircularProgressIndicator(Modifier.size(34.dp), color = AppColors.accent, strokeWidth = 3.dp)
                else {
                    CircularProgressIndicator(progress = { value.coerceAtLeast(0.02f) }, modifier = Modifier.size(34.dp),
                                              color = AppColors.accent, strokeWidth = 3.dp, trackColor = AppColors.line)
                    Text("${(value * 100).toInt()}%", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                }
            }
            key in SourceStore.queued ->
                Icon(Icons.Filled.Schedule, contentDescription = "En espera para descargar", tint = AppColors.ink2, modifier = Modifier.size(26.dp))
            key in SourceStore.downloaded ->
                Icon(Icons.Filled.CheckCircle, contentDescription = "Ya está en tu Biblioteca", tint = AppColors.accent, modifier = Modifier.size(30.dp))
            else -> IconButton(onClick = { SourceStore.download(comic) }) {
                val failed = SourceStore.failures[key] != null
                Icon(if (failed) Icons.Filled.Refresh else Icons.Filled.Download,
                     contentDescription = if (failed) "Reintentar" else "Descargar a la Biblioteca", tint = AppColors.accent, modifier = Modifier.size(28.dp))
            }
        }
    }
}

/** Un cómic de una fuente, con su botón para descargarlo a la Biblioteca. */
@Composable
fun SourceComicRow(comic: SourceComic) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            RemoteCover(comic.cover, Modifier.width(52.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(comic.title, color = AppColors.ink, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(CVText.join(comic.publisher, comic.year, comic.fileExtension.uppercase(), comic.size?.let { sizeText(it) }),
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                SourceStore.failures[comic.download]?.let {
                    Text(it, color = AppColors.accent, style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            DownloadButton(comic)
        }
        Divider(color = AppColors.line)
    }
}

// MARK: - Mi página WordPress

/** Tarjeta en Fuentes para escribir la dirección de tu página y entrar a ella. */
@Composable
private fun WordPressSiteCard() {
    WordPressSettings.load()
    val site = WordPressSettings.site
    var editing by remember { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    val host = WordPressClient.host(site)
    Card {
        Text("Mi página WordPress", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
        if (host != null && !editing) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { Nav.push(Route.WordPress) }.padding(vertical = 8.dp)) {
                Icon(Icons.Filled.Language, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(20.dp))
                Text(host, color = AppColors.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                     modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                Text("Ver publicaciones", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppColors.ink2)
            }
            AccentLink("Cambiar dirección") { draft = site; editing = true }
        } else {
            Text("Escribí la dirección de tu página (por ejemplo, misitio.com). La app va a leer sus publicaciones y descargar tus archivos.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(draft, { draft = it }, singleLine = true, placeholder = { Text("misitio.com") }, colors = fieldColors(),
                              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                              shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton("Guardar", enabled = WordPressClient.normalized(draft) != null) {
                    WordPressSettings.changeSite(draft)
                    WordPressPosts.clear()
                    editing = false
                }
                if (editing) TextButton(onClick = { editing = false }) { Text("Cancelar", color = AppColors.ink2) }
                if (editing && site.isNotEmpty()) TextButton(onClick = {
                    WordPressSettings.changeSite("")
                    WordPressPosts.clear()
                    editing = false
                }) { Text("Quitar", color = AppColors.danger) }
            }
        }
    }
}

/** Lo cargado de tu página (en memoria), para volver atrás desde una publicación sin cargar de nuevo. */
private object WordPressPosts {
    var posts by mutableStateOf<List<WPPost>>(emptyList())
    var page by mutableStateOf(0)
    var totalPages by mutableStateOf(1)
    var query by mutableStateOf("")
    var activeQuery = ""
    var loading by mutableStateOf(false)
    var errorText by mutableStateOf<String?>(null)
    var loadedSite = ""

    fun clear() {
        posts = emptyList(); page = 0; totalPages = 1; errorText = null; loadedSite = ""
    }

    suspend fun reload() {
        posts = emptyList(); page = 0; totalPages = 1
        activeQuery = query
        loadMore()
    }

    suspend fun loadMore() {
        val site = WordPressClient.normalized(WordPressSettings.site)
        if (site == null) { errorText = "Configurá la dirección de tu página en Fuentes."; return }
        if (loading) return
        loading = true
        errorText = null
        try {
            val (more, total) = WordPressClient.posts(site, page + 1, activeQuery)
            val known = posts.map { it.id }.toSet()
            posts = posts + more.filter { it.id !in known }
            page += 1
            totalPages = maxOf(total, 0)
            loadedSite = site
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            errorText = e.message
        } finally {
            loading = false
        }
    }
}

@Composable
fun WordPressScreen() {
    WordPressSettings.load()
    val scope = rememberCoroutineScope()
    val model = WordPressPosts
    LaunchedEffect(WordPressSettings.site) {
        if (model.posts.isEmpty() || model.loadedSite != WordPressClient.normalized(WordPressSettings.site)) model.reload()
    }
    Page(WordPressClient.host(WordPressSettings.site) ?: "Mi página") {
        item { SearchField(model.query, "Buscar en tu página", onSearch = { scope.launch { model.reload() } }) { model.query = it } }
        model.errorText?.let { text -> item { Text(text, color = AppColors.accent, modifier = Modifier.padding(top = 14.dp)) } }
        items(model.posts, key = { it.id }) { post -> PostRow(post, "") }
        item {
            when {
                model.loading -> LoadingRow("Cargando publicaciones…")
                model.page < model.totalPages && model.posts.isNotEmpty() ->
                    Box(Modifier.padding(top = 14.dp)) {
                        SecondaryButton("Ver más publicaciones", modifier = Modifier.fillMaxWidth()) { scope.launch { model.loadMore() } }
                    }
                model.posts.isEmpty() && model.errorText == null && model.page > 0 ->
                    Text("No hay publicaciones.", color = AppColors.ink2, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}

@Composable
private fun PostRow(post: WPPost, action: String) {
    Column(Modifier.fillMaxWidth().clickable { Nav.push(Route.WordPressPost(post)) }) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
            RemoteCover(post.cover, Modifier.width(52.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(post.titleText, color = AppColors.ink, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                post.dateText?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
            }
            if (action.isNotEmpty()) Text(action, color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppColors.ink2)
        }
        Divider(color = AppColors.line)
    }
}

// MARK: - Una publicación

@Composable
fun WordPressPostScreen(post: WPPost) {
    val uri = LocalUriHandler.current
    val links = remember(post.id) { WordPressClient.links(post.contentHTML) }
    val text = remember(post.id) { CVText.plain(post.contentHTML) }
    var expanded by remember { mutableStateOf(false) }
    val downloadable = links.filter { it.downloadable }
    val external = links.filter { !it.downloadable }
    Page(post.titleText) {
        item {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
                if (post.cover != null) {
                    RemoteCover(post.cover, Modifier.width(120.dp))
                    Spacer(Modifier.width(16.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(post.titleText, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                    post.dateText?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        item { SectionTitle("Descargar") }
        if (downloadable.isEmpty()) {
            item { Text("Esta publicación no tiene archivos que la app pueda descargar.", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium) }
        }
        items(downloadable, key = { "d" + it.original }) { link ->
            val comic = SourceComic(post.titleText, link.download ?: link.original, year = post.year, cover = post.cover)
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Icon(Icons.Filled.FolderZip, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(link.label, color = AppColors.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        SourceStore.failures[comic.download]?.let { failure ->
                            Text(failure, color = AppColors.accent, style = MaterialTheme.typography.labelSmall, maxLines = 5, overflow = TextOverflow.Ellipsis)
                            AccentLink("Abrir en el navegador", Icons.AutoMirrored.Filled.OpenInNew) { uri.tryOpen(link.original) }
                        }
                    }
                    DownloadButton(comic)
                }
                Divider(color = AppColors.line)
            }
        }
        if (external.isNotEmpty()) {
            item { SectionTitle("Otros links") }
            items(external, key = { "e" + it.original }) { link ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { uri.tryOpen(link.original) }.padding(vertical = 10.dp)) {
                        Icon(Icons.Filled.Language, contentDescription = null, tint = AppColors.ink2, modifier = Modifier.size(20.dp))
                        Text(link.label, color = AppColors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                             modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                        Text("Abrir en el navegador", color = AppColors.accent, style = MaterialTheme.typography.labelMedium)
                    }
                    Divider(color = AppColors.line)
                }
            }
        }
        text?.let { body ->
            item { SectionTitle("Publicación") }
            item {
                Text(body, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium,
                     maxLines = if (expanded) Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis)
                if (body.length > 400) AccentLink(if (expanded) "Leer menos" else "Leer más") { expanded = !expanded }
            }
        }
        post.link?.takeIf { it.startsWith("http") }?.let { link ->
            item { Box(Modifier.padding(top = 16.dp)) { AccentLink("Ver la publicación en tu página") { uri.tryOpen(link) } } }
        }
    }
}

// MARK: - Buscar en tus fuentes ("Descargar" en las fichas)

private data class SourceMatch(val source: SavedSource, val comic: SourceComic)

private object SourceMatcher {
    private fun clean(s: String) = fold(s).replace("#", " ").trim()

    private fun cleanNumber(n: String?): String? {
        val t = n?.trim(' ', '#')?.takeIf { it.isNotEmpty() } ?: return null
        val trimmed = t.trimStart('0')
        return if (trimmed.isEmpty() || trimmed.startsWith(".")) "0$trimmed" else trimmed
    }

    fun matches(query: String, series: String, number: String?, sources: List<SavedSource>): List<SourceMatch> {
        val wantedSeries = clean(series)
        val wantedNumber = cleanNumber(number)
        val words = clean(query).split(' ').filter { it.isNotEmpty() }
        val result = mutableListOf<SourceMatch>()
        for (source in sources) {
            for (comic in source.manifest.comics) {
                // 1) Misma serie y mismo número.
                if (comic.series != null && clean(comic.series) == wantedSeries && cleanNumber(comic.number) == wantedNumber) {
                    result += SourceMatch(source, comic)
                    continue
                }
                // 2) Todas las palabras buscadas aparecen en el título o la serie.
                val haystack = clean("${comic.title} ${comic.series ?: ""} ${comic.number ?: ""}")
                if (words.isNotEmpty() && words.all { haystack.contains(it) }) result += SourceMatch(source, comic)
            }
        }
        return result
    }
}

@Composable
fun FindInSourcesScreen(series: String, number: String?) {
    SourceStore.load()
    WordPressSettings.load()
    var query by rememberSaveable { mutableStateOf(series + (number?.let { " $it" } ?: "")) }
    var catalog by remember { mutableStateOf<List<SourceMatch>>(emptyList()) }
    var posts by remember { mutableStateOf<List<WPPost>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var wpError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val site = WordPressClient.normalized(WordPressSettings.site)
    val hasSources = SourceStore.sources.isNotEmpty() || site != null

    suspend fun search() {
        if (!hasSources) return
        searching = true
        wpError = null
        catalog = SourceMatcher.matches(query, series, number, SourceStore.sources.toList())
        if (site != null) {
            try {
                posts = WordPressClient.posts(site, 1, query).first
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                posts = emptyList()
                wpError = e.message
            }
        }
        searched = true
        searching = false
    }
    LaunchedEffect(Unit) { if (!searched) search() }

    Page("Descargar") {
        item {
            Text("Buscar en tus fuentes", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge,
                 modifier = Modifier.padding(top = 4.dp))
        }
        item { SearchField(query, "Serie y número", onSearch = { scope.launch { search() } }) { query = it } }
        when {
            !hasSources -> item {
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Todavía no tenés fuentes configuradas.", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                    Text("Una fuente es un catálogo de cómics que se pueden compartir (por ejemplo, de dominio público), o tu propia página WordPress.",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    AccentLink("Ir a Fuentes") { Nav.push(Route.Sources) }
                }
            }
            searching -> item { LoadingRow("Buscando…") }
            else -> {
                if (SourceStore.sources.isNotEmpty()) {
                    item { SectionTitle("En tus catálogos") }
                    if (catalog.isEmpty() && searched) item { Text("No está en tus catálogos.", color = AppColors.ink2) }
                    items(catalog, key = { it.source.url + "|" + it.comic.download }) { match ->
                        Column {
                            SourceComicRow(match.comic)
                            AccentLink("Ver en \"${match.source.manifest.name}\"") { Nav.push(Route.Source(match.source.url)) }
                        }
                    }
                }
                if (site != null) {
                    item { SectionTitle("En tu página") }
                    wpError?.let { text -> item { Text(text, color = AppColors.ink2) } }
                    if (wpError == null && posts.isEmpty() && searched) item { Text("No está en tu página.", color = AppColors.ink2) }
                    items(posts, key = { "wp" + it.id }) { post -> PostRow(post, "Ir a descargar") }
                }
                item {
                    Text("Si no aparece, probá buscar con otras palabras (por ejemplo, solo el nombre de la serie).",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 18.dp))
                }
            }
        }
    }
}

/** Botón "Descargar" de las fichas de números que no tenés: busca en tus fuentes. */
@Composable
fun DownloadFromSourcesButton(series: String, number: String?, modifier: Modifier = Modifier) {
    PrimaryButton("Descargar", modifier = modifier.fillMaxWidth()) { Nav.push(Route.FindInSources(series, number)) }
}

