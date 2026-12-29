package com.comicunlimited.app

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Conexión con Comic Vine (comicvine.gamespot.com), como ComicVine.swift en el iPhone.
// Uso personal y no comercial. Límite: unas 200 consultas por hora, así que se guarda en memoria
// lo ya pedido mientras la app está abierta. La clave solo vive en este teléfono.

class CVException(message: String, val invalidKey: Boolean = false) : Exception(message)

data class CVImage(val small: String?, val medium: String?)
data class CVRef(val id: Int, val name: String?)
data class CVCountRef(val id: Int, val name: String?, val count: Int)
data class CVCredit(val id: Int, val name: String?, val role: String?)

data class CVVolume(
    val id: Int, val name: String?, val startYear: String?, val countOfIssues: Int?,
    val publisher: CVRef?, val image: CVImage?,
)

data class CVVolumeDetail(
    val id: Int, val name: String?, val startYear: String?, val countOfIssues: Int?,
    val publisher: CVRef?, val image: CVImage?, val deck: String?, val description: String?,
    val siteUrl: String?, val personCredits: List<CVCountRef>, val characterCredits: List<CVCountRef>,
)

/** Un número (en listas): nombre, número, fechas, tapa y su serie si vino. */
data class CVIssue(
    val id: Int, val name: String?, val issueNumber: String?, val coverDate: String?, val storeDate: String?,
    val image: CVImage?, val volume: CVRef? = null, val siteUrl: String? = null,
)

data class CVIssueDetail(
    val id: Int, val name: String?, val issueNumber: String?, val coverDate: String?, val storeDate: String?,
    val image: CVImage?, val deck: String?, val description: String?, val personCredits: List<CVCredit>,
    val characterCredits: List<CVRef>, val storyArcCredits: List<CVRef>, val volume: CVRef?, val siteUrl: String?,
) {
    val title get() = CVText.issueTitle(volume?.name ?: "Cómic", issueNumber)
}

data class CVImageItem(val id: Int, val name: String?, val image: CVImage?, val siteUrl: String?)
data class CVArcIssue(val id: Int, val name: String?, val issueNumber: String?)
data class CVArcDetail(
    val id: Int, val name: String?, val deck: String?, val description: String?, val issues: List<CVArcIssue>,
    val publisher: CVRef?, val image: CVImage?, val siteUrl: String?,
)

data class CVPerson(
    val id: Int, val name: String?, val image: CVImage?, val deck: String?, val description: String?,
    val birth: String?, val country: String?, val siteUrl: String?,
    val volumeCredits: List<CVRef>, val issueCredits: List<CVRef>,
)

/** Un resultado del buscador (serie, número, personaje, autor o arco): cada tipo trae solo sus datos. */
data class CVSearchItem(
    val id: Int, val name: String?, val startYear: String?, val countOfIssues: Int?, val publisher: CVRef?,
    val image: CVImage?, val issueNumber: String?, val coverDate: String?, val volume: CVRef?,
    val realName: String?, val appearances: Int?, val deck: String?,
) {
    /** Año (de la serie o de la tapa del número). */
    val year: Int?
        get() = startYear?.take(4)?.toIntOrNull()?.takeIf { it > 1800 }
            ?: coverDate?.take(4)?.toIntOrNull()?.takeIf { it > 1800 }
}

/** Ficha de un personaje: quién es, primera aparición, series y arcos donde aparece. */
data class CVCharacter(
    val id: Int, val name: String?, val realName: String?, val image: CVImage?, val deck: String?, val description: String?,
    val publisher: CVRef?, val firstIssue: CVArcIssue?, val appearances: Int?, val siteUrl: String?,
    val volumeCredits: List<CVRef>, val arcCredits: List<CVRef>,
)

/** Un cómic de una fecha (Recién salidos, Próximos), venga de Comic Vine o de Metron. */
data class Release(
    val id: Int, val series: String, val number: String, val issueName: String?, val date: LocalDate,
    val cover: String?, val link: String?, val volumeID: Int?, val publisher: String? = null, val metronID: Int? = null,
) {
    val title get() = if (number.isBlank()) series else "$series #$number"

    fun toJson() = JSONObject().apply {
        put("id", id); put("series", series); put("number", number); put("date", date.toString())
        issueName?.let { put("issueName", it) }; cover?.let { put("cover", it) }; link?.let { put("link", it) }
        volumeID?.let { put("volumeID", it) }; publisher?.let { put("publisher", it) }; metronID?.let { put("metronID", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = Release(
            id = o.getInt("id"), series = o.getString("series"), number = o.optString("number"),
            issueName = o.str("issueName"), date = LocalDate.parse(o.getString("date")), cover = o.str("cover"),
            link = o.str("link"), volumeID = o.int("volumeID"), publisher = o.str("publisher"), metronID = o.int("metronID"),
        )
    }
}

// MARK: Leer JSON sin sorpresas (Comic Vine a veces manda null, números como texto o listas vacías raras).

fun JSONObject.str(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

fun JSONObject.int(key: String): Int? = when {
    !has(key) || isNull(key) -> null
    else -> when (val v = opt(key)) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull()
        else -> null
    }
}

fun JSONObject.objects(key: String): List<JSONObject> {
    val array = optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

private fun JSONObject.ref(key: String): CVRef? = optJSONObject(key)?.let { r -> r.int("id")?.let { CVRef(it, r.str("name")) } }
private fun JSONObject.refs(key: String) = objects(key).mapNotNull { r -> r.int("id")?.let { CVRef(it, r.str("name")) } }
private fun JSONObject.image(): CVImage? = optJSONObject("image")?.let {
    val small = it.str("small_url") ?: it.str("thumb_url")
    CVImage(small, it.str("medium_url") ?: small)
}

private fun volume(o: JSONObject) = CVVolume(
    o.getInt("id"), o.str("name"), o.str("start_year"), o.int("count_of_issues"), o.ref("publisher"), o.image(),
)

private fun issue(o: JSONObject) = CVIssue(
    o.getInt("id"), o.str("name"), o.str("issue_number"), o.str("cover_date"), o.str("store_date"), o.image(),
    o.ref("volume"), o.str("site_detail_url"),
)

private fun counts(o: JSONObject, key: String) = o.objects(key).mapNotNull { r ->
    r.int("id")?.let { CVCountRef(it, r.str("name"), r.int("count") ?: 0) }
}

/** Direcciones de los servicios. En una versión de prueba se pueden cambiar (para probar sin internet). */
object Api {
    val comicVine get() = Settings.debugOverride("debug.cvBase") ?: "https://comicvine.gamespot.com/api/"
    val metron get() = Settings.debugOverride("debug.metronBase") ?: "https://metron.cloud/api/"
    /** Colección pública de listas .cbl: el índice (API de GitHub) y los archivos. */
    val cblTree get() = Settings.debugOverride("debug.cblTree") ?: "https://api.github.com/repos/DieselTech/CBL-ReadingLists/git/trees/main?recursive=1"
    val cblRaw get() = Settings.debugOverride("debug.cblRaw") ?: "https://raw.githubusercontent.com/DieselTech/CBL-ReadingLists/main/"
    const val AGENT = "ComicUnlimited-Android/0.11 (app personal, uso no comercial)"

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** Un pedido GET. Devuelve el código y el texto de la respuesta. */
    fun get(url: String, auth: String? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.setRequestProperty("User-Agent", AGENT)
        connection.setRequestProperty("Accept", "application/json")
        if (auth != null) connection.setRequestProperty("Authorization", auth)
        return try {
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Un pedido con método (POST, PATCH, DELETE…), encabezados y cuerpo en JSON.
     * Devuelve el código y el texto de la respuesta. (En Android, HttpURLConnection acepta PATCH.)
     */
    fun send(method: String, url: String, headers: Map<String, String>, body: String? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.requestMethod = method
        connection.setRequestProperty("User-Agent", AGENT)
        connection.setRequestProperty("Accept", "application/json")
        headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        return try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }
}

object ComicVine {
    private val memory = LruCache<String, String>(400)
    private val day = DateTimeFormatter.ISO_LOCAL_DATE

    // MARK: Pedidos

    private suspend fun fetch(resource: String, params: Map<String, String>, cached: Boolean): JSONObject = withContext(Dispatchers.IO) {
        val key = Settings.comicVineKey
        if (key.isBlank()) throw CVException("Falta tu clave de Comic Vine (Perfil → Cuentas).", invalidKey = true)
        val query = (mapOf("api_key" to key, "format" to "json") + params.toSortedMap())
            .entries.joinToString("&") { "${it.key}=${Api.encode(it.value)}" }
        val url = "${Api.comicVine}$resource/?$query"
        if (cached) memory.get(url)?.let { return@withContext JSONObject(it) }
        val (code, body) = try {
            Api.get(url)
        } catch (e: Exception) {
            throw CVException("No se pudo conectar con Comic Vine. Revisá tu conexión a internet. (${e.message ?: e.javaClass.simpleName})")
        }
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: throw if (code == 401) CVException("Comic Vine dice que la clave no es válida. Revisá que la hayas copiado completa.", true)
            else if (code == 420 || code == 429) CVException("Comic Vine dice que hicimos demasiadas consultas. Probá en un rato.")
            else CVException("Comic Vine respondió con un error: respuesta inesperada (código $code)")
        when (json.optInt("status_code", -1)) {
            1 -> {}
            100 -> throw CVException("Comic Vine dice que la clave no es válida. Revisá que la hayas copiado completa.", true)
            107 -> throw CVException("Comic Vine dice que hicimos demasiadas consultas. Probá en un rato.")
            else -> throw CVException("Comic Vine respondió con un error: ${json.str("error") ?: "error desconocido"}")
        }
        if (cached) memory.put(url, body)
        json
    }

    private data class Page(val results: List<JSONObject>, val total: Int)

    private suspend fun list(resource: String, params: Map<String, String>, cached: Boolean = false): Page {
        val json = fetch(resource, params, cached)
        val results = json.optJSONArray("results")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
        return Page(results, json.int("number_of_total_results") ?: results.size)
    }

    private suspend fun single(resource: String, params: Map<String, String>): JSONObject =
        fetch(resource, params, cached = true).optJSONObject("results") ?: throw CVException("Comic Vine no encontró esa ficha.")

    // MARK: Fechas (Recién salidos, Próximos)

    /** Cómics con salida en comiquerías entre `from` y `to`, día por día (Comic Vine no entiende bien los rangos). */
    suspend fun releases(from: LocalDate, to: LocalDate, onProgress: (suspend (List<Release>) -> Unit)? = null): List<Release> {
        val all = mutableListOf<CVIssue>()
        var date = from
        while (!date.isAfter(to)) {
            var offset = 0
            while (offset < 200) { // como mucho 200 por día, para cuidar el límite
                val page = list("issues", mapOf(
                    "filter" to "store_date:${day.format(date)}", "sort" to "id:asc",
                    "field_list" to "id,name,issue_number,store_date,image,site_detail_url,volume",
                    "limit" to "100", "offset" to "$offset",
                ))
                all += page.results.map(::issue)
                offset += 100
                if (page.results.size < 100 || offset >= page.total) break
            }
            onProgress?.invoke(convert(all))
            date = date.plusDays(1)
        }
        return convert(all)
    }

    private fun convert(all: List<CVIssue>): List<Release> {
        val seen = HashSet<Int>()
        return all.mapNotNull { i ->
            val date = i.storeDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
            if (!seen.add(i.id)) return@mapNotNull null
            Release(i.id, i.volume?.name ?: "Sin título", i.issueNumber ?: "", i.name?.trim()?.ifEmpty { null },
                    date, i.image?.small, i.siteUrl, i.volume?.id)
        }
    }

    /** Editorial de cada serie (de a 100). Si algo falla, devuelve lo que pudo. */
    suspend fun publishers(volumeIDs: Collection<Int>): Map<Int, String> {
        val result = HashMap<Int, String>()
        for (chunk in volumeIDs.toSortedSet().chunked(100)) {
            val page = runCatching {
                list("volumes", mapOf("filter" to "id:" + chunk.joinToString("|"), "field_list" to "id,publisher", "limit" to "100"))
            }.getOrNull() ?: break
            page.results.forEach { o -> o.ref("publisher")?.name?.let { result[o.getInt("id")] = it } }
        }
        return result
    }

    /** Tapas de varias series (de a 100), para las filas por género. */
    suspend fun volumeCovers(ids: Collection<Int>): Map<Int, String> {
        val result = HashMap<Int, String>()
        for (chunk in ids.toSortedSet().chunked(100)) {
            val page = runCatching {
                list("volumes", mapOf("filter" to "id:" + chunk.joinToString("|"), "field_list" to "id,name,start_year,image", "limit" to "100"))
            }.getOrNull() ?: break
            page.results.forEach { o -> o.image()?.small?.let { result[o.getInt("id")] = it } }
        }
        return result
    }

    // MARK: Buscador y fichas

    suspend fun searchSeries(query: String): List<CVVolume> = searchSeriesPage(query, 1).first

    /** Una página de resultados del buscador (la 1, 2, 3…) y cuántas series hay en total. */
    suspend fun searchSeriesPage(query: String, page: Int): Pair<List<CVVolume>, Int> {
        val params = mutableMapOf("query" to query, "resources" to "volume",
            "field_list" to "id,name,start_year,count_of_issues,publisher,image", "limit" to "30")
        if (page > 1) params["page"] = page.toString()
        val result = list("search", params, cached = true)
        return result.results.map(::volume) to result.total
    }

    /** Una página del buscador para un tipo de ficha ("volume", "issue", "character", "person" o "story_arc"). */
    suspend fun searchPage(query: String, resource: String, page: Int): Pair<List<CVSearchItem>, Int> {
        val params = mutableMapOf("query" to query, "resources" to resource,
            "field_list" to "id,name,start_year,count_of_issues,publisher,image,issue_number,cover_date,volume,real_name,count_of_issue_appearances,deck",
            "limit" to "30")
        if (page > 1) params["page"] = page.toString()
        val result = list("search", params, cached = true)
        return result.results.map { o ->
            CVSearchItem(o.getInt("id"), o.str("name"), o.str("start_year"), o.int("count_of_issues"), o.ref("publisher"),
                o.image(), o.str("issue_number"), o.str("cover_date"), o.ref("volume"), o.str("real_name"),
                o.int("count_of_issue_appearances"), o.str("deck"))
        } to result.total
    }

    /** Ficha de un personaje. */
    suspend fun character(id: Int): CVCharacter {
        val o = single("character/4005-$id", mapOf("field_list" to
            "id,name,real_name,image,deck,description,publisher,first_appeared_in_issue,count_of_issue_appearances,site_detail_url,volume_credits,story_arc_credits"))
        val first = o.optJSONObject("first_appeared_in_issue")?.let { f ->
            f.int("id")?.let { CVArcIssue(it, f.str("name"), f.str("issue_number")) }
        }
        return CVCharacter(o.getInt("id"), o.str("name"), o.str("real_name"), o.image(), o.str("deck"), o.str("description"),
            o.ref("publisher"), first, o.int("count_of_issue_appearances"), o.str("site_detail_url"),
            o.refs("volume_credits"), o.refs("story_arc_credits"))
    }

    /** Los códigos de todos los números donde aparece un personaje (puede pesar un par de MB: solo si hace falta). */
    suspend fun characterIssues(id: Int): List<Int> =
        single("character/4005-$id", mapOf("field_list" to "id,issue_credits")).refs("issue_credits").map { it.id }.sorted()

    /**
     * Series cuyo nombre contiene `name` (hasta 100, las de más números primero). El buscador de Comic Vine a veces deja
     * afuera la serie principal cuando hay muchas con el mismo nombre (tomos, ediciones de otros países).
     */
    suspend fun seriesNamed(name: String): List<CVVolume> = list("volumes", mapOf(
        "filter" to "name:" + name.replace(",", " "), "sort" to "count_of_issues:desc",
        "field_list" to "id,name,start_year,count_of_issues,publisher,image", "limit" to "100",
    ), cached = true).results.map(::volume)

    /** Las dos búsquedas juntas y sin repetidos (primero las del buscador). Si una falla, quedan las de la otra. */
    suspend fun searchSeriesWide(query: String): List<CVVolume> {
        val first = runCatching { searchSeries(query) }
        val second = runCatching { seriesNamed(query) }
        if (first.isFailure && second.isFailure) throw first.exceptionOrNull()!!
        val seen = HashSet<Int>()
        return (first.getOrDefault(emptyList()) + second.getOrDefault(emptyList())).filter { seen.add(it.id) }
    }

    suspend fun series(id: Int): CVVolumeDetail {
        val o = single("volume/4050-$id", mapOf("field_list" to
            "id,name,start_year,count_of_issues,publisher,image,deck,description,site_detail_url,person_credits,character_credits"))
        return CVVolumeDetail(o.getInt("id"), o.str("name"), o.str("start_year"), o.int("count_of_issues"), o.ref("publisher"),
            o.image(), o.str("deck"), o.str("description"), o.str("site_detail_url"),
            counts(o, "person_credits"), counts(o, "character_credits"))
    }

    /** Números de una serie, de a 100 (del más nuevo al más viejo, o al revés). */
    suspend fun issuesOfSeries(id: Int, offset: Int, ascending: Boolean = false): Pair<List<CVIssue>, Int> {
        val page = list("issues", mapOf(
            "filter" to "volume:$id", "sort" to if (ascending) "cover_date:asc" else "cover_date:desc",
            "field_list" to "id,name,issue_number,cover_date,store_date,image", "limit" to "100", "offset" to "$offset",
        ), cached = true)
        return page.results.map(::issue) to page.total
    }

    suspend fun findIssue(seriesID: Int, number: String): CVIssue? = list("issues", mapOf(
        "filter" to "volume:$seriesID,issue_number:$number",
        "field_list" to "id,name,issue_number,cover_date,store_date,image", "limit" to "5",
    ), cached = true).results.firstOrNull()?.let(::issue)

    suspend fun storyArc(id: Int): CVArcDetail {
        val o = single("story_arc/4045-$id", mapOf("field_list" to "id,name,deck,description,issues,publisher,image,site_detail_url"))
        return CVArcDetail(o.getInt("id"), o.str("name"), o.str("deck"), o.str("description"),
            o.objects("issues").mapNotNull { r -> r.int("id")?.let { CVArcIssue(it, r.str("name"), r.str("issue_number")) } },
            o.ref("publisher"), o.image(), o.str("site_detail_url"))
    }

    /** Varios números a la vez, con su serie (de a 100). */
    suspend fun issues(ids: List<Int>): List<CVIssue> {
        val result = mutableListOf<CVIssue>()
        for (chunk in ids.distinct().chunked(100)) {
            result += list("issues", mapOf(
                "filter" to "id:" + chunk.joinToString("|"),
                "field_list" to "id,name,issue_number,cover_date,store_date,image,volume", "limit" to "100",
            ), cached = true).results.map(::issue)
        }
        return result
    }

    suspend fun characters(ids: List<Int>) = imageItems("characters", ids)
    suspend fun storyArcs(ids: List<Int>) = imageItems("story_arcs", ids)
    suspend fun people(ids: List<Int>) = imageItems("people", ids)

    private suspend fun imageItems(resource: String, ids: List<Int>): List<CVImageItem> {
        if (ids.isEmpty()) return emptyList()
        return list(resource, mapOf(
            "filter" to "id:" + ids.toSortedSet().take(100).joinToString("|"),
            "field_list" to "id,name,image,site_detail_url", "limit" to "100",
        ), cached = true).results.map { CVImageItem(it.getInt("id"), it.str("name"), it.image(), it.str("site_detail_url")) }
    }

    suspend fun person(id: Int): CVPerson {
        val o = single("person/4040-$id", mapOf("field_list" to
            "id,name,image,deck,description,birth,country,site_detail_url,volume_credits,issue_credits"))
        return CVPerson(o.getInt("id"), o.str("name"), o.image(), o.str("deck"), o.str("description"),
            o.str("birth"), o.str("country"), o.str("site_detail_url"), o.refs("volume_credits"), o.refs("issue_credits"))
    }

    suspend fun volumes(ids: Collection<Int>): List<CVVolume> {
        val result = mutableListOf<CVVolume>()
        for (chunk in ids.toSortedSet().chunked(100)) {
            result += list("volumes", mapOf(
                "filter" to "id:" + chunk.joinToString("|"),
                "field_list" to "id,name,start_year,count_of_issues,publisher,image", "limit" to "100",
            ), cached = true).results.map(::volume)
        }
        return result
    }

    suspend fun issue(id: Int): CVIssueDetail {
        val o = single("issue/4000-$id", mapOf("field_list" to
            "id,name,issue_number,cover_date,store_date,image,deck,description,person_credits,character_credits,story_arc_credits,volume,site_detail_url"))
        return CVIssueDetail(o.getInt("id"), o.str("name"), o.str("issue_number"), o.str("cover_date"), o.str("store_date"),
            o.image(), o.str("deck"), o.str("description"),
            o.objects("person_credits").mapNotNull { r -> r.int("id")?.let { CVCredit(it, r.str("name"), r.str("role")) } },
            o.refs("character_credits"), o.refs("story_arc_credits"), o.ref("volume"), o.str("site_detail_url"))
    }

    suspend fun personSeries(id: Int): List<CVRef> =
        single("person/4040-$id", mapOf("field_list" to "id,name,volume_credits")).refs("volume_credits")

    suspend fun characterSeries(id: Int): List<CVRef> =
        single("character/4005-$id", mapOf("field_list" to "id,name,volume_credits")).refs("volume_credits")
}

// MARK: - Textos

object CVText {
    fun join(vararg parts: String?) = parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")

    fun issueTitle(series: String, number: String?) = if (number.isNullOrBlank()) series else "$series #$number"

    private val spanish = Locale("es", "AR")
    private val monthYear = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", spanish)
    private val full = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", spanish)
    val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("d 'de' MMMM", spanish)
    val weekday: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", spanish)

    private fun parse(text: String?) = text?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

    fun monthYear(text: String?) = parse(text)?.let { monthYear.format(it).capitalized() }
    fun fullDate(text: String?) = parse(text)?.let { full.format(it) }
    fun year(text: String?) = text?.take(4)?.toIntOrNull()

    fun String.capitalized() = replaceFirstChar { it.titlecase(spanish) }

    /** Del artículo largo de Comic Vine, solo la parte de la historia (como CVText.story en el iPhone). */
    fun story(html: String?): String? {
        if (html.isNullOrEmpty()) return null
        var s = html.replace(Regex("<table[\\s\\S]*?</table>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<figure[\\s\\S]*?</figure>", RegexOption.IGNORE_CASE), " ")
        val headings = Regex("<h[1-6][^>]*>([\\s\\S]*?)</h[1-6]>", RegexOption.IGNORE_CASE).findAll(s).toList()
        val storyWords = listOf("plot", "summary", "synopsis", "overview", "premise", "resumen")
        val kept = StringBuilder()
        var cursor = 0
        var isStory = true
        for (m in headings) {
            if (!isStory) break
            kept.append(s, cursor, m.range.first).append('\n')
            val heading = (plain(m.groupValues[1]) ?: "").lowercase()
            isStory = storyWords.any { heading.contains(it) }
            cursor = m.range.last + 1
        }
        if (isStory) kept.append(s.substring(cursor))
        s = kept.toString()
        return plain(s)
    }

    private val named = mapOf(
        "&quot;" to "\"", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">", "&nbsp;" to " ", "&ndash;" to "–",
        "&mdash;" to "—", "&hellip;" to "…", "&lsquo;" to "‘", "&rsquo;" to "’", "&ldquo;" to "“", "&rdquo;" to "”",
        "&laquo;" to "«", "&raquo;" to "»", "&iexcl;" to "¡", "&iquest;" to "¿", "&ntilde;" to "ñ", "&aacute;" to "á",
        "&eacute;" to "é", "&iacute;" to "í", "&oacute;" to "ó", "&uacute;" to "ú", "&times;" to "×",
    )

    fun decodeEntities(text: String): String {
        if (!text.contains('&')) return text
        var s = Regex("&#(x?)([0-9a-fA-F]+);").replace(text) { m ->
            val value = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isNotEmpty()) 16 else 10)
            if (value != null && Character.isValidCodePoint(value)) String(Character.toChars(value)) else m.value
        }
        named.forEach { (code, char) -> s = s.replace(code, char) }
        return s.replace("&amp;", "&")
    }

    /** Saca las etiquetas de HTML. */
    fun plain(html: String?): String? {
        if (html.isNullOrEmpty()) return null
        var s = html.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|h[1-6]|li|div|tr)>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
        s = decodeEntities(s)
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n\\s*\\n\\s*\\n+"), "\n\n")
            .trim()
        return s.ifEmpty { null }
    }

    data class CreditLine(val name: String, val personID: Int, val roles: List<String>)

    private val roleNames = mapOf(
        "writer" to "Guion", "artist" to "Dibujo", "penciler" to "Lápices", "penciller" to "Lápices",
        "inker" to "Tintas", "colorist" to "Color", "letterer" to "Rotulación", "cover" to "Portada",
        "editor" to "Edición", "other" to "Otros",
    )

    /** "writer, cover" → ["Guion", "Portada"]. */
    fun roleLabels(role: String?): List<String> {
        val result = mutableListOf<String>()
        for (part in (role ?: "").split(",")) {
            val key = part.trim().lowercase()
            if (key.isEmpty()) continue
            val label = roleNames[key] ?: key.replaceFirstChar { it.uppercase() }
            if (label !in result) result += label
        }
        return result
    }

    fun groupCredits(credits: List<CVCredit>): List<CreditLine> {
        val order = LinkedHashMap<String, Pair<Int, MutableList<String>>>()
        for (c in credits) {
            val name = c.name ?: continue
            val entry = order.getOrPut(name) { c.id to mutableListOf() }
            roleLabels(c.role).forEach { if (it !in entry.second) entry.second += it }
        }
        return order.map { (name, v) -> CreditLine(name, v.first, v.second) }
    }

    fun message(e: Throwable) = e.message ?: e.javaClass.simpleName

    fun normalize(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").trim()
}

/** Editoriales de cómics (no manga ni ediciones de otros países). Se usa en Inicio y en Próximos. */
object ComicPublishers {
    private val known = listOf("marvel", "dc comics", "image", "dark horse", "idw", "boom", "dynamite", "oni", "titan",
        "valiant", "mad cave", "ahoy", "vault", "archie", "aftershock", "awa", "artists writers", "skybound", "top cow",
        "zenescope", "black mask", "scout", "abstract studio", "humanoids", "fantagraphics", "drawn & quarterly", "dstlry",
        "tko", "massive", "rebellion", "2000 ad", "behemoth", "heavy metal", "source point", "bad idea", "magnetic", "first second")

    fun displayName(publisher: String) = when (publisher.lowercase()) {
        "image" -> "Image Comics"
        "marvel" -> "Marvel Comics"
        "boom", "boom!" -> "BOOM! Studios"
        "idw" -> "IDW Publishing"
        "dark horse" -> "Dark Horse Comics"
        else -> publisher
    }

    fun isComics(publisher: String?): Boolean {
        val p = publisher?.lowercase() ?: return false
        return known.any { p.startsWith(it) }
    }

    /** Solo editoriales de cómics. Si Comic Vine no dijo ninguna editorial, no filtra (para no dejar la lista vacía). */
    fun onlyComics(list: List<Release>) = if (list.any { it.publisher != null }) list.filter { isComics(it.publisher) } else list
}

fun JSONArray.objectList(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
