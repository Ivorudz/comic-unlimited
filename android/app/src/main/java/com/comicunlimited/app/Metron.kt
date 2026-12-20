package com.comicunlimited.app

import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate

// Conexión con Metron (metron.cloud), como Metron.swift en el iPhone.
// Uso personal y no comercial. Límite: unas 20 consultas por minuto y 5.000 por día.
// Usuario y contraseña: solo en este teléfono (la contraseña, cifrada).

class MetronException(message: String, val badLogin: Boolean = false, val tooMany: Boolean = false,
                      val network: Boolean = false) : Exception(message)

/** Ficha completa de un número de Metron (para la ficha de Próximos). */
data class MetronIssueDetail(
    val id: Int, val publisher: String?, val seriesName: String?, val seriesVolume: Int?, val seriesYear: Int?,
    val number: String?, val names: List<String>, val coverDate: String?, val storeDate: String?, val price: String?,
    val currency: String?, val pages: Int?, val desc: String?, val image: String?,
    val credits: List<Pair<String, List<String>>>, val cvID: Int?, val rating: String?, val ratingCount: Int?,
) {
    val seriesTitle get() = (seriesName ?: "Cómic") + if ((seriesVolume ?: 1) > 1) " (vol. $seriesVolume)" else ""
    val issueTitle get() = CVText.issueTitle(seriesTitle, number)
}

object Metron {
    /** Editoriales para elegir en Próximos: texto del botón y nombre para Metron. */
    val publishers = listOf("Marvel" to "marvel", "DC" to "dc comics", "Image" to "image", "Dark Horse" to "dark horse",
                            "IDW" to "idw", "BOOM!" to "boom", "Dynamite" to "dynamite")

    private fun auth(): String {
        val login = "${Settings.metronUser}:${Settings.metronPassword}"
        return "Basic " + Base64.encodeToString(login.toByteArray(), Base64.NO_WRAP)
    }

    /** `path` como "issue/12/" o una dirección completa (la "next" de una página). */
    suspend fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject = withContext(Dispatchers.IO) {
        if (!Settings.hasMetron) throw MetronException("Falta tu cuenta de Metron (Perfil → Cuentas).", badLogin = true)
        var url = if (path.startsWith("http")) path else Api.metron + path
        if (params.isNotEmpty()) url += "?" + params.toSortedMap().entries.joinToString("&") { "${it.key}=${Api.encode(it.value)}" }
        val (code, body) = try {
            Api.get(url, auth())
        } catch (e: Exception) {
            throw MetronException("Metron no responde (se agotó el tiempo de espera). Puede estar caído o muy lento.", network = true)
        }
        when (code) {
            200, 201 -> {}
            401, 403 -> throw MetronException("Metron dice que el usuario o la contraseña no son correctos.", badLogin = true)
            429 -> throw MetronException("Hicimos demasiadas consultas a Metron. Esperá un minuto y probá de nuevo.", tooMany = true)
            else -> throw MetronException("Metron respondió con un error: código $code")
        }
        runCatching { JSONObject(body) }.getOrNull() ?: throw MetronException("Metron respondió con un error: no se pudo leer la respuesta")
    }

    /** Cómics que salen entre `from` y `to` (de una editorial, si se pasa). Muestra lo que va llegando. */
    suspend fun releases(from: LocalDate, to: LocalDate, publisher: String?, maxPages: Int = 6,
                         onProgress: (suspend (List<Release>) -> Unit)? = null): List<Release> {
        val params = mutableMapOf("store_date_range_after" to from.toString(), "store_date_range_before" to to.toString())
        if (publisher != null) params["publisher_name"] = publisher
        val all = mutableListOf<JSONObject>()
        var page = get("issue/", params)
        var pages = 1
        while (true) {
            all += page.objects("results")
            onProgress?.invoke(convert(all))
            val next = page.str("next") ?: break
            if (pages >= maxPages) break
            page = get(next)
            pages++
        }
        return convert(all)
    }

    private fun convert(all: List<JSONObject>): List<Release> {
        val seen = HashSet<Int>()
        return all.mapNotNull { o ->
            val id = o.int("id") ?: return@mapNotNull null
            val date = o.str("store_date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            val s = o.optJSONObject("series")
            var series = s?.str("name") ?: "Sin título"
            val volume = s?.int("volume") ?: 1
            if (volume > 1) series += " (vol. $volume)"
            Release(id, series, o.str("number") ?: "", null, date, o.str("image"), null, null, metronID = id)
        }
    }

    suspend fun issueDetail(id: Int): MetronIssueDetail {
        val o = get("issue/$id/")
        val s = o.optJSONObject("series")
        val price = when (val p = o.opt("price")) {
            is Number -> "%.2f".format(java.util.Locale.ROOT, p.toDouble())
            is String -> p.ifBlank { null }
            else -> null
        }
        val rating = when (val r = o.opt("average_rating")) {
            is Number -> "%.1f".format(java.util.Locale.ROOT, r.toDouble())
            is String -> r.ifBlank { null }
            else -> null
        }
        return MetronIssueDetail(
            id = o.getInt("id"), publisher = o.optJSONObject("publisher")?.str("name"),
            seriesName = s?.str("name"), seriesVolume = s?.int("volume"), seriesYear = s?.int("year_began"),
            number = o.str("number"),
            names = o.optJSONArray("name")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } } } ?: emptyList(), coverDate = o.str("cover_date"), storeDate = o.str("store_date"),
            price = price, currency = o.str("price_currency"), pages = o.int("page"), desc = o.str("desc"), image = o.str("image"),
            credits = o.objects("credits").mapNotNull { c ->
                val name = c.str("creator") ?: return@mapNotNull null
                name to c.objects("role").mapNotNull { it.str("name") }
            },
            cvID = o.int("cv_id"), rating = rating, ratingCount = o.int("rating_count"),
        )
    }
}

// MARK: - Metron: "leído" con tus estrellas, y promedio de la comunidad (como MetronSync en Reviews.swift)

object MetronSync {
    private const val KEY = "settings.metronSync"
    /** Mandar a tu colección de Metron lo que terminás de leer (y tus estrellas). Prendido salvo que lo apagues. */
    var enabled by androidx.compose.runtime.mutableStateOf(true)
        private set

    fun init() { enabled = Settings.prefs.getBoolean(KEY, true) }
    fun changeEnabled(on: Boolean) { enabled = on; Settings.prefs.edit().putBoolean(KEY, on).apply() }

    private val metronIDs = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    private val ratings = java.util.concurrent.ConcurrentHashMap<Int, Pair<Double, Int>>()

    private fun auth(): String {
        val login = "${Settings.metronUser}:${Settings.metronPassword}"
        return "Basic " + Base64.encodeToString(login.toByteArray(), Base64.NO_WRAP)
    }

    /** El número de Metron que corresponde a un número de Comic Vine. */
    suspend fun metronID(cv: Int): Int? {
        metronIDs[cv]?.let { return it }
        if (!Settings.hasMetron) return null
        val page = runCatching { Metron.get("issue/", mapOf("cv_id" to "$cv")) }.getOrNull() ?: return null
        val results = page.objects("results")
        // Por las dudas: si Metron no entendió el filtro, devuelve muchísimos; solo sirve si es uno.
        if ((page.int("count") ?: results.size) != 1) return null
        val id = results.firstOrNull()?.int("id") ?: return null
        metronIDs[cv] = id
        return id
    }

    /** Marca como leído en tu colección de Metron (con tus estrellas, si pusiste). */
    suspend fun markRead(cvID: Int) {
        if (!enabled || !Settings.hasMetron) return
        val issue = metronID(cvID) ?: return
        val key = "issue-$cvID"
        val body = JSONObject().put("issue_id", issue)
        RealLibrary.entry(key)?.rating?.let { body.put("rating", it) }
        val result = withContext(Dispatchers.IO) {
            runCatching { Api.send("POST", Api.metron + "collection/scrobble/", mapOf("Authorization" to auth()), body.toString()) }.getOrNull()
        } ?: return
        if (result.first !in 200..299) return
        val id = runCatching { JSONObject(result.second).int("id") }.getOrNull() ?: return
        RealLibrary.setMetronCollectionID(id, key)
    }

    /** Cambiaste las estrellas de algo que ya está en tu colección de Metron. */
    suspend fun updateRating(collectionID: Int, stars: Int) {
        if (!enabled || !Settings.hasMetron) return
        withContext(Dispatchers.IO) {
            runCatching { Api.send("PATCH", Api.metron + "collection/$collectionID/", mapOf("Authorization" to auth()),
                                   JSONObject().put("rating", stars).toString()) }
        }
    }

    /** Promedio de la comunidad de Metron para un número de Comic Vine: (promedio, votos). */
    suspend fun communityRating(cvID: Int): Pair<Double, Int>? {
        ratings[cvID]?.let { return it }
        val id = metronID(cvID) ?: return null
        val detail = runCatching { Metron.issueDetail(id) }.getOrNull() ?: return null
        val result = rating(detail) ?: return null
        ratings[cvID] = result
        return result
    }

    fun rating(d: MetronIssueDetail): Pair<Double, Int>? {
        val average = d.rating?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val count = d.ratingCount?.takeIf { it > 0 } ?: return null
        return average to count
    }
}
