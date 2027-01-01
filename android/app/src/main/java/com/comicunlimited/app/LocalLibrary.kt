package com.comicunlimited.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipFile

/** Un archivo tuyo de la Biblioteca (como `LocalComic` en el iPhone). */
data class LocalComic(
    val id: String,
    /** Nombre sacado del archivo. */
    val title: String,
    val fileName: String,
    val pageCount: Int,
    val added: Long,
    val lastPage: Int? = null,
    val finished: Boolean = false,
    val lastOpened: Long? = null,
    /** Nombre que le pusiste vos (si lo cambiaste). */
    val customTitle: String? = null,
    /** Lo sacaste de "Seguir leyendo" (vuelve si lo abrís de nuevo). */
    val hiddenFromRecent: Boolean = false,
    // Unión con Comic Vine (como en el iPhone).
    val cvIssueID: Int? = null,
    val cvSeriesID: Int? = null,
    val cvTitle: String? = null,
    val cvIssueName: String? = null,
    val cvSeriesName: String? = null,
    val cvSeriesYear: String? = null,
    val cvIssueNumber: String? = null,
    val cvCoverDate: String? = null,
    val cvPublisher: String? = null,
    val cvCoverURL: String? = null,
    /** La ficha la eligió la app sola (false) o vos la confirmaste (true). */
    val cvReviewed: Boolean = false,
    /** Desde qué arco, serie, lista o ruta lo abriste (para "Siguiente número"). */
    val lastContext: ReadContext? = null,
    /** Arcos de Comic Vine de este número (null = todavía no se buscaron). */
    val cvArcs: List<CVRef>? = null,
    /** Si es un TPB: los números que trae (TPB.kt). */
    val contents: List<ContainedIssue>? = null,
    /** Páginas marcadas en el lector. */
    val bookmarks: List<Int> = emptyList(),
    /** Tu nota de cada página marcada (0.10). */
    val pageNotes: Map<Int, String> = emptyMap(),
    /** La ficha que tiene en tu cuenta cuando acá todavía no la tiene (otro teléfono sí la encontró). */
    val accountIssueID: Int? = null,
) {
    /** Es un TPB con números elegidos. */
    val isCollection get() = !contents.isNullOrEmpty()
    val displayTitle get() = customTitle?.takeIf { it.isNotBlank() } ?: cvTitle ?: title
    val needsReview get() = cvIssueID != null && !cvReviewed
    val started get() = lastPage != null || finished
    val reading get() = started && !finished
    val progress get() = if (pageCount <= 1) (if (finished) 1f else 0f) else ((lastPage ?: 0).toFloat() / (pageCount - 1)).coerceIn(0f, 1f)

    /** "Quedan 12 páginas", "Página 3 de 24" o "40 % leído", según Personalizar. */
    fun progressText(style: ProgressText = Settings.progressText): String {
        if (finished) return "Leído"
        val page = (lastPage ?: 0) + 1
        return when (style) {
            ProgressText.LEFT -> (pageCount - page).let { if (it == 1) "Queda 1 página" else "Quedan $it páginas" }
            ProgressText.PAGE -> "Página $page de $pageCount"
            ProgressText.PERCENT -> "${(progress * 100).toInt()} % leído"
        }
    }

    fun toJson() = JSONObject().apply {
        put("id", id); put("title", title); put("fileName", fileName); put("pageCount", pageCount); put("added", added)
        lastPage?.let { put("lastPage", it) }
        put("finished", finished)
        lastOpened?.let { put("lastOpened", it) }
        customTitle?.let { put("customTitle", it) }
        put("hiddenFromRecent", hiddenFromRecent)
        cvIssueID?.let { put("cvIssueID", it) }; cvSeriesID?.let { put("cvSeriesID", it) }
        cvTitle?.let { put("cvTitle", it) }; cvIssueName?.let { put("cvIssueName", it) }
        cvSeriesName?.let { put("cvSeriesName", it) }; cvSeriesYear?.let { put("cvSeriesYear", it) }
        cvIssueNumber?.let { put("cvIssueNumber", it) }; cvCoverDate?.let { put("cvCoverDate", it) }
        cvPublisher?.let { put("cvPublisher", it) }; cvCoverURL?.let { put("cvCoverURL", it) }
        put("cvReviewed", cvReviewed)
        lastContext?.let { put("lastContext", it.toJson()) }
        cvArcs?.let { arcs -> put("cvArcs", JSONArray().apply { arcs.forEach { put(JSONObject().put("id", it.id).put("name", it.name ?: "")) } }) }
        contents?.let { list -> put("contents", JSONArray().apply { list.forEach { put(it.toJson()) } }) }
        accountIssueID?.let { put("accountIssueID", it) }
        if (bookmarks.isNotEmpty()) put("bookmarks", JSONArray(bookmarks))
        if (pageNotes.isNotEmpty()) put("pageNotes", JSONObject(pageNotes.mapKeys { it.key.toString() }))
    }

    companion object {
        fun fromJson(o: JSONObject) = LocalComic(
            id = o.getString("id"), title = o.getString("title"), fileName = o.getString("fileName"),
            pageCount = o.getInt("pageCount"), added = o.getLong("added"),
            lastPage = if (o.has("lastPage") && !o.isNull("lastPage")) o.getInt("lastPage") else null,
            finished = o.optBoolean("finished"),
            lastOpened = if (o.has("lastOpened") && !o.isNull("lastOpened")) o.getLong("lastOpened") else null,
            customTitle = if (o.has("customTitle")) o.getString("customTitle") else null,
            hiddenFromRecent = o.optBoolean("hiddenFromRecent"),
            cvIssueID = o.int("cvIssueID"), cvSeriesID = o.int("cvSeriesID"), cvTitle = o.str("cvTitle"),
            cvIssueName = o.str("cvIssueName"), cvSeriesName = o.str("cvSeriesName"), cvSeriesYear = o.str("cvSeriesYear"),
            cvIssueNumber = o.str("cvIssueNumber"), cvCoverDate = o.str("cvCoverDate"), cvPublisher = o.str("cvPublisher"),
            cvCoverURL = o.str("cvCoverURL"), cvReviewed = o.optBoolean("cvReviewed"),
            lastContext = ReadContext.fromJson(o.optJSONObject("lastContext")),
            cvArcs = o.optJSONArray("cvArcs")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { r -> CVRef(r.optInt("id"), r.optString("name").ifBlank { null }) } }
            },
            contents = o.optJSONArray("contents")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(ContainedIssue::fromJson) } },
            bookmarks = o.optJSONArray("bookmarks")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(),
            pageNotes = o.optJSONObject("pageNotes")?.let { n ->
                n.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to n.optString(k) } }.filter { it.second.isNotEmpty() }.toMap()
            } ?: emptyMap(),
            accountIssueID = o.int("accountIssueID"),
        )
    }
}

/** Resultado de importar: cuáles se agregaron, cuáles ya estaban y cuáles no se pudieron abrir. */
data class ImportResult(val added: List<String>, val duplicates: List<String>, val failed: List<String>,
                        /** Los agregados: su id y el año del paquete de donde salieron (para buscar la ficha). */
                        val addedIDs: List<Pair<String, Int?>> = emptyList()) {
    val message: String
        get() = buildList {
            if (added.size == 1) add("Se agregó «${added[0]}».") else if (added.size > 1) add("Se agregaron ${added.size} cómics.")
            if (duplicates.isNotEmpty()) add("Ya los tenías: ${duplicates.joinToString(", ")}.")
            if (failed.isNotEmpty()) add("No se pudieron abrir: ${failed.joinToString(", ")}.")
            if (isEmpty()) add("No se agregó nada.")
        }.joinToString(" ")
}

/**
 * Tus archivos: una copia de cada uno en la carpeta privada de la app (`files/biblioteca`),
 * su tapa (`files/biblioteca/tapas`) y una lista con la página donde quedaste (`biblioteca.json`).
 */
object Library {
    val comics = mutableStateListOf<LocalComic>()
    private lateinit var folder: File
    private lateinit var appContext: Context

    val coversFolder get() = File(folder, "tapas").apply { mkdirs() }
    private val indexFile get() = File(folder, "biblioteca.json")

    fun init(context: Context) {
        if (::folder.isInitialized) return
        appContext = context.applicationContext
        folder = File(context.filesDir, "biblioteca").apply { mkdirs() }
        runCatching {
            val array = JSONArray(indexFile.readText())
            comics.clear()
            for (i in 0 until array.length()) runCatching { comics += LocalComic.fromJson(array.getJSONObject(i)) }
        }
    }

    fun file(comic: LocalComic) = File(folder, comic.fileName)
    fun comic(id: String) = comics.firstOrNull { it.id == id }

    private fun save() {
        val array = JSONArray()
        comics.forEach { array.put(it.toJson()) }
        val tmp = File(folder, "biblioteca.json.tmp")
        tmp.writeText(array.toString())
        tmp.renameTo(indexFile)
    }

    private fun update(id: String, change: (LocalComic) -> LocalComic) {
        val i = comics.indexOfFirst { it.id == id }
        if (i < 0) return
        comics[i] = change(comics[i])
        save()
        AccountProgress.changed(slow = true)
    }

    // MARK: Lectura

    fun opened(id: String) {
        RouteTrip.started()
        // Abrirlo ya cuenta como "Leyendo" (aparece en Seguir leyendo), como en el iPhone.
        val again = comic(id)?.finished == true
        // Si ya lo habías terminado, empieza de nuevo; en las rutas sigue contando como leído.
        if (again) comic(id)?.let { c -> GuideProgress.keepRead(listOfNotNull(c.cvIssueID) + c.contents.orEmpty().map { it.cvID }) }
        update(id) {
            it.copy(lastOpened = System.currentTimeMillis(), hiddenFromRecent = false, finished = false,
                    lastPage = if (again) 0 else it.lastPage ?: 0)
        }
        // Leer un cómic con ficha lo pasa a "Leyendo" en tus listas (Perfil).
        comic(id)?.let { RealLibrary.updateFromReading(it, finished = it.finished) }
    }

    fun setPage(id: String, page: Int) {
        val wasFinished = comic(id)?.finished == true
        update(id) { c ->
            val last = page >= c.pageCount - 1
            c.copy(lastPage = page, finished = c.finished || last, lastOpened = System.currentTimeMillis())
        }
        comic(id)?.let { if (it.finished && !wasFinished) finishedHere(it) }
    }

    /** Terminado: pasa a "Leído" y, si también lo empezaste en Marvel Comics, sale de "Seguir leyendo" de allá. */
    private fun finishedHere(comic: LocalComic) {
        RealLibrary.updateFromReading(comic, finished = true)
        RereadPlan.done(RereadPlan.keys(comic))
        MarvelReading.finishedElsewhere(listOfNotNull(comic.cvIssueID) + comic.contents.orEmpty().map { it.cvID })
        // Si lo habías desmarcado en una ruta, terminarlo de nuevo lo vuelve a contar.
        GuideProgress.finishedAgain(listOfNotNull(comic.cvIssueID) + comic.contents.orEmpty().map { it.cvID })
    }

    fun setFinished(id: String, finished: Boolean) {
        update(id) { it.copy(finished = finished, lastPage = if (finished) it.lastPage else null) }
        if (finished) comic(id)?.let { finishedHere(it) }
    }

    /** Por dónde ibas, traído de tu cuenta (AccountProgress.kt): sin avisos ni fechas nuevas. */
    fun restoreReading(changes: Map<String, (LocalComic) -> LocalComic>) {
        if (changes.isEmpty()) return
        for (i in comics.indices) changes[comics[i].id]?.let { comics[i] = it(comics[i]) }
        save()
    }

    // MARK: Unión con Comic Vine

    fun link(id: String, series: CVVolume, issue: CVIssue, reviewed: Boolean) {
        setLink(id, series, issue, reviewed)
        AccountProgress.claim(id)
    }

    private fun setLink(id: String, series: CVVolume, issue: CVIssue, reviewed: Boolean) = update(id) { c ->
        c.copy(
            cvReviewed = reviewed, cvIssueID = issue.id, cvCoverURL = issue.image?.small, cvSeriesID = series.id,
            cvTitle = CVText.issueTitle(series.name ?: c.title, issue.issueNumber), cvSeriesName = series.name,
            cvSeriesYear = series.startYear, cvIssueNumber = issue.issueNumber,
            cvCoverDate = issue.coverDate ?: issue.storeDate ?: "", cvPublisher = series.publisher?.name,
            cvIssueName = issue.name?.trim()?.ifEmpty { null }, cvArcs = null,
        )
    }

    fun markReviewed(id: String) = update(id) { it.copy(cvReviewed = true) }

    fun unlink(id: String) = update(id) { c ->
        c.copy(cvReviewed = false, cvIssueID = null, cvSeriesID = null, cvTitle = null, cvIssueName = null, cvSeriesName = null,
               cvSeriesYear = null, cvIssueNumber = null, cvCoverDate = null, cvPublisher = null, cvCoverURL = null, cvArcs = null)
    }

    /** Otro archivo tuyo unido a ese número de Comic Vine. */
    fun owner(issueID: Int, except: String? = null) = comics.firstOrNull { it.id != except && it.cvIssueID == issueID }

    fun byIssue(issueID: Int) = comics.firstOrNull { it.cvIssueID == issueID }

    fun setContext(id: String, context: ReadContext) = update(id) { it.copy(lastContext = context) }

    fun hideFromRecent(id: String) = update(id) { it.copy(hiddenFromRecent = true) }

    // MARK: Marcadores

    fun toggleBookmark(id: String, page: Int) = update(id) { c ->
        if (page in c.bookmarks) c.copy(bookmarks = c.bookmarks - page, pageNotes = c.pageNotes - page)
        else c.copy(bookmarks = (c.bookmarks + page).sorted())
    }

    /** Marca la página (si no estaba) y guarda tu nota (vacía = sin nota). */
    fun setPageNote(id: String, page: Int, note: String?) = update(id) { c ->
        val clean = note?.trim().orEmpty().take(500)
        c.copy(bookmarks = (c.bookmarks + page).distinct().sorted(),
               pageNotes = if (clean.isEmpty()) c.pageNotes - page else c.pageNotes + (page to clean))
    }

    // MARK: TPB (TPB.kt)

    fun setContents(id: String, list: List<ContainedIssue>) = update(id) { it.copy(contents = list.ifEmpty { null }) }

    /** Marca en qué página del TPB empieza un número (null = la borra). */
    fun setStartPage(id: String, cvID: Int, page: Int?) = update(id) { c ->
        c.copy(contents = c.contents?.map { if (it.cvID == cvID) it.copy(startPage = page) else it })
    }

    /** Tus TPB que traen ese número. */
    fun collections(containing: Int) = comics.filter { c -> c.contents?.any { it.cvID == containing } == true }

    /** Número de Comic Vine → TPB tuyo que lo trae. */
    val collectedIssues: Map<Int, LocalComic>
        get() {
            val map = HashMap<Int, LocalComic>()
            comics.forEach { c -> c.contents?.forEach { if (it.cvID !in map) map[it.cvID] = c } }
            return map
        }

    // MARK: Arcos (se completan de a poco)

    /** Cuántos cómics faltan revisar para saber sus arcos (Biblioteca → Arcos). */
    var arcsPending by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    private var completingArcs = false

    /** Busca los arcos de cada número unido (una consulta por cómic, de a una, para cuidar el límite de Comic Vine). */
    suspend fun completeArcs() {
        if (completingArcs || !Settings.hasComicVine) return
        completingArcs = true
        try {
            val pending = comics.filter { it.cvIssueID != null && it.cvArcs == null }
            arcsPending = pending.size
            for (comic in pending) {
                val issueID = comic.cvIssueID ?: continue
                val detail = runCatching { ComicVine.issue(issueID) }.getOrNull() ?: break
                update(comic.id) { if (it.cvIssueID == issueID) it.copy(cvArcs = detail.storyArcCredits) else it }
                arcsPending = (arcsPending - 1).coerceAtLeast(0)
                kotlinx.coroutines.delay(1200)
            }
        } finally {
            arcsPending = 0
            completingArcs = false
        }
    }

    fun rename(id: String, name: String) = update(id) { it.copy(customTitle = name.trim().ifBlank { null }) }

    fun delete(id: String) {
        val comic = comic(id) ?: return
        AccountProgress.keep(comic)
        file(comic).delete()
        File(coversFolder, "$id.jpg").delete()
        CoverCache.forget(id)
        PanelStore.forget(id)
        comics.removeAll { it.id == id }
        save()
    }

    /** "Seguir leyendo": los que empezaste y no terminaste, el último abierto primero. */
    val continueReading: List<LocalComic>
        get() = comics.filter { it.reading && !it.hiddenFromRecent }.sortedByDescending { it.lastOpened ?: 0 }

    // MARK: Importar

    suspend fun import(context: Context, uris: List<Uri>): ImportResult = withContext(Dispatchers.IO) {
        val added = mutableListOf<String>()
        val duplicates = mutableListOf<String>()
        val failed = mutableListOf<String>()
        val addedIDs = mutableListOf<Pair<String, Int?>>()
        val work = File(context.cacheDir, "importar").apply { deleteRecursively(); mkdirs() }
        for (uri in uris) {
            val name = displayName(context, uri) ?: "Cómic.cbz"
            val tmp = File(work, UUID.randomUUID().toString() + "-" + name.replace('/', '_'))
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)!!.use { input -> FileOutputStream(tmp).use { input.copyTo(it) } }
            }.isSuccess
            if (!copied) {
                failed += name
                continue
            }
            addFile(tmp, name, work, depth = 0, null, added, duplicates, failed, addedIDs)
            tmp.delete()
        }
        work.deleteRecursively()
        ImportResult(added, duplicates, failed, addedIDs)
    }

    /** Importa un archivo bajado de una fuente (Sources.kt). Mismo camino que importar: paquetes, conversión y repetidos. */
    suspend fun importDownloaded(file: File): ImportResult = withContext(Dispatchers.IO) {
        val added = mutableListOf<String>()
        val duplicates = mutableListOf<String>()
        val failed = mutableListOf<String>()
        val addedIDs = mutableListOf<Pair<String, Int?>>()
        val work = File(file.parentFile, "trabajo").apply { mkdirs() }
        addFile(file, file.name, work, depth = 0, null, added, duplicates, failed, addedIDs)
        work.deleteRecursively()
        ImportResult(added, duplicates, failed, addedIDs)
    }

    private suspend fun addFile(file: File, name: String, work: File, depth: Int, packYear: Int?,
                                added: MutableList<String>, duplicates: MutableList<String>, failed: MutableList<String>,
                                addedIDs: MutableList<Pair<String, Int?>>) {
        val title = cleanTitle(name.substringBeforeLast('.'))
        val ext = name.substringAfterLast('.', "").lowercase()
        val id = UUID.randomUUID().toString()
        try {
            var finalName: String
            var pages: Int
            if (ext == "pdf") {
                pages = PdfBook(file).use { it.pageCount }
                finalName = "$id.pdf"
                file.copyTo(File(folder, finalName))
            } else {
                // 1. ¿Es un zip con páginas? Se guarda tal cual.
                pages = runCatching {
                    ZipFile(file).use { zip -> zip.entries().asSequence().count { !it.isDirectory && ComicFiles.isPage(it.name) } }
                }.getOrDefault(0)
                finalName = "$id.cbz"
                if (pages > 0) {
                    file.copyTo(File(folder, finalName))
                } else {
                    // 2. ¿Es un paquete con cómics adentro? Se importa cada uno por separado.
                    if (depth < 2) {
                        val inner = runCatching { ArchiveReader.extractPack(file, File(work, id)) }.getOrDefault(emptyList())
                        if (inner.isNotEmpty()) {
                            val year = FileNameInfo(title).year ?: packYear
                            inner.forEach { addFile(it, it.name, work, depth + 1, year, added, duplicates, failed, addedIDs); it.delete() }
                            return
                        }
                    }
                    // 3. RAR, 7-Zip, TAR (o un zip raro): se convierte a .cbz.
                    pages = ArchiveReader.convertToCbz(file, File(folder, finalName))
                }
            }
            if (pages <= 0) {
                File(folder, finalName).delete()
                failed += name
                return
            }
            // Repetido: mismo nombre y misma cantidad de páginas.
            if (comics.any { it.title.equals(title, ignoreCase = true) && it.pageCount == pages }) {
                File(folder, finalName).delete()
                duplicates += title
                return
            }
            val comic = LocalComic(id = id, title = title, fileName = finalName, pageCount = pages, added = System.currentTimeMillis())
            makeCover(comic)
            withContext(Dispatchers.Main) {
                comics.add(0, comic)
                save()
                // Si ya lo habías leído (en otro teléfono, o antes de borrarlo), sigue donde quedaste.
                AccountProgress.claim(comic.id)
            }
            added += title
            addedIDs += id to packYear
        } catch (e: Throwable) {
            File(folder, "$id.cbz").delete()
            File(folder, "$id.pdf").delete()
            failed += name
        }
    }

    /** Guarda la tapa (la primera página, achicada). */
    fun makeCover(comic: LocalComic): Bitmap? = runCatching {
        ComicBook.open(file(comic)).use { book ->
            val bitmap = book.page(0, 600) ?: return null
            FileOutputStream(File(coversFolder, "${comic.id}.jpg")).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bitmap
        }
    }.getOrNull()

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    /** "Batman_001_(2016)" → "Batman 001 (2016)" */
    private fun cleanTitle(raw: String) = raw.replace('_', ' ').replace("  ", " ").trim()
}

/** Tapas de tus archivos en memoria (para que las grillas no se traben). */
object CoverCache {
    private val memory = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun cached(id: String): ImageBitmap? = memory.get(id)

    suspend fun load(comic: LocalComic): ImageBitmap? = withContext(Dispatchers.IO) {
        memory.get(comic.id)?.let { return@withContext it }
        val file = File(Library.coversFolder, "${comic.id}.jpg")
        val bitmap = (if (file.exists()) ComicFiles.decode(file.readBytes(), 600) else null) ?: Library.makeCover(comic)
        bitmap?.asImageBitmap()?.also { memory.put(comic.id, it) }
    }

    fun forget(id: String) {
        memory.remove(id)
    }

    fun sizeText(): String {
        val bytes = Library.coversFolder.listFiles()?.sumOf { it.length() } ?: 0L
        return if (bytes < 1024 * 1024) "${bytes / 1024} KB" else "%.1f MB".format(bytes / 1024.0 / 1024.0)
    }
}
