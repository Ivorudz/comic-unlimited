package com.comicunlimited.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// "Mi página WordPress" (como WordPress.swift en el iPhone): la app lee las publicaciones de TU página
// (la configurás una vez) con la interfaz pública de WordPress (/wp-json/wp/v2/posts) y descarga los archivos
// que encuentra: links directos (.cbz, .cbr, .zip, .pdf…), Pixeldrain (link oficial de descarga),
// Google Drive y Dropbox. Los demás links se abren en el navegador. No se saltean logins ni protecciones.

object WordPressSettings {
    private const val KEY = "wordpress.site"
    var site by mutableStateOf("")
        private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        site = Settings.prefs.getString(KEY, "") ?: ""
    }

    fun changeSite(value: String) {
        site = value.trim()
        Settings.prefs.edit().putString(KEY, site).apply()
    }
}

// MARK: - Datos

data class WPPost(val id: Int, val date: String?, val link: String?, val titleHTML: String?, val contentHTML: String?, val cover: String?) {
    val titleText get() = CVText.plain(titleHTML) ?: "Sin título"
    val year get() = date?.take(4)
    val dateText: String?
        get() = date?.takeIf { it.length >= 10 }?.let {
            runCatching { LocalDate.parse(it.take(10)).format(DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", Locale("es", "AR"))) }.getOrNull()
        }

    companion object {
        fun from(o: JSONObject): WPPost? {
            val id = o.optInt("id", -1).takeIf { it >= 0 } ?: return null
            val cover = o.optJSONObject("_embedded")?.optJSONArray("wp:featuredmedia")?.optJSONObject(0)
                ?.optString("source_url")?.takeIf { it.isNotBlank() }
            return WPPost(id, o.optString("date").ifBlank { null }, o.optString("link").ifBlank { null },
                          o.optJSONObject("title")?.optString("rendered"), o.optJSONObject("content")?.optString("rendered"), cover)
        }
    }
}

/** Un link encontrado en una publicación. `download` = link para descargar (solo si se puede desde la app). */
data class WPLink(val original: String, val download: String?, val label: String) {
    val downloadable get() = download != null
}

object WordPressClient {
    /** Dirección base de la página: "misitio.com" → "https://misitio.com". null si no sirve. */
    fun normalized(site: String): String? {
        var s = site.trim()
        if (s.isEmpty()) return null
        if (!s.lowercase().startsWith("http")) s = "https://$s"
        s = s.trimEnd('/')
        val uri = runCatching { URI(s) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrEmpty()) return null
        return s
    }

    fun host(site: String) = normalized(site)?.let { runCatching { URI(it).host }.getOrNull() }

    /** Publicaciones de la página (de a 20). Devuelve también cuántas páginas hay. */
    suspend fun posts(site: String, page: Int, search: String): Pair<List<WPPost>, Int> = withContext(Dispatchers.IO) {
        val q = search.trim()
        val url = "$site/wp-json/wp/v2/posts?_embed=1&per_page=20&page=$page" + if (q.isNotEmpty()) "&search=${Api.encode(q)}" else ""
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", Api.AGENT)
        connection.setRequestProperty("Accept", "application/json")
        try {
            val code = try { connection.responseCode } catch (e: Exception) {
                throw SourceError.Network(e.localizedMessage ?: e.javaClass.simpleName)
            }
            // WordPress responde 400 cuando se pide una página que no existe (después de la última).
            if (code == 400) return@withContext emptyList<WPPost>() to page - 1
            if (code !in 200..299) throw SourceError.Server(code)
            val total = connection.getHeaderField("X-WP-TotalPages")?.toIntOrNull() ?: page
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val list = runCatching { JSONArray(text) }.getOrNull()
                ?: throw SourceError.BadFormat("no parece una página WordPress (no se encontró /wp-json/wp/v2/posts)")
            (0 until list.length()).mapNotNull { list.optJSONObject(it)?.let(WPPost::from) } to total
        } finally {
            connection.disconnect()
        }
    }

    /** Busca los links de una publicación y arma el link de descarga cuando se puede. Primero los que se pueden bajar. */
    fun links(html: String?): List<WPLink> {
        if (html.isNullOrEmpty()) return emptyList()
        val seen = HashSet<String>()
        val result = mutableListOf<WPLink>()
        for (m in Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).findAll(html)) {
            // WordPress escribe "&" como "&amp;" o "&#038;" dentro de los links.
            val raw = CVText.decodeEntities(m.groupValues[1])
            if (!raw.lowercase().startsWith("https://") || !seen.add(raw)) continue
            val uri = runCatching { URI(raw) }.getOrNull() ?: continue
            val host = uri.host?.lowercase() ?: continue
            result += classify(raw, uri, host)
        }
        return result.filter { it.downloadable } + result.filter { !it.downloadable }
    }

    private fun classify(raw: String, uri: URI, host: String): WPLink {
        val path = uri.rawPath ?: ""
        val last = path.substringAfterLast('/')
        val ext = last.substringAfterLast('.', "").lowercase()
        val file = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
        if (ext in ComicFiles.comicExtensions) return WPLink(raw, raw, file)
        val parts = path.split('/').filter { it.isNotEmpty() }
        // Pixeldrain: https://pixeldrain.com/u/ID → link oficial de descarga
        if (host.endsWith("pixeldrain.com")) {
            val i = parts.indexOf("u")
            if (i >= 0 && i + 1 < parts.size) return WPLink(raw, "https://pixeldrain.com/api/file/${parts[i + 1]}?download", "Pixeldrain")
        }
        // Google Drive: /file/d/ID/... o ?id=ID
        if (host == "drive.google.com") {
            val i = parts.indexOf("d")
            val id = if (i >= 0 && i + 1 < parts.size) parts[i + 1] else query(uri)["id"]
            if (!id.isNullOrEmpty()) return WPLink(raw, "https://drive.google.com/uc?export=download&id=$id", "Google Drive")
        }
        // Dropbox: dl=0 → dl=1
        if (host.endsWith("dropbox.com")) {
            val kept = (uri.rawQuery ?: "").split('&').filter { it.isNotEmpty() && !it.startsWith("dl=") }
            val link = raw.substringBefore('?').substringBefore('#') + "?" + (kept + "dl=1").joinToString("&")
            return WPLink(raw, link, "Dropbox")
        }
        return WPLink(raw, null, host)
    }

    private fun query(uri: URI): Map<String, String> = (uri.rawQuery ?: "").split('&').mapNotNull { pair ->
        val k = pair.substringBefore('=', "")
        if (k.isEmpty()) null else k to runCatching { URLDecoder.decode(pair.substringAfter('='), "UTF-8") }.getOrDefault("")
    }.toMap()
}
