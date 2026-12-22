package com.comicunlimited.app

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID

// "Fuentes": catálogos de cómics que agregás vos con el link de un JSON (como Sources.swift en el iPhone).
// El JSON describe la fuente (nombre, versión, autor, licencia…) y trae la lista de cómics con links
// de descarga directos. El formato está explicado en FUENTES.md.
// La app NO trae fuentes incluidas y no ejecuta programas de las fuentes: solo lee la lista y descarga archivos.

// MARK: - Formato del JSON

data class SourceComic(
    val title: String, val download: String,
    val series: String? = null, val number: String? = null, val year: String? = null,
    val publisher: String? = null, val cover: String? = null, val format: String? = null, val size: Long? = null,
) {
    /** Extensión del archivo: la de "format" o la del link. */
    val fileExtension: String
        get() {
            val fromFormat = (format ?: "").lowercase()
            if (fromFormat in ComicFiles.comicExtensions) return fromFormat
            val fromLink = runCatching { URI(download).path.substringAfterLast('/').substringAfterLast('.', "") }.getOrDefault("").lowercase()
            return if (fromLink in ComicFiles.comicExtensions) fromLink else "cbz"
        }

    /** Nombre para el archivo descargado, pensado para que se una solo con Comic Vine: "Serie 001 (1944)". */
    val suggestedFileName: String
        get() {
            val parts = mutableListOf<String>()
            if (!series.isNullOrBlank()) {
                parts += series
                if (!number.isNullOrBlank()) parts += number
            } else {
                parts += title
            }
            if (!year.isNullOrBlank() && !parts.joinToString("").contains("($year)")) parts += "($year)"
            val name = parts.joinToString(" ").replace(Regex("[/\\\\:?%*|\"<>]"), " ").trim()
            return "$name.$fileExtension"
        }

    companion object {
        /** null si le falta el título o el link (esos cómics se saltean). */
        fun from(o: JSONObject): SourceComic? {
            val title = o.text("title") ?: return null
            val download = o.text("download") ?: return null
            return SourceComic(title, download, o.text("series"), o.flexible("number"), o.flexible("year"),
                               o.text("publisher"), o.text("cover"), o.text("format"),
                               (o.opt("size") as? Number)?.toLong())
        }
    }
}

class SourceManifest(
    val name: String, val version: String?, val description: String?, val license: String?,
    val author: String?, val repository: String?, val homepage: String?, val comics: List<SourceComic>,
) {
    companion object {
        fun parse(text: String): SourceManifest {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: throw SourceError.BadFormat("no se pudo leer")
            val name = o.text("name") ?: throw SourceError.BadFormat("falta \"name\"")
            if (!o.has("comics")) throw SourceError.BadFormat("falta \"comics\"")
            // "author" puede ser un texto o {"name": ..., "email": ...}
            val author = o.text("author") ?: o.optJSONObject("author")?.let { p ->
                listOfNotNull(p.text("name"), p.text("email")?.let { "<$it>" }).joinToString(" ").ifBlank { null }
            }
            // "repository" puede ser un texto o {"type": "git", "url": ...}
            val repository = o.text("repository") ?: o.optJSONObject("repository")?.text("url")
            val list = o.optJSONArray("comics") ?: JSONArray()
            val comics = (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let { SourceComic.from(it) } }
            return SourceManifest(name, o.flexible("version"), o.text("description"), o.text("license"), author, repository,
                                  o.text("homepage"), comics)
        }
    }
}

private fun JSONObject.text(key: String): String? = (opt(key) as? String)?.takeIf { it.isNotBlank() }

/** Acepta texto o número ("1944" o 1944). */
private fun JSONObject.flexible(key: String): String? = when (val v = opt(key)) {
    is String -> v.takeIf { it.isNotBlank() }
    is Int, is Long -> v.toString()
    is Number -> v.toDouble().let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() }
    else -> null
}

sealed class SourceError(message: String) : Exception(message) {
    class BadLink : SourceError("Ese link no parece válido.")
    class NotHTTPS : SourceError("El link tiene que empezar con https:// (conexión segura).")
    class Network(why: String) : SourceError("No se pudo conectar. ($why)")
    class BadFormat(why: String) : SourceError("El JSON no tiene el formato de una fuente: $why. Mirá FUENTES.md en el repositorio.")
    class Server(code: Int) : SourceError("El servidor respondió con un error (código $code).")
    /** En vez del archivo llegó una página web (con su título, si tiene). */
    class WebPage(title: String?) : SourceError(
        "En vez del cómic llegó una página web${title?.let { " (\"$it\")" } ?: ""}. El link no lleva directo al archivo: " +
            "puede pedir entrar o tocar un botón en el navegador. Probá \"Abrir en el navegador\".")
}

// MARK: - Fuentes guardadas

class SavedSource(val url: String, val manifest: SourceManifest, val raw: String, val added: Long, val availableVersion: String? = null)

object SourceStore {
    val sources = mutableStateListOf<SavedSource>()
    /** Avance de cada descarga (0 a 1, o -1 si no se sabe el tamaño), por link de descarga. */
    val progress = mutableStateMapOf<String, Float>()
    /** Problemas de descarga, por link de descarga. */
    val failures = mutableStateMapOf<String, String>()
    /** Links ya descargados a la Biblioteca. */
    val downloaded = mutableStateListOf<String>()

    private var loaded = false
    private val folder get() = File(AppFiles.files, "Fuentes").apply { mkdirs() }
    private val indexFile get() = File(folder, "fuentes.json")
    private const val DOWNLOADED_KEY = "sources.downloaded"

    fun load() {
        if (loaded) return
        loaded = true
        val list = runCatching { JSONArray(indexFile.readText()) }.getOrNull() ?: JSONArray()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val raw = o.optString("raw")
            val manifest = runCatching { SourceManifest.parse(raw) }.getOrNull() ?: continue
            sources += SavedSource(o.optString("url"), manifest, raw, o.optLong("added"))
        }
        downloaded += Settings.prefs.getStringSet(DOWNLOADED_KEY, emptySet()).orEmpty()
    }

    fun source(url: String) = sources.firstOrNull { it.url == url }

    /** Descarga y revisa el JSON de una fuente (sin guardarlo todavía). */
    suspend fun fetch(link: String): Pair<SourceManifest, String> = withContext(Dispatchers.IO) {
        val url = checkedHttps(link)
        val (code, text) = try {
            Api.get(url)
        } catch (e: Exception) {
            throw SourceError.Network(e.localizedMessage ?: e.javaClass.simpleName)
        }
        if (code !in 200..299) throw SourceError.Server(code)
        SourceManifest.parse(text) to text
    }

    fun add(link: String, manifest: SourceManifest, raw: String) {
        load()
        val url = link.trim()
        sources.removeAll { it.url == url }
        sources += SavedSource(url, manifest, raw, System.currentTimeMillis() / 1000)
        save()
    }

    fun remove(url: String) {
        sources.removeAll { it.url == url }
        save()
    }

    /** Se fija si hay versiones nuevas de las fuentes guardadas. */
    suspend fun checkForUpdates() {
        load()
        for (source in sources.toList()) {
            val fresh = runCatching { fetch(source.url) }.getOrNull() ?: continue
            val i = sources.indexOfFirst { it.url == source.url }.takeIf { it >= 0 } ?: continue
            val current = sources[i]
            val changed = fresh.first.version != current.manifest.version || fresh.second != current.raw
            sources[i] = SavedSource(current.url, current.manifest, current.raw, current.added,
                                     if (changed) fresh.first.version ?: "nueva" else null)
        }
    }

    /** Reemplaza la fuente guardada por la versión nueva del servidor. */
    suspend fun update(url: String) {
        val fresh = fetch(url)
        val i = sources.indexOfFirst { it.url == url }.takeIf { it >= 0 } ?: return
        sources[i] = SavedSource(url, fresh.first, fresh.second, sources[i].added)
        save()
    }

    private fun save() {
        val list = JSONArray()
        sources.forEach { list.put(JSONObject().put("url", it.url).put("raw", it.raw).put("added", it.added)) }
        runCatching {
            val tmp = File(indexFile.path + ".tmp")
            tmp.writeText(list.toString())
            tmp.renameTo(indexFile)
        }
    }

    // MARK: Descargas

    /** Links en espera ("Descargar los que faltan": se bajan de a uno). */
    val queued = mutableStateListOf<String>()
    private val queue = ArrayDeque<SourceComic>()
    private var queueRunning = false

    /** Pone en fila varios cómics y los baja de a uno (para no saturar la conexión ni el servidor). */
    fun downloadAll(comics: List<SourceComic>) {
        for (comic in comics) {
            if (!progress.containsKey(comic.download) && queue.none { it.download == comic.download }) queue.addLast(comic)
        }
        syncQueue()
        if (queueRunning) return
        queueRunning = true
        AppFiles.scope.launch {
            try {
                while (queue.isNotEmpty()) {
                    val next = queue.removeFirst()
                    syncQueue()
                    if (begin(next)) perform(next)
                }
            } finally {
                queueRunning = false
            }
        }
    }

    /** Saca de la fila los que todavía no empezaron (el que se está bajando sigue). */
    fun cancelQueue() {
        queue.clear()
        syncQueue()
    }

    private fun syncQueue() {
        queued.clear()
        queued.addAll(queue.map { it.download })
    }

    /** Descarga un cómic (sigue aunque cambies de pantalla) y lo importa a la Biblioteca. */
    fun download(comic: SourceComic) {
        if (!begin(comic)) return
        AppFiles.scope.launch { perform(comic) }
    }

    /** Revisa el link y marca la descarga como empezada. false = no se baja. */
    private fun begin(comic: SourceComic): Boolean {
        load()
        val key = comic.download
        if (progress.containsKey(key)) return false
        if (!key.lowercase().startsWith("https://")) {
            failures[key] = SourceError.NotHTTPS().message ?: ""
            return false
        }
        failures.remove(key)
        progress[key] = 0f
        return true
    }

    private suspend fun perform(comic: SourceComic) {
        val key = comic.download
        run {
            try {
                val file = withContext(Dispatchers.IO) {
                    FileDownloader.download(key, comic.suggestedFileName) { value ->
                        AppFiles.scope.launch { if (progress.containsKey(key)) progress[key] = value }
                    }
                }
                var result = try {
                    Library.importDownloaded(file)
                } finally {
                    withContext(Dispatchers.IO) { file.parentFile?.deleteRecursively() }
                }
                if (Settings.autoLink && Settings.hasComicVine && result.addedIDs.isNotEmpty()) {
                    result = ComicVineMatcher.linkImported(result)
                }
                if (result.added.isNotEmpty()) {
                    if (key !in downloaded) downloaded += key
                    Settings.prefs.edit().putStringSet(DOWNLOADED_KEY, downloaded.toSet()).apply()
                } else {
                    failures[key] = result.message
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failures[key] = e.message ?: "No se pudo descargar."
            } finally {
                progress.remove(key)
            }
        }
    }

    fun checkedHttps(link: String): String {
        val trimmed = link.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull()
        if (uri?.host.isNullOrEmpty()) throw SourceError.BadLink()
        if (uri!!.scheme?.lowercase() != "https") throw SourceError.NotHTTPS()
        return trimmed
    }
}

// MARK: - Descargador con avance

object FileDownloader {
    /**
     * Baja un archivo informando el avance (0 a 1, o -1 si el servidor no dice el tamaño). Lo deja en una
     * carpeta temporal con el nombre pedido; si el nombre no dice bien qué es, lo averigua mirando los primeros bytes.
     */
    fun download(link: String, fileName: String, onProgress: (Float) -> Unit): File {
        val folder = File(AppFiles.cache, "descargas/" + UUID.randomUUID()).apply { mkdirs() }
        val part = File(folder, "descarga.part")
        var contentType: String? = null
        try {
            var url = URL(link)
            var connection: HttpURLConnection
            var redirects = 0
            // Sigue las redirecciones a mano, pero solo a https.
            while (true) {
                connection = url.openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 30_000
                connection.readTimeout = 60_000
                connection.setRequestProperty("User-Agent", Api.AGENT)
                val code = try { connection.responseCode } catch (e: Exception) {
                    connection.disconnect()
                    throw SourceError.Network(e.localizedMessage ?: e.javaClass.simpleName)
                }
                if (code in 300..399 && redirects < 8) {
                    val location = connection.getHeaderField("Location")
                    connection.disconnect()
                    val next = location?.let { runCatching { URL(url, it) }.getOrNull() } ?: throw SourceError.Server(code)
                    if (next.protocol.lowercase() != "https") throw SourceError.NotHTTPS()
                    url = next
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    connection.disconnect()
                    throw SourceError.Server(code)
                }
                break
            }
            contentType = connection.contentType
            val total = connection.contentLengthLong
            try {
                connection.inputStream.use { input ->
                    FileOutputStream(part).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 150) {
                                lastReport = now
                                onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f)
                            }
                        }
                    }
                }
            } catch (e: SourceError) {
                throw e
            } catch (e: Exception) {
                throw SourceError.Network(e.localizedMessage ?: e.javaClass.simpleName)
            } finally {
                connection.disconnect()
            }
            onProgress(1f)
            val name = detectExtension(part)?.let { fileName.substringBeforeLast('.') + "." + it } ?: run {
                // No es un cómic conocido: si es una página web (de "descargar" o de error), se avisa.
                webPageTitle(part, contentType)?.let { title -> throw SourceError.WebPage(title.ifEmpty { null }) }
                fileName
            }
            val dest = File(folder, name)
            part.renameTo(dest)
            return dest
        } catch (e: Exception) {
            folder.deleteRecursively()
            throw e
        }
    }

    /** "PK" = zip/cbz, "Rar!" = rar/cbr, "7z¼¯" = 7-Zip/cb7, "%PDF" = pdf, "ustar" (en el byte 257) = tar/cbt. */
    fun detectExtension(file: File): String? {
        val head = runCatching { file.inputStream().use { it.readNBytesCompat(262) } }.getOrNull() ?: return null
        if (head.size < 4) return null
        fun starts(vararg b: Int) = b.indices.all { head[it] == b[it].toByte() }
        return when {
            starts(0x50, 0x4B) -> "cbz"
            starts(0x52, 0x61, 0x72, 0x21) -> "cbr"
            starts(0x37, 0x7A, 0xBC, 0xAF) -> "cb7"
            starts(0x25, 0x50, 0x44, 0x46) -> "pdf"
            head.size >= 262 && String(head, 257, 5, Charsets.US_ASCII) == "ustar" -> "cbt"
            else -> null
        }
    }

    /** Si lo que llegó es una página web, devuelve su título ("" si no tiene). null = no es una página web. */
    fun webPageTitle(file: File, contentType: String?): String? {
        val head = runCatching { file.inputStream().use { it.readNBytesCompat(64_000) } }.getOrNull() ?: return null
        if (head.isEmpty()) return null
        val text = String(head, Charsets.UTF_8)
        val lower = text.lowercase()
        val isHTML = contentType?.lowercase()?.contains("html") == true || lower.contains("<!doctype html") || lower.contains("<html")
        if (!isHTML) return null
        val match = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE).find(text)
        return match?.let { CVText.decodeEntities(it.groupValues[1]).trim().take(80) } ?: ""
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val out = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = read(out, read, n - read)
            if (r < 0) break
            read += r
        }
        return out.copyOf(read)
    }
}
