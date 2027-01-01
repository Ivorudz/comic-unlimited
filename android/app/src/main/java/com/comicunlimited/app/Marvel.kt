package com.comicunlimited.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

// "Leer en Marvel Comics" (como MarvelWeb.swift en el iPhone): abre el lector web oficial de Marvel Comics
// (marvelcomicsapp.com) dentro de la app, con la cuenta y la suscripción de cada persona. Viene apagado: cada uno
// lo prende si quiere, después del aviso (`MARVEL_WARNING`). La app no copia nada de la página: solo guarda
// el número de cada cómic en Marvel Comics y usa la dirección de la página para saber en qué cómic estás.

/** Números de cada cómic en Marvel Comics, guardados en el teléfono (`files/marvel-comics.json`). */
object MarvelLinks {
    const val SITE = "https://www.marvelcomicsapp.com"

    /** Código de Comic Vine del número → número en Marvel Comics. */
    val ids = mutableStateMapOf<Int, Int>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "marvel-comics.json")

    fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val o = JSONObject(file.readText())
            o.keys().forEach { k -> k.toIntOrNull()?.let { ids[it] = o.getInt(k) } }
        }
    }

    fun id(forCV: Int): Int? { load(); return ids[forCV] }

    /** El código de Comic Vine de un número de Marvel Comics ya guardado. */
    fun cv(forMarvel: Int): Int? { load(); return ids.entries.firstOrNull { it.value == forMarvel }?.key }

    fun set(marvelID: Int?, forCV: Int) {
        load()
        if (marvelID == null) ids.remove(forCV) else ids[forCV] = marvelID
        val o = JSONObject()
        ids.forEach { (k, v) -> o.put(k.toString(), v) }
        runCatching { file.writeText(o.toString()) }
        AccountProgress.changed()
    }

    /** Lo que llegó de tu cuenta (otro teléfono). */
    fun restore(all: Map<Int, Int>) {
        load()
        ids.clear()
        ids.putAll(all)
        val o = JSONObject()
        ids.forEach { (k, v) -> o.put(k.toString(), v) }
        runCatching { file.writeText(o.toString()) }
    }

    fun viewerURL(id: Int) = "$SITE/viewer/$id"
    fun issueURL(id: Int) = "$SITE/issues/$id"

    /** Abre el cómic en la app oficial de Marvel Comics; si no está instalada, su página en el navegador. */
    fun openInApp(context: Context, id: Int) {
        val app = Intent(Intent.ACTION_VIEW, Uri.parse("marvelcomicsapp://viewer?issueId=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(app)
        } catch (_: ActivityNotFoundException) {
            openOutside(context, issueURL(id))
        }
    }

    fun openOutside(context: Context, url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** El número de Marvel Comics de una dirección como .../viewer/1477 o .../issues/1477. */
    fun marvelID(url: String?): Int? {
        val uri = url?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!host.endsWith("marvelcomicsapp.com")) return null
        val parts = uri.pathSegments
        if (parts.size < 2 || parts[0] !in setOf("viewer", "issues")) return null
        return parts[1].toIntOrNull()
    }
}

/**
 * Mail y contraseña de Marvel Comics (de WEBTOON), guardados solo en este teléfono (la contraseña cifrada).
 * Se completan solos en las páginas de inicio de sesión de Marvel Comics, WEBTOON o Disney, dentro de la app.
 */
object MarvelAccount {
    private const val EMAIL = "marvel.email"
    private const val PASSWORD = "marvel.password"
    const val USE_GOOGLE = "marvel.useGoogle"

    var email by mutableStateOf(""); private set
    var useGoogle by mutableStateOf(true); private set
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        email = Settings.prefs.getString(EMAIL, "") ?: ""
        useGoogle = Settings.prefs.getBoolean(USE_GOOGLE, true)
    }

    val password: String
        get() = Settings.prefs.getString(PASSWORD, null)?.let { runCatching { SecretStore.decrypt(it) }.getOrNull() } ?: ""
    val isSet get() = run { load(); email.isNotEmpty() } && password.isNotEmpty()

    fun save(email: String, password: String) {
        load()
        this.email = email.trim()
        Settings.prefs.edit().putString(EMAIL, this.email).putString(PASSWORD, SecretStore.encrypt(password)).apply()
    }

    fun forget() {
        email = ""
        Settings.prefs.edit().remove(EMAIL).remove(PASSWORD).apply()
    }

    fun changeUseGoogle(on: Boolean) {
        useGoogle = on
        Settings.prefs.edit().putBoolean(USE_GOOGLE, on).apply()
    }
}

/** Lo que se busca en Marvel Comics: serie, número y año de tapa (para elegir el volumen correcto). */
data class MarvelQuery(
    val series: String,
    val number: String,
    val year: Int?,
    /** Tapa de Comic Vine, para la pantalla de espera mientras se abre. */
    val cover: String? = null,
    /** Serie de Comic Vine (para saber cuál es el número siguiente). */
    val volumeID: Int? = null,
    /** Arcos de Comic Vine de este número (para saber si es parte del arco desde donde lo abriste; no se guarda). */
    val arcIDs: List<Int>? = null,
) {
    val title get() = if (number.isEmpty()) series else "$series #$number"
    val text get() = listOf(series, number).filter { it.isNotEmpty() }.joinToString(" ")

    /** La búsqueda de Marvel Comics ya hecha, en la pestaña de números: /explore?q=…&tab=Issues */
    val searchURL get() = "${MarvelLinks.SITE}/explore?q=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20") + "&tab=Issues"

    companion object {
        fun year(date: String?) = date?.take(4)?.toIntOrNull()
    }
}

/**
 * Los cómics que estás leyendo en Marvel Comics (para "Seguir leyendo" de Inicio).
 * Solo datos de Comic Vine (título, link de la tapa) y cuándo lo abriste (`files/marvel-leyendo.json`).
 */
object MarvelReading {
    data class Entry(
        /** Código de Comic Vine del número. */
        val id: Int, val series: String, val number: String, val year: Int?, val cover: String?,
        val lastOpened: Long, val volumeID: Int?, val context: ReadContext?,
        /** En qué página ibas (la primera es 1) y cuántas tiene (desde la 0.19). */
        val page: Int? = null, val total: Int? = null,
        /** Todavía no lo abriste: es el que sigue después de este (el que terminaste). */
        val after: Int? = null,
    ) {
        /** "Quedan 17 páginas", como lo elegiste en Personalizar. */
        val progressText get() = if (page != null && total != null) Settings.progressText.text(page, total) else null

        val query get() = MarvelQuery(series, number, year, cover, volumeID)

        fun toJson() = JSONObject().apply {
            put("id", id); put("series", series); put("number", number); year?.let { put("year", it) }
            cover?.let { put("cover", it) }; put("lastOpened", lastOpened); volumeID?.let { put("volumeID", it) }
            context?.let { put("context", it.toJson()) }
            page?.let { put("page", it) }; total?.let { put("total", it) }; after?.let { put("after", it) }
        }

        companion object {
            fun fromJson(o: JSONObject) = Entry(
                o.getInt("id"), o.optString("series"), o.optString("number"),
                if (o.has("year")) o.getInt("year") else null, o.optString("cover").ifEmpty { null },
                o.optLong("lastOpened"), if (o.has("volumeID")) o.getInt("volumeID") else null,
                ReadContext.fromJson(o.optJSONObject("context")),
                o.optInt("page").takeIf { it > 0 }, o.optInt("total").takeIf { it > 0 },
                if (o.has("after")) o.getInt("after") else null,
            )
        }
    }

    val entries = mutableStateMapOf<Int, Entry>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "marvel-leyendo.json")

    fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) runCatching { Entry.fromJson(a.getJSONObject(i)).let { entries[it.id] = it } }
        }
    }

    /** Lo más reciente primero. */
    val recent: List<Entry> get() { load(); return entries.values.sortedByDescending { it.lastOpened } }

    /** Abriste el cómic en el lector de Marvel: va a "Seguir leyendo" y a tu lista "Leyendo". */
    fun opened(cvID: Int, query: MarvelQuery, context: ReadContext? = null) {
        load()
        RouteTrip.started()
        val ctx = context ?: entries[cvID]?.context
        entries[cvID] = Entry(cvID, query.series, query.number, query.year, query.cover, System.currentTimeMillis(),
                              query.volumeID ?: entries[cvID]?.volumeID, ctx, entries[cvID]?.page, entries[cvID]?.total)
        save()
        // Empezar a leer desde un arco pasa el arco a "Leyendo" (como con tus archivos).
        if (ctx != null && ctx.kind == ReadContext.Kind.ARC) RealLibrary.startedArc(ctx.id, ctx.name)
        RealLibrary.startedOrFinished(template(cvID, query), finished = false)
    }

    /** Pasaste de página en el lector de Marvel. */
    fun setPage(cvID: Int, page: Int, total: Int) {
        load()
        val entry = entries[cvID] ?: return
        if (entry.page == page && entry.total == total) return
        entries[cvID] = entry.copy(page = page, total = total)
        save()
    }

    /** Terminaste el cómic ("Ya lo terminé" o al pasar al siguiente en el lector de Marvel). */
    fun finished(cvID: Int, query: MarvelQuery) {
        passed.remove(cvID)
        MarvelSessionLog.finish(cvID)
        RealLibrary.startedOrFinished(template(cvID, query), finished = true)
        // Cuenta como leído en las rutas (avanza "Seguí por acá", medallas y puntos).
        GuideProgress.markRead(cvID)
        RereadPlan.done(listOf("cv:$cvID"))
        remove(cvID)
    }

    /** Los que terminaste y pasaste al siguiente desde el lector (ahí ya se sabe cuál abriste). */
    private val passed = HashSet<Int>()

    /** Terminaste un cómic y no abriste otro: el que sigue queda esperando en "Seguir leyendo". */
    suspend fun queueNext(after: Int, query: MarvelQuery, context: ReadContext?) {
        load()
        val upcoming = MarvelNext.upcoming(after, query, context) ?: return
        val ctx = upcoming.context
        val next = upcoming.next?.let { MarvelNext.exact(it.cvID, it.query) } ?: return
        if (after in passed) return
        // Si ya lo habías empezado, solo pasa adelante (con su página).
        val entry = entries[next.cvID] ?: Entry(next.cvID, next.query.series, next.query.number, next.query.year, next.query.cover,
                                                0, next.query.volumeID, ctx, after = after)
        entries[next.cvID] = entry.copy(lastOpened = System.currentTimeMillis(), context = ctx ?: entry.context)
        save()
    }

    /** Pasaste a otro cómic desde el lector: el que había quedado esperando ya no hace falta. */
    fun moved(from: Int, to: Int) {
        load()
        passed.add(from)
        val waiting = entries.values.filter { it.after == from && it.id != to }.map { it.id }
        if (waiting.isEmpty()) return
        waiting.forEach { entries.remove(it) }
        save()
    }

    /** Lo terminaste en tus archivos: las entradas de Marvel de esos números salen de "Seguir leyendo". */
    fun finishedElsewhere(cvIDs: List<Int>) {
        load()
        if (cvIDs.none { it in entries }) return
        cvIDs.forEach { entries.remove(it) }
        save()
    }

    /** "Quitar de Seguir leyendo" (vuelve si lo abrís de nuevo). */
    fun remove(cvID: Int) {
        load()
        entries.remove(cvID)
        save()
    }

    fun template(cvID: Int, query: MarvelQuery) = RealEntry(
        cvID, EntryKind.ISSUE, query.title, query.cover,
        (query.volumeID ?: entries[cvID]?.volumeID)?.let { NamedRef(it, query.series) },
    )

    /** ¿Este número es parte del arco, serie, lista o ruta? Sin los arcos del número, para un arco se le pregunta a Comic Vine. */
    suspend fun belongs(cvID: Int, volumeID: Int?, arcIDs: List<Int>?, context: ReadContext): Boolean = when (context.kind) {
        ReadContext.Kind.SERIES -> volumeID == context.id
        ReadContext.Kind.LIST -> CustomListStore.list(context.id)?.items?.any { it.cvID == cvID } == true
        ReadContext.Kind.ROUTE -> RouteInfo.all.getOrNull(context.id)?.let { GuideRoutesStore.route(it.id) }
            ?.items?.any { it.cvID == cvID } == true
        ReadContext.Kind.ARC -> when {
            arcIDs?.contains(context.id) == true -> true
            ReadingOrderStore.order(context.id)?.items?.any { it.cvID == cvID } == true -> true
            ArcIssues.issues(context.id)?.contains(cvID) == true -> true
            arcIDs != null || !Settings.hasComicVine -> false
            else -> runCatching { ComicVine.storyArc(context.id) }.getOrNull()?.issues?.any { it.id == cvID } == true
        }
    }

    /** Lo que llegó de tu cuenta (otro teléfono). */
    fun restore(put: List<Entry>, drop: Set<Int>) {
        load()
        drop.forEach { entries.remove(it) }
        put.forEach { entries[it.id] = it }
        save()
    }

    private fun save() {
        AccountProgress.changed()
        val a = JSONArray()
        entries.values.forEach { a.put(it.toJson()) }
        runCatching { file.writeText(a.toString()) }
    }
}

/** Página del lector de Marvel: número de Marvel Comics, página (la primera es 1) y total. */
data class MarvelPage(val issue: Int, val page: Int, val total: Int, /** Pantalla final: la que ofrece el siguiente. */ val ended: Boolean = false) {
    /** "Página 5 de 22 · quedan 17". */
    val text: String get() {
        if (ended) return "Leído ✓"
        val left = total - page
        return "Página $page de $total" + if (left <= 0) "" else if (left == 1) " · queda 1" else " · quedan $left"
    }
}

/** ¿La serie es de Marvel? Se mira tu Biblioteca y, si no, se le pregunta a Comic Vine (una vez por serie; queda guardado). */
object MarvelPublisher {
    private const val KEY = "marvel.publisherByVolume"

    fun isMarvel(name: String?) = name?.lowercase()?.contains("marvel") == true

    suspend fun isMarvel(volumeID: Int): Boolean {
        Library.comics.firstOrNull { it.cvSeriesID == volumeID && !it.cvPublisher.isNullOrEmpty() }?.let { return isMarvel(it.cvPublisher) }
        val saved = runCatching { JSONObject(Settings.prefs.getString(KEY, "{}") ?: "{}") }.getOrDefault(JSONObject())
        if (saved.has(volumeID.toString())) return isMarvel(saved.getString(volumeID.toString()))
        if (!Settings.hasComicVine) return false
        val name = runCatching { ComicVine.publishers(listOf(volumeID))[volumeID] }.getOrNull() ?: return false
        saved.put(volumeID.toString(), name)
        Settings.prefs.edit().putString(KEY, saved.toString()).apply()
        return isMarvel(name)
    }
}

// MARK: - El número siguiente

/**
 * Al terminar un cómic, el lector de Marvel ofrece leer el siguiente y pasa a otro número (/viewer/N).
 * Acá se averigua qué cómic es, solo con datos que ya tenemos y con Comic Vine (no se lee nada de la página).
 */
object MarvelNext {
    data class Found(val cvID: Int, val query: MarvelQuery)

    suspend fun identify(marvelID: Int, after: Int, query: MarvelQuery): Found? {
        // 1. Ese número de Marvel ya estaba guardado para otro cómic.
        val known = MarvelLinks.cv(marvelID)
        if (known != null && known != after) {
            MarvelReading.entries[known]?.let { return Found(known, it.query) }
            if (!Settings.hasComicVine) return null
            val issue = runCatching { ComicVine.issues(listOf(known)) }.getOrNull()?.firstOrNull() ?: return null
            return Found(known, MarvelQuery(issue.volume?.name ?: query.series, issue.issueNumber ?: "",
                                            MarvelQuery.year(issue.coverDate), issue.image?.medium, issue.volume?.id))
        }
        return nextInSeries(after, query)
    }

    /** Lo que viene: los que ya leíste (se pueden saltear) y el primero sin leer, con sus datos por si no hay internet. */
    data class Upcoming(val skipped: List<SkippedIssue>, val next: Step?, val first: Step?, val context: ReadContext?)
    data class Step(val cvID: Int, val query: MarvelQuery)

    /**
     * Lo que sigue después de un cómic. En una ruta, lista o arco con orden, manda ese orden; si no, los números
     * siguientes de la serie. Los que elegiste volver a leer no cuentan como leídos.
     */
    suspend fun upcoming(after: Int, query: MarvelQuery, context: ReadContext?): Upcoming? {
        val read = GuideProgress.readSet() - RereadPlan.issues
        if (context != null && context.kind != ReadContext.Kind.SERIES) {
            val steps = following(after, context)
            if (steps != null) {
                val skipped = ArrayList<Step>()
                val next = steps.firstOrNull { s -> if (s.cvID in read) { skipped += s; false } else true }
                return if (next == null && skipped.isEmpty()) null else upcoming(skipped, next, context)
            }
            // Un arco sin orden de lectura: sigue la serie.
            if (context.kind != ReadContext.Kind.ARC || ReadingOrderStore.order(context.id) != null) return null
        }
        return inSeries(after, query, read, context?.takeIf { it.kind == ReadContext.Kind.SERIES })
    }

    private fun upcoming(skipped: List<Step>, next: Step?, context: ReadContext?) =
        Upcoming(skipped.map { SkippedIssue("cv:${it.cvID}", it.query.title, RereadPlan.readDate(it.cvID)) }, next, skipped.firstOrNull(), context)

    /** Los números siguientes de la serie. Los que están en tus listas como Leído no hace falta preguntarlos. */
    private suspend fun inSeries(after: Int, query: MarvelQuery, read: Set<Int>, context: ReadContext?): Upcoming? {
        val mine = RealLibrary.entries.values.filter { it.isIssue && it.id in read && it.series?.id == query.volumeID && query.volumeID != null }
            .associateBy { it.title.substringAfterLast(" #", "") }
        val skipped = ArrayList<Step>()
        var last = Step(after, query)
        var asked = 0
        while (asked < 5) {
            val number = following(last.query.number) ?: break
            val known = mine[number]
            val step = if (known != null) Step(known.id, query.copy(number = number, year = null, cover = known.coverURL, arcIDs = null))
                       else { asked += 1; nextInSeries(last.cvID, last.query)?.let { Step(it.cvID, it.query) } } ?: break
            if (step.cvID !in read) return upcoming(skipped, step, context)
            skipped += step
            last = step
        }
        return if (skipped.isEmpty()) null else upcoming(skipped, null, context)
    }

    /** Lo más común: el número que sigue de la misma serie (#9 → #10), según Comic Vine. */
    suspend fun nextInSeries(after: Int, query: MarvelQuery): Found? {
        if (!Settings.hasComicVine) return null
        val number = following(query.number) ?: return null
        val volumeID = query.volumeID
            ?: runCatching { ComicVine.issues(listOf(after)) }.getOrNull()?.firstOrNull()?.volume?.id ?: return null
        val issue = runCatching { ComicVine.findIssue(volumeID, number) }.getOrNull() ?: return null
        if (issue.id == after) return null
        return Found(issue.id, MarvelQuery(query.series, issue.issueNumber ?: number, MarvelQuery.year(issue.coverDate),
                                           issue.image?.medium, volumeID))
    }

    /**
     * Los que siguen en la ruta, la lista o el arco (con orden de lectura guardado) desde donde lo abriste.
     * null si no hay un orden que seguir o el cómic no es parte.
     */
    private fun following(after: Int, context: ReadContext): Sequence<Step>? = when (context.kind) {
        ReadContext.Kind.SERIES -> null
        ReadContext.Kind.ROUTE -> RouteInfo.all.getOrNull(context.id)?.let { GuideRoutesStore.route(it.id) }?.let { route ->
            // Como "Seguí por acá": se saltea lo que no es del camino elegido.
            val path = GuideProgress.path(route.id)
            val parts = GuideProgress.parts(route.id)
            rest(route.items) { it.cvID == after }?.filter { GuideRoutesStore.follows(it, path, parts) }?.map { item ->
                Step(item.cvID, MarvelQuery(route.series.getOrNull(item.series)?.name ?: "", item.number, null, GuideCovers.url(item.cvID)))
            }
        }
        ReadContext.Kind.LIST -> CustomListStore.list(context.id)?.items?.let { items ->
            rest(items) { it.cvID == after }?.mapNotNull { item ->
                item.cvID?.let { Step(it, MarvelQuery(item.series ?: item.title, item.number ?: "", null, item.cover)) }
            }
        }
        ReadContext.Kind.ARC -> ReadingOrderStore.order(context.id)?.items?.let { items ->
            rest(items) { it.cvID == after }?.mapNotNull { item ->
                item.cvID?.let { Step(it, MarvelQuery(item.series, item.number ?: "", MarvelQuery.year(item.coverDate))) }
            }
        }
    }

    /** Lo que viene después del último que cumple. */
    private fun <T> rest(items: List<T>, isThis: (T) -> Boolean): Sequence<T>? {
        val position = items.indexOfLast(isThis)
        return if (position < 0) null else items.asSequence().drop(position + 1)
    }

    /**
     * Serie, número, año y tapa exactos de Comic Vine (para encontrarlo bien en Marvel Comics);
     * si no se puede preguntar, los que ya se sabían.
     */
    suspend fun exact(id: Int, fallback: MarvelQuery?): Found? {
        if (Settings.hasComicVine) {
            runCatching { ComicVine.issues(listOf(id)) }.getOrNull()?.firstOrNull()?.let { issue ->
                return Found(id, MarvelQuery(issue.volume?.name ?: fallback?.series ?: "", issue.issueNumber ?: fallback?.number ?: "",
                                             MarvelQuery.year(issue.coverDate), issue.image?.medium ?: fallback?.cover, issue.volume?.id))
            }
        }
        val f = fallback ?: return null
        return if (f.series.isEmpty()) null else Found(id, f)
    }

    /** "9" → "10"; "9.1" → "10". Sin número, nada. */
    fun following(number: String): String? {
        val text = number.trim()
        text.toIntOrNull()?.let { return (it + 1).toString() }
        text.toDoubleOrNull()?.let { return (Math.floor(it).toInt() + 1).toString() }
        return null
    }
}

// MARK: - La sesión

/**
 * Mantiene iniciada la sesión de Marvel Comics aunque se cierre la app (como MarvelSessionKeeper en el iPhone).
 * Se guarda una copia cifrada de las cookies de la sesión de Marvel Comics en este teléfono y, al abrir,
 * se devuelven las que falten. Nada se manda a ningún lado; "Cerrar sesión de Marvel" la borra.
 */
object MarvelSession {
    private const val KEY = "marvel.session"
    private val sites = listOf("https://www.marvelcomicsapp.com", "https://marvelcomicsapp.com")
    private val names = Regex("(?i)comics|token|auth|session|profile")

    private fun cookies(url: String): List<Pair<String, String>> =
        CookieManager.getInstance().getCookie(url).orEmpty().split(";").mapNotNull { part ->
            val name = part.substringBefore("=").trim()
            if (name.isEmpty() || !part.contains("=")) null else name to part.substringAfter("=").trim()
        }

    /** Guarda la copia (después de cada página y al cerrar la pantalla). */
    fun keep() {
        val found = sites.flatMap { cookies(it) }.filter { names.containsMatchIn(it.first) }.distinctBy { it.first }
        if (found.isEmpty()) return
        val o = JSONObject()
        found.forEach { (n, v) -> o.put(n, v) }
        Settings.prefs.edit().putString(KEY, SecretStore.encrypt(o.toString())).apply()
        CookieManager.getInstance().flush()
    }

    /** Antes de abrir la página: devuelve las cookies guardadas que falten (duran 30 días). */
    fun restore() {
        val saved = Settings.prefs.getString(KEY, null)?.let { runCatching { JSONObject(SecretStore.decrypt(it)) }.getOrNull() } ?: return
        val have = sites.flatMap { cookies(it) }.map { it.first }.toSet()
        val manager = CookieManager.getInstance()
        saved.keys().forEach { name ->
            if (name in have) return@forEach
            manager.setCookie(sites[0], "$name=${saved.getString(name)}; Domain=.marvelcomicsapp.com; Path=/; Max-Age=2592000; Secure")
        }
        manager.flush()
    }

    /** Para el diagnóstico: nombres de las cookies (nunca su contenido). */
    fun describe(): List<String> {
        val live = sites.flatMap { cookies(it) }.map { it.first }.distinct().sorted()
        val copy = Settings.prefs.getString(KEY, null)?.let { runCatching { JSONObject(SecretStore.decrypt(it)).length() }.getOrNull() } ?: 0
        return live.map { "marvelcomicsapp.com · $it" } + "copia guardada: $copy cookies"
    }

    /** Cerrar sesión: se borran las cookies de las páginas de la cuenta de Marvel y la copia. */
    fun signOut() {
        val manager = CookieManager.getInstance()
        val hosts = listOf("www.marvelcomicsapp.com", "marvelcomicsapp.com", "api.marvelcomicsapp.com")
        hosts.forEach { host ->
            val url = "https://$host"
            cookies(url).forEach { (name, _) ->
                manager.setCookie(url, "$name=; Max-Age=0; Path=/")
                manager.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.marvelcomicsapp.com")
            }
        }
        manager.flush()
        Settings.prefs.edit().remove(KEY).apply()
    }
}

// MARK: - Lo que la app hace adentro de la página

object MarvelScripts {
    /** Páginas donde se completa el inicio de sesión (Marvel Comics, WEBTOON, Disney). En ninguna otra. */
    val loginHosts = listOf("marvelcomicsapp.com", "webtoons.com", "webtoon.com", "disney.com", "go.com", "disneyplus.com")

    fun isLoginHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return loginHosts.any { h == it || h.endsWith(".$it") }
    }

    /** Reglas de origen para los scripts que solo corren en esas páginas. */
    val loginOrigins: Set<String> get() = loginHosts.flatMap { listOf("https://$it", "https://*.$it") }.toSet()
    val marvelOrigins = setOf("https://www.marvelcomicsapp.com", "https://marvelcomicsapp.com", "https://*.marvelcomicsapp.com")

    /** Chrome de Mac (la página de Marvel solo deja leer en computadora). */
    const val DESKTOP_AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Antes de que cargue la página: una Mac sin pantalla táctil (la página mira esto para mandar a su app). */
    const val DESKTOP = """
(function () {
  try {
    Object.defineProperty(Navigator.prototype, 'maxTouchPoints', { get: function () { return 0; }, configurable: true });
    Object.defineProperty(Navigator.prototype, 'platform', { get: function () { return 'MacIntel'; }, configurable: true });
    var data = navigator.userAgentData;
    if (data) {
      var brands = data.brands || [];
      var fake = {
        brands: brands, mobile: false, platform: 'macOS',
        getHighEntropyValues: function () {
          return Promise.resolve({ brands: brands, mobile: false, platform: 'macOS', platformVersion: '14.0.0', architecture: 'x86', model: '' });
        },
        toJSON: function () { return { brands: brands, mobile: false, platform: 'macOS' }; }
      };
      Object.defineProperty(Navigator.prototype, 'userAgentData', { get: function () { return fake; }, configurable: true });
    }
  } catch (e) {}
})();
"""

    private lateinit var appContext: Context
    private val files = HashMap<String, String>()

    fun init(context: Context) { appContext = context.applicationContext }

    private fun asset(name: String) = files.getOrPut(name) { appContext.assets.open(name).bufferedReader().use { it.readText() } }

    /** Corre el script cuando la página ya armó su contenido (los scripts se agregan al empezar cada página). */
    private fun whenReady(script: String) =
        "(function(){var run=function(){\n$script\n};if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',run);}else{run();}})();"

    /** Completa mail y contraseña y toca los botones de entrar ("Get Started", "Continue with Google", "Sign In"). */
    fun login(): String {
        val set = MarvelAccount.isSet
        val cfg = JSONObject()
            .put("email", if (set) MarvelAccount.email else "")
            .put("password", if (set) MarvelAccount.password else "")
            .put("useGoogle", MarvelAccount.useGoogle)
            .put("hosts", JSONArray(loginHosts))
        return whenReady(asset("marvel-login.js").replace("__CONFIG__", cfg.toString()))
    }

    /** Busca en los resultados de Explorar el número con la misma serie y número (y el año más cercano). */
    fun search(query: MarvelQuery): String {
        val cfg = JSONObject().put("query", query.text).put("series", query.series).put("number", query.number)
        query.year?.let { cfg.put("year", it) }
        return whenReady(asset("marvel-search.js").replace("__CONFIG__", cfg.toString()))
    }

    val diagnostics get() = asset("marvel-diagnostics.js")

    /** Zoom con dos dedos en el lector de Marvel, también viñeta por viñeta (el mismo texto que `MarvelScripts.zoom` de iOS). */
    val zoom get() = asset("marvel-zoom.js")

    /** En qué página vas y cuántas tiene el cómic (nada más que esos dos números; el mismo texto que `MarvelScripts.pages` de iOS). */
    val pages get() = asset("marvel-pages.js")

    /** Esconde las barras de arriba y de abajo del lector de Marvel (con estilos; la página no cambia). */
    fun hideBars(show: Boolean) = """
(function () {
  if (window.top !== window || window.__cuBars) return;
  window.__cuBars = true;
  window.__cuShowBars = $show;
  var css = ['viewer-top-bar', 'viewer-bottom-bar', 'viewer-seek-bar', 'viewer-seek-preview']
    .map(function (t) { return '[data-testid="' + t + '"]'; }).join(',') + '{display:none!important}';
  function apply() {
    var root = document.head || document.documentElement;
    if (!root) return;
    var s = document.getElementById('cu-hide-bars');
    if (!s) { s = document.createElement('style'); s.id = 'cu-hide-bars'; s.textContent = css; root.appendChild(s); }
    var media = window.__cuShowBars ? 'not all' : 'all';
    if (s.media !== media) s.media = media;
  }
  apply();
  setInterval(apply, 1000);
})();
"""

    /** Mostrar u ocultar las barras de Marvel con la página abierta. */
    fun setBars(show: Boolean) =
        "window.__cuShowBars = $show; var s = document.getElementById('cu-hide-bars'); if (s) { s.media = window.__cuShowBars ? 'not all' : 'all'; } true;"

    /** El lector de Marvel responde a teclas (como en la computadora): → siguiente, ← anterior, S Smart Panel, Z zoom. */
    fun key(key: String, code: String, keyCode: Int) =
        "window.dispatchEvent(new KeyboardEvent('keydown',{key:'$key',code:'$code',keyCode:$keyCode,which:$keyCode,bubbles:true,cancelable:true}));"
}
