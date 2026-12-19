package com.comicunlimited.app

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.runtime.mutableStateListOf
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
) {
    val displayTitle get() = customTitle?.takeIf { it.isNotBlank() } ?: title
    val started get() = (lastPage ?: 0) > 0 || finished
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
    }

    companion object {
        fun fromJson(o: JSONObject) = LocalComic(
            id = o.getString("id"), title = o.getString("title"), fileName = o.getString("fileName"),
            pageCount = o.getInt("pageCount"), added = o.getLong("added"),
            lastPage = if (o.has("lastPage")) o.getInt("lastPage") else null,
            finished = o.optBoolean("finished"),
            lastOpened = if (o.has("lastOpened")) o.getLong("lastOpened") else null,
            customTitle = if (o.has("customTitle")) o.getString("customTitle") else null,
            hiddenFromRecent = o.optBoolean("hiddenFromRecent"),
        )
    }
}

/** Resultado de importar: cuáles se agregaron, cuáles ya estaban y cuáles no se pudieron abrir. */
data class ImportResult(val added: List<String>, val duplicates: List<String>, val failed: List<String>) {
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
    }

    // MARK: Lectura

    fun opened(id: String) = update(id) { it.copy(lastOpened = System.currentTimeMillis(), hiddenFromRecent = false) }

    fun setPage(id: String, page: Int) = update(id) { c ->
        val last = page >= c.pageCount - 1
        c.copy(lastPage = page, finished = c.finished || last, lastOpened = System.currentTimeMillis())
    }

    fun setFinished(id: String, finished: Boolean) = update(id) {
        it.copy(finished = finished, lastPage = if (finished) it.lastPage else 0)
    }

    fun hideFromRecent(id: String) = update(id) { it.copy(hiddenFromRecent = true) }

    fun rename(id: String, name: String) = update(id) { it.copy(customTitle = name.trim().ifBlank { null }) }

    fun delete(id: String) {
        val comic = comic(id) ?: return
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
            addFile(tmp, name, work, depth = 0, added, duplicates, failed)
            tmp.delete()
        }
        work.deleteRecursively()
        ImportResult(added, duplicates, failed)
    }

    private suspend fun addFile(file: File, name: String, work: File, depth: Int,
                                added: MutableList<String>, duplicates: MutableList<String>, failed: MutableList<String>) {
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
                            inner.forEach { addFile(it, it.name, work, depth + 1, added, duplicates, failed); it.delete() }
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
            }
            added += title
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
