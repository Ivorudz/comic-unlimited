package com.comicunlimited.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.webkit.WebView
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

// Páginas guardadas en el lector de Marvel Comics (como MarvelBookmarks.swift): el marcador saca una captura
// de lo que se ve en el lector (Marvel Comics permite capturas de pantalla desde su actualización; lo pidió
// el dueño). Queda guardada solo en el teléfono y sirve para sumarla a tu comentario de ese número. Si la
// mandás con el comentario, va achicada a la comunidad y la ven solo vos y tus amigos mutuos.
// No se lee nada de la página de Marvel: es una foto de la pantalla.

object MarvelBookmarks {
    /** En el comentario, una captura de Marvel va como página PAGE_BASE + n (con total 0). */
    const val PAGE_BASE = 10_000

    data class Mark(val n: Int, val note: String? = null, val spoiler: Boolean = false, val date: Long = System.currentTimeMillis()) {
        val page get() = PAGE_BASE + n
    }

    private val marks = mutableStateMapOf<Int, List<Mark>>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "marvel-marcadores.json")
    private val folder get() = File(AppFiles.files, "marcadores-marvel").apply { mkdirs() }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val o = JSONObject(file.readText())
            o.keys().forEach { key ->
                val a = o.getJSONArray(key)
                marks[key.toInt()] = (0 until a.length()).map { i ->
                    val m = a.getJSONObject(i)
                    Mark(m.getInt("n"), m.optString("note").ifEmpty { null }, m.optBoolean("spoiler"), m.optLong("date"))
                }
            }
        }
        cleanOldOnes()
    }

    /** Las capturas de antes de la 0.15 guardaban la pantalla entera: se recortan una sola vez. */
    private fun cleanOldOnes() {
        val done = File(folder, "recortadas")
        if (done.exists()) return
        val files = marks.flatMap { (cv, list) -> list.map { imageFile(cv, it.n) } }
        AppFiles.scope.launch(Dispatchers.IO) {
            runCatching { done.writeText("1") }
            files.forEach { file ->
                runCatching {
                    val old = BitmapFactory.decodeFile(file.path) ?: return@forEach
                    val clean = CaptureTrim.clean(old, CaptureTrim.SAVED)
                    if (clean === old) return@forEach
                    val out = ByteArrayOutputStream()
                    clean.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    file.writeBytes(out.toByteArray())
                }
            }
        }
    }

    private fun save() {
        val o = JSONObject()
        marks.forEach { (cv, list) ->
            o.put(cv.toString(), JSONArray(list.map { m ->
                JSONObject().apply {
                    put("n", m.n); m.note?.let { put("note", it) }; if (m.spoiler) put("spoiler", true); put("date", m.date)
                }
            }))
        }
        runCatching { file.writeText(o.toString()) }
    }

    fun list(cvID: Int): List<Mark> { load(); return marks[cvID] ?: emptyList() }
    fun mark(cvID: Int, n: Int) = list(cvID).firstOrNull { it.n == n }

    private fun imageFile(cvID: Int, n: Int) = File(folder, "$cvID-$n.jpg")

    suspend fun image(cvID: Int, n: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(imageFile(cvID, n).path) }.getOrNull()
    }

    /** Guarda una captura nueva (solo el dibujo, sin las franjas de alrededor; de 1000 px de ancho como mucho) y devuelve su marcador. */
    suspend fun add(bitmap: Bitmap, cvID: Int): Mark? {
        load()
        val n = (list(cvID).maxOfOrNull { it.n } ?: 0) + 1
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val out = ByteArrayOutputStream()
                shrink(CaptureTrim.clean(bitmap), 1000).compress(Bitmap.CompressFormat.JPEG, 80, out)
                imageFile(cvID, n).writeBytes(out.toByteArray())
            }.isSuccess
        }
        if (!ok) return null
        val mark = Mark(n)
        marks[cvID] = list(cvID) + mark
        save()
        return mark
    }

    fun update(cvID: Int, mark: Mark) {
        marks[cvID] = list(cvID).map { if (it.n == mark.n) mark else it }
        save()
    }

    fun remove(cvID: Int, n: Int) {
        val rest = list(cvID).filter { it.n != n }
        if (rest.isEmpty()) marks.remove(cvID) else marks[cvID] = rest
        imageFile(cvID, n).delete()
        save()
    }

    fun shrink(bitmap: Bitmap, maxWidth: Int): Bitmap {
        if (bitmap.width <= maxWidth || bitmap.width == 0) return bitmap
        val height = (bitmap.height.toLong() * maxWidth / bitmap.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, maxWidth, height, true)
    }

    /** Una foto de lo que se ve en el lector (sin nuestros botones, que van por encima). */
    fun capture(web: WebView): Bitmap? = runCatching {
        if (web.width == 0 || web.height == 0) return null
        val bitmap = Bitmap.createBitmap(web.width, web.height, Bitmap.Config.ARGB_8888)
        web.draw(Canvas(bitmap))
        bitmap
    }.getOrNull()
}

/** Una captura del lector de Marvel Comics (no una página de tu archivo). */
val PageRef.isMarvel get() = total == 0 && page >= MarvelBookmarks.PAGE_BASE

/** "Página 12" o "Captura 2 de Marvel". */
val PageRef.label get() = if (isMarvel) "Captura ${page - MarvelBookmarks.PAGE_BASE} de Marvel" else "Página ${page + 1}"

/** Tamaño de la miniatura de una captura con su propia forma (una viñeta ancha se ve ancha), sin cortarla. */
fun captureShape(size: Pair<Int, Int>?, maxWidth: Int, maxHeight: Int): DpSize {
    if (size == null || size.first <= 0 || size.second <= 0) return DpSize((maxHeight * 2 / 3).dp, maxHeight.dp)
    val factor = minOf(maxWidth.toFloat() / size.first, maxHeight.toFloat() / size.second)
    return DpSize((size.first * factor).coerceAtLeast(30f).dp, (size.second * factor).coerceAtLeast(30f).dp)
}

@Composable
fun MarvelMarkImage(cvID: Int, n: Int, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop,
                    background: Color = AppColors.chip, onSize: ((Int, Int) -> Unit)? = null) {
    var image by remember(cvID, n) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(cvID, n) { mutableStateOf(false) }
    LaunchedEffect(cvID, n) {
        image = MarvelBookmarks.image(cvID, n)?.asImageBitmap()
        failed = image == null
        image?.let { onSize?.invoke(it.width, it.height) }
    }
    Box(modifier.background(background), contentAlignment = Alignment.Center) {
        val shown = image
        when {
            shown != null -> Image(shown, contentDescription = "Captura $n", contentScale = contentScale, modifier = Modifier.matchParentSize())
            failed -> Icon(Icons.Filled.Image, contentDescription = "Sin imagen", tint = AppColors.ink2)
            else -> CircularProgressIndicator(Modifier.size(18.dp), color = AppColors.ink2, strokeWidth = 2.dp)
        }
    }
}

/** Una captura entera sobre negro. Tocar (o la X) cierra. */
@Composable
fun MarvelMarkViewer(cvID: Int, n: Int, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onDismiss)) {
            MarvelMarkImage(cvID, n, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, background = Color.Black)
            Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(44.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f)).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Close, contentDescription = "Cerrar", tint = Color.White)
            }
        }
    }
}

// MARK: - Guardar o editar una página de Marvel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarvelMarkSheet(cvID: Int, n: Int, template: RealEntry, onDismiss: () -> Unit) {
    val page = MarvelBookmarks.PAGE_BASE + n
    val existing = RealLibrary.entry(template.key)?.pages?.firstOrNull { it.page == page }
    val mark = MarvelBookmarks.mark(cvID, n)
    var note by remember { mutableStateOf(mark?.note ?: existing?.note ?: "") }
    var spoiler by remember { mutableStateOf(mark?.spoiler ?: existing?.spoiler ?: false) }
    var share by remember { mutableStateOf(existing != null || Community.isLoggedIn) }
    var shareImage by remember { mutableStateOf(existing == null || existing.image != null) }
    var saving by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val scope = rememberCoroutineScope()
    fun save() {
        val clean = note.trim().take(500).ifEmpty { null }
        mark?.let { MarvelBookmarks.update(cvID, it.copy(note = clean, spoiler = spoiler)) }
        if (!share) {
            RealLibrary.removePage(page, template)
            onDismiss()
            return
        }
        saving = true
        scope.launch {
            val image = if (shareImage) MarvelBookmarks.image(cvID, n)?.let { SharedPages.prepare(it, page, template.key) } else null
            RealLibrary.setPage(PageRef(page, 0, clean, spoiler, image), template)
            onDismiss()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
               verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Página guardada", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = AppColors.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MarvelMarkImage(cvID, n, Modifier.size(captureShape(size, 140, 165)).clip(RoundedCornerShape(8.dp)).clickable { viewing = true },
                                onSize = { w, h -> size = w to h })
                Column {
                    Text(template.title, color = AppColors.ink, fontWeight = FontWeight.Bold)
                    Text("Captura $n de Marvel Comics", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                }
            }
            OutlinedTextField(note, { note = it.take(500) }, placeholder = { Text("¿Qué te pareció esta página?") }, minLines = 3,
                              colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            SwitchLine("Tiene spoilers", spoiler) { spoiler = it }
            SwitchLine("Sumarla a mi comentario", share) { share = it }
            if (share) SwitchLine("Mandar la imagen de la página", shareImage) { shareImage = it }
            Text("Queda guardada solo en tu teléfono. Si la sumás con la imagen, va achicada y la ven solo tus amigos de la comunidad.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            if (saving) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), color = AppColors.accent, strokeWidth = 2.dp)
            } else PrimaryButton("Guardar") { save() }
            TextButton(onClick = {
                RealLibrary.removePage(page, template)
                MarvelBookmarks.remove(cvID, n)
                onDismiss()
            }) { Text("Borrar esta página guardada", color = AppColors.danger, fontWeight = FontWeight.Bold) }
        }
    }
    if (viewing) MarvelMarkViewer(cvID, n) { viewing = false }
}

/** Todas las páginas guardadas de este número (desde ⋮ en el lector de Marvel). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarvelMarksListSheet(cvID: Int, template: RealEntry, onDismiss: () -> Unit) {
    val marks = MarvelBookmarks.list(cvID)
    val shared = (RealLibrary.entry(template.key)?.pages ?: emptyList()).map { it.page }.toSet()
    var editing by remember { mutableStateOf<Int?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.card) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Páginas guardadas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = AppColors.ink)
            if (marks.isEmpty()) {
                Text("Todavía no guardaste páginas de este cómic. En el lector, tocá el marcador de arriba.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyVerticalGrid(GridCells.Adaptive(100.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                 verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.heightIn(max = 600.dp)) {
                    items(marks, key = { it.n }) { mark ->
                        Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable { editing = mark.n },
                               verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            MarvelMarkImage(cvID, mark.n, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
                            Text("Captura ${mark.n}", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            if (mark.page in shared) Text("En tu comentario", color = AppColors.accent, style = MaterialTheme.typography.labelSmall)
                            mark.note?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 2) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { n -> MarvelMarkSheet(cvID, n, template) { editing = null } }
}

// MARK: - Elegir capturas de Marvel (al escribir tu comentario)

@Composable
fun MarvelMarksPicker(cvID: Int, selected: List<PageRef>, onChange: (List<PageRef>) -> Unit) {
    val marks = MarvelBookmarks.list(cvID)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Páginas guardadas en Marvel Comics", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            marks.forEach { mark ->
                val on = selected.any { it.page == mark.page }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    onChange(if (on) selected.filter { it.page != mark.page }
                             else selected + PageRef(mark.page, 0, mark.note, mark.spoiler))
                }) {
                    Box {
                        MarvelMarkImage(cvID, mark.n, Modifier.size(64.dp, 96.dp).clip(RoundedCornerShape(6.dp))
                            .border(BorderStroke(if (on) 3.dp else 1.dp, if (on) AppColors.accent else AppColors.line), RoundedCornerShape(6.dp)))
                        if (on) Icon(Icons.Filled.CheckCircle, contentDescription = "Elegida", tint = AppColors.accent,
                                     modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp))
                    }
                    Text("Captura ${mark.n}", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
