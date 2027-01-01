package com.comicunlimited.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Tus cómics reales (números sueltos, series completas y arcos): en qué lista los pusiste
// (Quiero leer, Leyendo, Leído) y qué puntaje les diste. Como RealLibrary.swift en el iPhone.
// Se guarda solo en este teléfono, y solo texto (la portada es un link, no la imagen).

enum class ReadStatus(val raw: String, val label: String) {
    WANT("quiero", "Quiero leer"), READING("leyendo", "Leyendo"), READ("leido", "Leído");

    companion object { fun of(raw: String?) = entries.firstOrNull { it.raw == raw } }
}

enum class EntryKind(val raw: String) { ISSUE("issue"), SERIES("series"), ARC("arc") }

data class NamedRef(val id: Int, val name: String)

/** Una página marcada en tu comentario (0.10): número de página y tu nota. Nunca la imagen: tus amigos que tienen
 *  ese cómic ven la página de su propia copia; los demás, solo el número. */
/** Una página de tu comentario. `image`: tuya = nombre del archivo; de un amigo = "suId/archivo.jpg". */
data class PageRef(val page: Int, val total: Int, val note: String? = null, val spoiler: Boolean = false, val image: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("page", page).put("total", total).apply {
        note?.takeIf { it.isNotEmpty() }?.let { put("note", it.take(500)) }
        if (spoiler) put("spoiler", true)
        image?.let { put("image", it) }
    }

    companion object {
        fun fromJson(o: JSONObject): PageRef? {
            val page = o.int("page") ?: return null
            return PageRef(page, o.int("total") ?: 0, o.str("note"), o.optBoolean("spoiler", false),
                           o.str("image")?.takeIf { it.isNotEmpty() && it.length <= 200 })
        }

        fun list(array: JSONArray?): List<PageRef>? =
            array?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } } }?.takeIf { it.isNotEmpty() }
    }
}

data class RealEntry(
    val id: Int,
    val kind: EntryKind,
    val title: String,
    val coverURL: String?,
    val series: NamedRef?,
    val writers: List<NamedRef> = emptyList(),
    val characters: List<NamedRef> = emptyList(),
    val status: ReadStatus? = null,
    val rating: Int? = null,
    /** Manitos: -1 = 👎, 1 = 👍, 2 = 👍👍. */
    val thumbs: Int? = null,
    val updated: Long = System.currentTimeMillis(),
    /** Tu comentario (y cuándo lo escribiste). */
    val review: String? = null,
    val reviewDate: Long? = null,
    /** En qué ítem de tu colección de Metron quedó (para actualizar las estrellas allá). */
    val metronCollectionID: Int? = null,
    /** Tu comentario tiene spoilers (tus amigos lo ven tapado hasta tocarlo). */
    val spoiler: Boolean = false,
    /** Páginas marcadas en tu comentario (0.10). */
    val pages: List<PageRef>? = null,
    /** Cuándo pasó a "Leído" (0.11, para las estadísticas). En lo de antes, null: se usa `updated`. */
    val readDate: Long? = null,
) {
    val key get() = "${kind.raw}-$id"
    /** Fecha en que lo leíste (o la última vez que cambió, si es de antes de la 0.11). */
    val finishedAt get() = readDate ?: updated
    val isIssue get() = kind == EntryKind.ISSUE
    val isEmpty get() = status == null && rating == null && thumbs == null && review == null && pages == null

    /** Cuánto pesa en las sugerencias de "Para vos". Negativo = no te gustó. */
    val weight: Double
        get() {
            val stars = rating?.let { it - 2.5 }
            val hands = thumbs?.let { if (it < 0) -1.5 else if (it == 1) 1.5 else 2.5 }
            if (stars != null && hands != null) return (stars + hands) / 2
            stars?.let { return it }
            hands?.let { return it }
            return when (status) { ReadStatus.READING -> 1.5; ReadStatus.WANT -> 1.0; ReadStatus.READ -> 0.5; null -> 0.0 }
        }

    fun toJson() = JSONObject().apply {
        put("id", id); put("kind", kind.raw); put("title", title); coverURL?.let { put("coverURL", it) }
        series?.let { put("series", JSONObject().put("id", it.id).put("name", it.name)) }
        put("writers", JSONArray(writers.map { JSONObject().put("id", it.id).put("name", it.name) }))
        put("characters", JSONArray(characters.map { JSONObject().put("id", it.id).put("name", it.name) }))
        status?.let { put("status", it.raw) }; rating?.let { put("rating", it) }; thumbs?.let { put("thumbs", it) }
        put("updated", updated)
        review?.let { put("review", it) }; reviewDate?.let { put("reviewDate", it) }
        metronCollectionID?.let { put("metronCollectionID", it) }
        if (spoiler) put("spoiler", true)
        pages?.let { list -> put("pages", JSONArray(list.map { it.toJson() })) }
        readDate?.let { put("readDate", it) }
    }

    companion object {
        private fun refs(o: JSONObject, key: String) = o.objects(key).mapNotNull { r -> r.int("id")?.let { NamedRef(it, r.optString("name")) } }

        fun fromJson(o: JSONObject) = RealEntry(
            id = o.getInt("id"), kind = EntryKind.entries.firstOrNull { it.raw == o.str("kind") } ?: EntryKind.ISSUE,
            title = o.optString("title"), coverURL = o.str("coverURL"),
            series = o.optJSONObject("series")?.let { r -> r.int("id")?.let { NamedRef(it, r.optString("name")) } },
            writers = refs(o, "writers"), characters = refs(o, "characters"), status = ReadStatus.of(o.str("status")),
            rating = o.int("rating"), thumbs = o.int("thumbs"), updated = o.optLong("updated"),
            review = o.str("review"), reviewDate = if (o.has("reviewDate")) o.optLong("reviewDate") else null,
            metronCollectionID = o.int("metronCollectionID"),
            spoiler = o.optBoolean("spoiler", false),
            pages = PageRef.list(o.optJSONArray("pages")),
            readDate = if (o.has("readDate")) o.optLong("readDate") else null,
        )

        fun of(d: CVIssueDetail) = RealEntry(
            id = d.id, kind = EntryKind.ISSUE, title = d.title, coverURL = d.image?.small,
            series = d.volume?.let { v -> v.name?.let { NamedRef(v.id, it) } },
            writers = d.personCredits.filter { (it.role ?: "").lowercase().contains("writer") }
                .mapNotNull { c -> c.name?.let { NamedRef(c.id, it) } }.take(3),
            characters = d.characterCredits.take(3).mapNotNull { c -> c.name?.let { NamedRef(c.id, it) } },
        )

        fun of(d: CVVolumeDetail): RealEntry {
            fun top(list: List<CVCountRef>, n: Int) = list.sortedByDescending { it.count }.take(n).mapNotNull { c -> c.name?.let { NamedRef(c.id, it) } }
            val name = d.name ?: "Serie"
            return RealEntry(d.id, EntryKind.SERIES, name, d.image?.small, NamedRef(d.id, name),
                             top(d.personCredits, 2), top(d.characterCredits, 3))
        }

        fun of(d: CVArcDetail) = RealEntry(d.id, EntryKind.ARC, d.name ?: "Arco", d.image?.small, null)

        /** Un archivo tuyo unido a Comic Vine (nil si no tiene ficha). */
        fun of(c: LocalComic): RealEntry? {
            val issueID = c.cvIssueID ?: return null
            return RealEntry(issueID, EntryKind.ISSUE, c.cvTitle ?: c.displayTitle, c.cvCoverURL,
                             c.cvSeriesID?.let { NamedRef(it, c.cvSeriesName ?: c.displayTitle) })
        }
    }
}

object RealLibrary {
    private const val KEY = "real.library"
    val entries = mutableStateMapOf<String, RealEntry>()
    private var loaded = false

    fun init() {
        if (loaded) return
        loaded = true
        runCatching {
            JSONArray(Settings.prefs.getString(KEY, "[]")).objectList().forEach {
                runCatching { RealEntry.fromJson(it) }.getOrNull()?.let { e -> entries[e.key] = e }
            }
        }
    }

    fun entry(key: String) = entries[key]

    private fun save(entry: RealEntry, share: Boolean = true) {
        val old = entries[entry.key]
        val now = System.currentTimeMillis()
        // Fecha de leído: al pasar a "Leído" (lo leído antes de la 0.11 se queda con su última fecha).
        val readDate = when {
            entry.status != ReadStatus.READ -> null
            old?.status != ReadStatus.READ -> now
            else -> entry.readDate ?: old?.readDate ?: old?.updated
        }
        val e = entry.copy(updated = now, readDate = readDate)
        if (e.isEmpty) entries.remove(e.key) else entries[e.key] = e
        store()
        AccountProgress.changed()
        // Pasó a Leído: vuelve a contar en las rutas aunque lo hubieras desmarcado.
        if (e.isIssue && e.status == ReadStatus.READ && old?.status != ReadStatus.READ) GuideProgress.finishedAgain(listOf(e.id))
        // Si entraste a la comunidad, se sube (o se borra) allá.
        if (share) AppFiles.scope.launch { Community.push(entries[e.key], e.key) }
    }

    /**
     * Al abrir la ficha de un número que ya está en tus listas: completa guionistas y personajes si faltaban
     * (los que vienen de tus archivos se guardan sin ellos). Sirve para las estadísticas. No cambia la fecha.
     */
    fun completeCredits(detail: CVIssueDetail) {
        if ("issue-${detail.id}" in entries) IssueCast.save(detail)
        completeCredits(RealEntry.of(detail))
    }

    private fun completeCredits(template: RealEntry) {
        val e = entries[template.key] ?: return
        if (!e.isIssue || e.writers.isNotEmpty() || e.characters.isNotEmpty()) return
        if (template.writers.isEmpty() && template.characters.isEmpty()) return
        entries[e.key] = e.copy(writers = template.writers, characters = template.characters, series = e.series ?: template.series)
        store()
    }

    private fun store() {
        Settings.prefs.edit().putString(KEY, JSONArray(entries.values.map { it.toJson() }).toString()).apply()
    }

    /** Lo que llegó de tu cuenta (otro teléfono): se guarda tal cual, sin fechas nuevas ni avisar a tus amigos. */
    fun restore(put: List<RealEntry>, drop: Set<String>) {
        drop.forEach { entries.remove(it) }
        put.forEach { entries[it.key] = it }
        store()
    }

    /** Cambia la lista. Tocar la misma de nuevo la saca. */
    fun toggleStatus(status: ReadStatus, template: RealEntry) {
        val e = entries[template.key] ?: template
        // Si lo sacás de "Leído", tampoco cuenta más en las rutas por haberlo leído en Marvel Comics.
        if (e.status == ReadStatus.READ && e.isIssue) GuideProgress.forget(e.id)
        save(e.copy(status = if (e.status == status) null else status))
    }

    /** Guarda (o borra, si queda vacío) tu comentario. Comentar pasa a "Leído" si no estaba en ninguna lista. */
    fun setReview(text: String?, template: RealEntry, spoiler: Boolean = false) {
        val e = entries[template.key] ?: template
        val clean = text?.trim().orEmpty()
        val review = clean.ifEmpty { null }
        save(e.copy(review = review, reviewDate = review?.let { System.currentTimeMillis() }, spoiler = review != null && spoiler,
                    status = if (review != null && e.status == null) ReadStatus.READ else e.status))
    }

    /** Guarda el comentario junto con las páginas marcadas que elegiste (vacío = sin páginas). */
    fun saveComment(text: String?, spoiler: Boolean, pages: List<PageRef>, template: RealEntry) {
        val e = entries[template.key] ?: template
        val review = text?.trim().orEmpty().ifEmpty { null }
        val list = pages.sortedBy { it.page }.take(20).ifEmpty { null }
        val kept = list.orEmpty().mapNotNull { it.image }.toSet()
        SharedPages.forget(e.pages.orEmpty().mapNotNull { it.image }.filter { it !in kept })
        save(e.copy(review = review, spoiler = review != null && spoiler, pages = list,
                    reviewDate = if (review == null && list == null) null else System.currentTimeMillis(),
                    status = if (review != null && e.status == null) ReadStatus.READ else e.status))
    }

    /** Agrega o cambia una página en tu comentario (desde el lector, manteniendo apretado el marcador). */
    fun setPage(ref: PageRef, template: RealEntry) {
        val e = entries[template.key] ?: template
        e.pages?.firstOrNull { it.page == ref.page }?.image?.takeIf { it != ref.image }?.let { SharedPages.forget(listOf(it)) }
        val list = ((e.pages ?: emptyList()).filter { it.page != ref.page } + ref).sortedBy { it.page }.take(20)
        save(e.copy(pages = list, reviewDate = System.currentTimeMillis(), status = e.status ?: ReadStatus.READING))
    }

    /** Saca una página de tu comentario. */
    fun removePage(page: Int, template: RealEntry) {
        val e = entries[template.key] ?: return
        val list = e.pages ?: return
        if (list.none { it.page == page }) return
        SharedPages.forget(list.filter { it.page == page }.mapNotNull { it.image })
        val rest = list.filter { it.page != page }.ifEmpty { null }
        save(e.copy(pages = rest, reviewDate = if (e.review == null && rest == null) null else e.reviewDate))
    }

    /** Tus comentarios, el más nuevo primero. */
    val reviews: List<RealEntry>
        get() = entries.values.filter { it.review != null || it.pages != null }.sortedByDescending { it.reviewDate ?: 0 }

    fun setMetronCollectionID(id: Int, key: String) {
        val e = entries[key] ?: return
        save(e.copy(metronCollectionID = id), share = false)
    }

    /** Portadas que faltan (por ejemplo, de comentarios viejos): se piden a Comic Vine de una sola vez. */
    private var fillingCovers = false
    suspend fun fillMissingCovers() {
        if (fillingCovers || !Settings.hasComicVine) return
        val ids = entries.values.filter { it.coverURL == null && it.id > 0 && it.isIssue }.map { it.id }
        if (ids.isEmpty()) return
        fillingCovers = true
        try {
            val found = runCatching { ComicVine.issues(ids.take(100)) }.getOrNull() ?: return
            found.forEach { issue ->
                val e = entries["issue-${issue.id}"] ?: return@forEach
                val url = issue.image?.small ?: return@forEach
                entries[e.key] = e.copy(coverURL = url)
            }
            store()
        } finally {
            fillingCovers = false
        }
    }

    /**
     * Completa lo que falta de los números que leíste (lo de Marvel Comics se guardaba sin serie, y lo de tus archivos
     * sin guionistas): la serie de todos con una consulta cada 100, y guionistas y personajes de hasta 40 por vez.
     */
    private var completing = false
    suspend fun completeMissing() {
        if (completing || !Settings.hasComicVine) return
        completing = true
        try {
            fun read() = entries.values.filter { it.isIssue && it.status == ReadStatus.READ && it.id > 0 }
            val noSeries = read().filter { it.series == null }.map { it.id }
            if (noSeries.isNotEmpty()) {
                runCatching { ComicVine.issues(noSeries.take(300)) }.getOrNull()?.forEach { issue ->
                    val e = entries["issue-${issue.id}"] ?: return@forEach
                    val volume = issue.volume ?: return@forEach
                    if (e.series == null && volume.name != null) entries[e.key] = e.copy(series = NamedRef(volume.id, volume.name))
                }
                store()
            }
            // Se pregunta una sola vez por número; también lo marcado en las rutas desde versiones viejas.
            val recent = read().sortedByDescending { it.finishedAt }.map { it.id }
            val old = (GuideProgress.markedIDs.filter { it > 0 } - recent.toSet()).sorted()
            for (id in (recent + old).filterNot { IssueCast.has(it) }.take(40)) {
                val detail = runCatching { ComicVine.issue(id) }.getOrNull() ?: return
                IssueCast.save(detail)
                completeCredits(RealEntry.of(detail))
                kotlinx.coroutines.delay(1200)
            }
        } finally {
            completing = false
        }
    }

    /** Estrellas. Tocar la misma lo borra. Puntuar pasa a "Leído" si no estaba en ninguna lista. */
    fun setRating(rating: Int, template: RealEntry) {
        val e = entries[template.key] ?: template
        val r = if (e.rating == rating) null else rating
        save(e.copy(rating = r, status = if (r != null && e.status == null) ReadStatus.READ else e.status))
        // Si ya está en tu colección de Metron, se actualizan ahí las estrellas.
        val item = e.metronCollectionID
        if (item != null && r != null) AppFiles.scope.launch { MetronSync.updateRating(item, r) }
    }

    fun setThumbs(value: Int, template: RealEntry) {
        val e = entries[template.key] ?: template
        val t = if (e.thumbs == value) null else value
        save(e.copy(thumbs = t, status = if (t != null && e.status == null) ReadStatus.READ else e.status))
    }

    /** Empezaste un número (pasa a "Leyendo", salvo que esté en "Leído") o lo terminaste (pasa a "Leído"). */
    fun startedOrFinished(template: RealEntry, finished: Boolean) {
        val e = entries[template.key] ?: template
        if (finished) {
            if (e.status == ReadStatus.READ) return
            save(e.copy(status = ReadStatus.READ, coverURL = e.coverURL ?: template.coverURL, series = e.series ?: template.series))
        } else {
            if (e.status == ReadStatus.READ || e.status == ReadStatus.READING) return
            save(e.copy(status = ReadStatus.READING, coverURL = e.coverURL ?: template.coverURL, series = e.series ?: template.series))
        }
        // "Ana empezó / terminó …" en la actividad de tus amigos (solo números).
        if (e.isIssue) {
            val posted = entries[e.key] ?: e
            AppFiles.scope.launch { Social.postActivity(if (finished) ActivityVerb.FINISHED else ActivityVerb.STARTED, posted) }
        }
    }

    /** Empezaste a leer desde un arco: pasa a "Leyendo" si no estaba en Leyendo ni Leído. */
    fun startedArc(id: Int, name: String) = startedOrFinished(RealEntry(id, EntryKind.ARC, name, null, null), finished = false)

    fun updateFromReading(comic: LocalComic, finished: Boolean) {
        RealEntry.of(comic)?.let { startedOrFinished(it, finished) }
    }

    /** Algo cambió en las listas o los puntajes (para recalcular "Para vos"). */
    val signature: String
        get() = entries.values.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.status?.raw ?: "-"}:${it.rating ?: 0}:${it.thumbs ?: 0}" }
}

// MARK: - Botones en la ficha

/** Listas, estrellas y manitos de la ficha de un cómic, una serie o un arco. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RealLibraryControls(template: RealEntry, showsStatus: Boolean = true) {
    val entry = RealLibrary.entries[template.key]
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (showsStatus) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadStatus.entries.forEach { status ->
                    val on = entry?.status == status
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .background(if (on) AppColors.ink else AppColors.chip)
                            .clickable { RealLibrary.toggleStatus(status, template) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(status.label, color = if (on) AppColors.paper else AppColors.ink, fontWeight = FontWeight.SemiBold,
                             style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Tu puntaje", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            // Estrellas y manitos en la misma fila; si no entran, las manitos bajan solas.
            FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row {
                    val rating = entry?.rating ?: 0
                    for (n in 1..5) {
                        val on = rating >= n
                        Icon(if (on) Icons.Filled.Star else Icons.Outlined.StarOutline, contentDescription = null,
                             tint = if (on) AppColors.current.star else AppColors.line,
                             modifier = Modifier.size(40.dp).clip(CircleShape).clickable { RealLibrary.setRating(n, template) }
                                 .padding(6.dp).semantics { contentDescription = "$n de 5" })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.height(40.dp)) {
                    Thumb(-1, 1, "No me gustó", entry?.thumbs == -1) { RealLibrary.setThumbs(-1, template) }
                    Thumb(1, 1, "Me gustó", entry?.thumbs == 1) { RealLibrary.setThumbs(1, template) }
                    Thumb(2, 2, "Me encantó", entry?.thumbs == 2) { RealLibrary.setThumbs(2, template) }
                }
            }
            Text("Podés usar estrellas y manitos a la vez. Tu puntaje y tus listas se usan para \"Para vos\" en Inicio.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Thumb(value: Int, count: Int, label: String, on: Boolean, onClick: () -> Unit) {
    val color = if (value < 0) AppColors.ink2 else AppColors.accent
    Row(
        Modifier.clip(CircleShape).background(if (on) color else AppColors.chip).clickable(onClick = onClick)
            .semantics { contentDescription = label }.height(36.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) {
            val icon = if (value < 0) (if (on) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown)
                       else (if (on) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp)
            Icon(icon, contentDescription = null, tint = if (on) AppColors.paper else color, modifier = Modifier.size(19.dp).width(19.dp))
        }
    }
}
