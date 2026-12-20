package com.comicunlimited.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.Image
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// Comentar una página (0.10, como PageComments.swift del iPhone 0.56).
// - En el lector: mantené apretado el marcador → "Comentar esta página" (se marca y guarda tu nota).
// - Al escribir tu comentario: "Páginas marcadas" para sumar las que quieras.
// - Con la página va su imagen achicada (lo pidió el dueño): se sube a la comunidad y la ven solo vos y tus
//   amigos mutuos. Se puede apagar ("Mandar la imagen"); sin imagen, tus amigos ven el número y tu nota, y si
//   tienen ese cómic, la página de su propia copia.

object PageImages {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Una página de tu archivo (se abre el archivo, se dibuja y se cierra). */
    suspend fun get(comic: LocalComic, page: Int, maxSide: Int): ImageBitmap? {
        val key = "${comic.id}-$page-$maxSide"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                ComicBook.open(Library.file(comic)).use { book -> book.page(page, maxSide)?.asImageBitmap() }
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }

    /** Tu copia de un número (un archivo suelto con esa ficha de Comic Vine), si la tenés. */
    fun ownCopy(cvID: Int?): LocalComic? = cvID?.takeIf { it > 0 }?.let { id -> Library.byIssue(id)?.takeIf { it.pageCount > 0 } }

    /** La misma página en tu copia: si tiene otra cantidad de páginas, la más parecida. */
    fun page(ref: PageRef, comic: LocalComic): Int {
        val last = (comic.pageCount - 1).coerceAtLeast(0)
        if (ref.total <= 0 || comic.pageCount == ref.total) return ref.page.coerceIn(0, last)
        return (ref.page.toDouble() * comic.pageCount / ref.total).roundToInt().coerceIn(0, last)
    }

    /** Abre tu copia en esa página. */
    fun openAt(comic: LocalComic, page: Int) {
        Library.setPage(comic.id, page)
        Nav.read(Library.comic(comic.id) ?: comic)
    }
}

/** Las imágenes de páginas que compartís (files/paginas-compartidas) y las de tus amigos (cache/paginas-amigos). */
object SharedPages {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private val folder get() = File(AppFiles.files, "paginas-compartidas").apply { mkdirs() }
    private val friendsFolder get() = File(AppFiles.cache, "paginas-amigos").apply { mkdirs() }
    private fun safeName(name: String) = name.replace("/", "_").replace("..", "_")

    fun data(name: String): ByteArray? = runCatching { File(folder, safeName(name)).readBytes() }.getOrNull()

    /** Una imagen tuya (nombre del archivo) o de un amigo ("suId/archivo.jpg"). */
    suspend fun image(source: String): Bitmap? {
        if (source.contains("/")) return Community.pageImage(source)
        cache.get(source)?.let { return it }
        return withContext(Dispatchers.IO) {
            data(source)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }?.also { cache.put(source, it) }
    }

    /** Arma la imagen achicada de una página de tu archivo (JPG de hasta ~650 KB) y devuelve su nombre. */
    suspend fun prepare(comic: LocalComic, page: Int, key: String): String? = withContext(Dispatchers.IO) {
        val bitmap = runCatching { ComicBook.open(Library.file(comic)).use { it.page(page, 1500) } }.getOrNull() ?: return@withContext null
        var quality = 72
        var bytes: ByteArray
        while (true) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            if (bytes.size <= 650_000 || quality <= 30) break
            quality -= 12
        }
        if (bytes.size > 700_000) return@withContext null
        val name = "$key-p$page.jpg"
        val ok = runCatching {
            val tmp = File(folder, "$name.tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(File(folder, name))
        }.getOrDefault(false)
        if (!ok) return@withContext null
        cache.remove(name)
        withContext(Dispatchers.Main) { Community.pageImageChanged(name) }
        name
    }

    /** Ya no se usan: se borran del teléfono y de la comunidad. */
    fun forget(names: List<String>) {
        if (names.isEmpty()) return
        names.forEach { File(folder, safeName(it)).delete(); cache.remove(it) }
        AppFiles.scope.launch { Community.deletePageImages(names) }
    }

    // Las de tus amigos.
    fun cached(path: String): Bitmap? {
        cache.get(path)?.let { return it }
        val file = File(friendsFolder, safeName(path))
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()?.also { cache.put(path, it) }
    }

    fun store(path: String, data: ByteArray): Bitmap? {
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return null
        cache.put(path, bitmap)
        runCatching { File(friendsFolder, safeName(path)).writeBytes(data) }
        return bitmap
    }
}

/** Imagen compartida de una página (tuya o de un amigo). */
@Composable
fun SharedPageImage(source: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    var image by remember(source) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(source) { mutableStateOf(false) }
    LaunchedEffect(source) {
        image = SharedPages.image(source)?.asImageBitmap()
        failed = image == null
    }
    Box(modifier.background(AppColors.chip), contentAlignment = Alignment.Center) {
        val shown = image
        when {
            shown != null -> Image(shown, contentDescription = "Página", contentScale = contentScale, modifier = Modifier.matchParentSize())
            failed -> Icon(Icons.Filled.Image, contentDescription = "Sin imagen", tint = AppColors.ink2)
            else -> CircularProgressIndicator(Modifier.size(18.dp), color = AppColors.ink2, strokeWidth = 2.dp)
        }
    }
}

@Composable
fun LocalPageImage(comic: LocalComic, page: Int, modifier: Modifier = Modifier, maxSide: Int = 360) {
    var image by remember(comic.id, page) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(comic.id, page) { image = PageImages.get(comic, page, maxSide) }
    Box(modifier.background(AppColors.chip), contentAlignment = Alignment.Center) {
        val shown = image
        if (shown != null) Image(shown, contentDescription = "Página ${page + 1}", contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        else CircularProgressIndicator(Modifier.size(18.dp), color = AppColors.ink2, strokeWidth = 2.dp)
    }
}

// MARK: - Comentar una página (desde el lector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageNoteSheet(comic: LocalComic, page: Int, pageCount: Int, onDismiss: () -> Unit) {
    val template = remember(comic.id) { RealEntry.of(comic) }
    val existing = template?.let { t -> RealLibrary.entry(t.key)?.pages?.firstOrNull { it.page == page } }
    var note by remember { mutableStateOf(Library.comic(comic.id)?.pageNotes?.get(page) ?: existing?.note ?: "") }
    var spoiler by remember { mutableStateOf(existing?.spoiler ?: false) }
    var share by remember { mutableStateOf(template != null && (existing != null || Community.isLoggedIn)) }
    var shareImage by remember { mutableStateOf(existing == null || existing.image != null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bookmarked = Library.comic(comic.id)?.bookmarks?.contains(page) == true
    fun save() {
        Library.setPageNote(comic.id, page, note)
        if (template == null) { onDismiss(); return }
        if (!share) {
            RealLibrary.removePage(page, template)
            onDismiss()
            return
        }
        saving = true
        scope.launch {
            val image = if (shareImage) SharedPages.prepare(comic, page, template.key) else null
            RealLibrary.setPage(PageRef(page, pageCount, note.trim().take(500).ifEmpty { null }, spoiler, image), template)
            onDismiss()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
               verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Comentar esta página", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = AppColors.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LocalPageImage(comic, page, Modifier.size(110.dp, 165.dp).clip(RoundedCornerShape(8.dp)), maxSide = 500)
                Column {
                    Text(comic.displayTitle, color = AppColors.ink, fontWeight = FontWeight.Bold)
                    Text("Página ${page + 1} de $pageCount", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                }
            }
            OutlinedTextField(note, { note = it.take(500) }, placeholder = { Text("¿Qué te pareció esta página?") }, minLines = 3,
                              colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            SwitchLine("Tiene spoilers", spoiler) { spoiler = it }
            if (template != null) {
                SwitchLine("Sumarla a mi comentario", share) { share = it }
                if (share) SwitchLine("Mandar la imagen de la página", shareImage) { shareImage = it }
                Text("La imagen va achicada y la ven solo tus amigos de la comunidad. Sin imagen, ven el número de página y tu nota (y si tienen este cómic, la página en su propia copia).",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            } else {
                Text("Queda guardada en tus marcadores. Para sumarla a tu comentario, este cómic necesita su ficha de Comic Vine.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            if (saving) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), color = AppColors.accent, strokeWidth = 2.dp)
            } else PrimaryButton("Guardar") { save() }
            if (bookmarked) {
                TextButton(onClick = {
                    Library.toggleBookmark(comic.id, page)
                    template?.let { RealLibrary.removePage(page, it) }
                    onDismiss()
                }) { Text("Quitar el marcador", color = AppColors.danger, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// MARK: - Elegir páginas marcadas (al escribir tu comentario)

@Composable
fun MarkedPagesPicker(comic: LocalComic, selected: List<PageRef>, onChange: (List<PageRef>) -> Unit) {
    val live = Library.comic(comic.id) ?: comic
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Páginas marcadas", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        if (live.bookmarks.isEmpty()) {
            Text("No marcaste páginas de este cómic. En el lector, tocá el marcador (o mantenelo apretado para escribir una nota).",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            live.bookmarks.forEach { page ->
                val on = selected.any { it.page == page }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    onChange(if (on) selected.filter { it.page != page }
                             else selected + PageRef(page, live.pageCount, live.pageNotes[page]))
                }) {
                    Box {
                        LocalPageImage(live, page, Modifier.size(64.dp, 96.dp).clip(RoundedCornerShape(6.dp))
                            .border(BorderStroke(if (on) 3.dp else 1.dp, if (on) AppColors.accent else AppColors.line), RoundedCornerShape(6.dp)))
                        if (on) Icon(Icons.Filled.CheckCircle, contentDescription = "Elegida", tint = AppColors.accent,
                                     modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp))
                    }
                    Text("Pág. ${page + 1}", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text("Tocá las que quieras sumar a tu comentario.", color = AppColors.ink2,
             style = MaterialTheme.typography.bodySmall)
    }
}

// MARK: - Páginas de un comentario (tuyo o de un amigo)

@Composable
fun PageRefsList(pages: List<PageRef>, cvID: Int?, hidden: Boolean = false) {
    val own = PageImages.ownCopy(cvID)
    var shown by remember { mutableStateOf(emptySet<Int>()) }
    var viewing by remember { mutableStateOf<PageRef?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pages.forEach { ref ->
            val covered = (hidden || ref.spoiler) && ref.page !in shown
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                when {
                    covered -> shown = shown + ref.page
                    ref.image != null -> viewing = ref
                    own != null -> PageImages.openAt(own, PageImages.page(ref, own))
                }
            }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val base = Modifier.size(60.dp, 90.dp).clip(RoundedCornerShape(6.dp))
                val thumb = if (covered) base.blur(14.dp) else base
                val image = ref.image
                when {
                    image != null -> SharedPageImage(image, thumb)
                    // Sin imagen compartida: la página de tu propia copia.
                    own != null -> LocalPageImage(own, PageImages.page(ref, own), thumb, maxSide = 300)
                    else -> Box(base.background(AppColors.chip), contentAlignment = Alignment.Center) {
                        Text("${ref.page + 1}", color = AppColors.ink2, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Bookmark, null, tint = AppColors.accent, modifier = Modifier.size(14.dp))
                        Text(" Página ${ref.page + 1}", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    }
                    if (covered) {
                        Text("Tiene spoilers · tocá para ver", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    } else {
                        ref.note?.takeIf { it.isNotEmpty() }?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium) }
                        Text(when {
                                 ref.image != null -> "Tocá para verla grande"
                                 own != null -> "Tocá para abrirla en tu copia"
                                 else -> "Sin imagen"
                             }, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    viewing?.let { ref -> PageViewerDialog(ref, own) { viewing = null } }
}

/** Una página comentada, grande (con zoom de dos dedos y doble toque). */
@Composable
private fun PageViewerDialog(ref: PageRef, own: LocalComic?, onDismiss: () -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f)).padding(16.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Página ${ref.page + 1}", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Listo", color = Color.White, fontWeight = FontWeight.Bold) }
            }
            ref.image?.let { source ->
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            offset = if (scale == 1f) Offset.Zero else offset + pan
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        })
                    }) {
                    SharedPageImage(source, Modifier.matchParentSize().graphicsLayer {
                        scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                    }, contentScale = ContentScale.Fit)
                }
            }
            ref.note?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodyLarge) }
            if (own != null) {
                TextButton(onClick = {
                    onDismiss()
                    PageImages.openAt(own, PageImages.page(ref, own))
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("Abrir en mi copia", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** "N páginas marcadas" (en Mis comentarios). */
@Composable
fun PagesCountLabel(count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Bookmark, null, tint = AppColors.accent, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(if (count == 1) "1 página marcada" else "$count páginas marcadas", color = AppColors.accent,
             fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
    }
}
