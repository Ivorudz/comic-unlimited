package com.comicunlimited.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

// Historial de lectura (como ReadingHistory.swift del iPhone): cuándo leíste, qué páginas y cuánto tiempo.
// Se guarda en `files/historial.json`, solo en el teléfono.

data class ReadingSession(
    val id: String, val comicID: String, val title: String, val cvIssueID: Int?,
    val start: Long, val end: Long, val seconds: Int, val fromPage: Int, val toPage: Int,
    val finished: Boolean = false,
    /** Lo leíste en Marvel Comics (con el link de su tapa). */
    val marvel: Boolean = false, val cover: String? = null,
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("comicID", comicID); put("title", title); cvIssueID?.let { put("cvIssueID", it) }
        put("start", start); put("end", end); put("seconds", seconds); put("fromPage", fromPage); put("toPage", toPage)
        if (finished) put("finished", true)
        if (marvel) put("marvel", true)
        cover?.let { put("cover", it) }
    }

    /** 0 = no se sabe cuáles (lo que leíste en Marvel antes de que el historial lo anotara: `toPage` es -1). */
    val pages get() = (toPage - fromPage + 1).coerceAtLeast(0)

    companion object {
        fun fromJson(o: JSONObject) = ReadingSession(
            o.getString("id"), o.getString("comicID"), o.optString("title"), if (o.has("cvIssueID")) o.optInt("cvIssueID") else null,
            o.getLong("start"), o.getLong("end"), o.optInt("seconds"), o.optInt("fromPage"), o.optInt("toPage"),
            o.optBoolean("finished"), o.optBoolean("marvel"), if (o.has("cover")) o.getString("cover") else null,
        )
    }
}

object ReadingHistory {
    val sessions = mutableStateListOf<ReadingSession>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "historial.json")

    fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) runCatching { sessions += ReadingSession.fromJson(a.getJSONObject(i)) }
        }
    }

    /** Lo que llegó de tu cuenta (otro teléfono). */
    fun restore(put: List<ReadingSession>, drop: Set<String>) {
        load()
        val ids = put.map { it.id }.toSet() + drop
        val all = (sessions.filter { it.id.lowercase() !in ids } + put).sortedByDescending { it.start }.take(LIMIT)
        sessions.clear()
        sessions.addAll(all)
        save()
    }

    private fun save() {
        AccountProgress.changed()
        val a = JSONArray()
        sessions.forEach { a.put(it.toJson()) }
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(a.toString())
            tmp.renameTo(file)
        }
    }

    /** Guarda una lectura. Si es el mismo cómic y pasaron menos de 10 minutos desde la anterior, se suman. */
    fun record(comic: LocalComic, start: Long, end: Long, seconds: Int, fromPage: Int, toPage: Int, finished: Boolean) {
        if (seconds < 10) return
        record(ReadingSession(UUID.randomUUID().toString(), comic.id, comic.displayTitle, comic.cvIssueID,
                              start, end, seconds, minOf(fromPage, toPage), maxOf(fromPage, toPage), finished))
    }

    fun record(session: ReadingSession) {
        load()
        val joined = sessions.firstOrNull()?.let { joined(it, session) }
        if (joined != null) sessions[0] = joined
        else {
            sessions.add(0, session)
            while (sessions.size > LIMIT) sessions.removeAt(sessions.lastIndex)
        }
        save()
    }

    /** Las dos lecturas en una, si es el mismo cómic y lo retomaste enseguida (si no, null). */
    fun joined(last: ReadingSession, new: ReadingSession): ReadingSession? {
        if (last.comicID != new.comicID || new.start - last.end >= 600_000 || last.pages == 0) return null
        return last.copy(end = new.end, seconds = last.seconds + new.seconds, fromPage = minOf(last.fromPage, new.fromPage),
                         toPage = maxOf(last.toPage, new.toPage), finished = last.finished || new.finished)
    }

    /** Una sola vez: lo que habías terminado en Marvel Comics antes de que el historial lo anotara. De eso solo se sabe
     *  el día y la hora en que quedó en Leído (sin páginas ni tiempo). */
    fun addOldMarvelReads() {
        if (Settings.prefs.getBoolean(OLD_MARVEL, false)) return
        Settings.prefs.edit().putBoolean(OLD_MARVEL, true).apply()
        load()
        MarvelLinks.load()
        val old = oldMarvelReads(RealLibrary.entries.values.toList(), MarvelLinks.ids.keys.toSet(), sessions)
        if (old.isEmpty()) return
        val all = (sessions + old).sortedByDescending { it.start }.take(LIMIT)
        sessions.clear()
        sessions.addAll(all)
        save()
    }

    fun oldMarvelReads(entries: List<RealEntry>, inMarvel: Set<Int>, known: List<ReadingSession>): List<ReadingSession> {
        val done = known.mapNotNull { it.cvIssueID }.toSet()
        return entries.mapNotNull { e ->
            val date = e.readDate
            if (e.kind != EntryKind.ISSUE || e.status != ReadStatus.READ || date == null || e.id !in inMarvel || e.id in done) null
            else ReadingSession(UUID.randomUUID().toString(), marvelID(e.id), e.title, e.id, date, date, 0, 0, -1,
                                finished = true, marvel = true, cover = e.coverURL)
        }
    }

    fun marvelID(cvID: Int) = "marvel-$cvID"
    private const val LIMIT = 3000
    private const val OLD_MARVEL = "history.oldMarvelReads"

    fun delete(id: String) { load(); sessions.removeAll { it.id == id }; save() }
    fun clear() { load(); sessions.clear(); AccountProgress.cleared("hist"); save() }

    /** Últimos 7 días: tiempo, páginas y cómics distintos. */
    data class Summary(val seconds: Int, val pages: Int, val comics: Int, val days: Int)

    fun lastWeek(): Summary {
        load()
        val since = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        val recent = sessions.filter { it.end >= since }
        val days = recent.map { dayKey(it.start) }.toSet().size
        return Summary(recent.sumOf { it.seconds }, recent.sumOf { it.pages }, recent.map { it.comicID }.toSet().size, days)
    }

    fun dayKey(time: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(time)

    fun dayLabel(time: Long): String {
        val today = dayKey(System.currentTimeMillis())
        val yesterday = dayKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis)
        return when (dayKey(time)) {
            today -> "Hoy"
            yesterday -> "Ayer"
            else -> SimpleDateFormat("EEEE d 'de' MMMM", Locale("es")).format(time).replaceFirstChar { it.uppercase() }
        }
    }

    fun duration(seconds: Int): String {
        val minutes = (seconds + 30) / 60
        return when {
            seconds < 60 -> "menos de 1 min"
            minutes < 60 -> "$minutes min"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }
}

/** Junta las páginas que vas viendo en el lector de Marvel y, al terminar el cómic, pasar a otro o salir, lo anota en el
 *  historial. Solo usa "en qué página vas" (`MarvelPage`), que la app ya sabía. */
object MarvelSessionLog {
    private class Current(val cvID: Int, val title: String, val cover: String?) {
        val start = System.currentTimeMillis()
        val seen = mutableSetOf<Int>()
    }

    private var current: Current? = null

    /** Estás viendo la página `page` (la primera es 1). */
    fun page(page: Int, cvID: Int, query: MarvelQuery) {
        if (page <= 0) return
        if (current?.cvID != cvID) {
            close()
            current = Current(cvID, query.title, query.cover ?: MarvelReading.entries[cvID]?.cover)
        }
        current?.seen?.add(page - 1)
    }

    /** Lo terminaste. */
    fun finish(cvID: Int) { if (current?.cvID == cvID) close(finished = true) }

    /** Cerraste el lector, saliste de la app o pasaste a otro cómic. Se anota si pasaste alguna página, lo terminaste o
     *  estuviste al menos 30 segundos. */
    fun close(finished: Boolean = false) {
        val c = current ?: return
        current = null
        val end = System.currentTimeMillis()
        val seconds = ((end - c.start) / 1000).toInt()
        if (c.seen.isEmpty() || (c.seen.size < 2 && !finished && seconds < 30)) return
        ReadingHistory.record(ReadingSession(UUID.randomUUID().toString(), ReadingHistory.marvelID(c.cvID), c.title, c.cvID,
                                             c.start, end, seconds, c.seen.min(), c.seen.max(), finished, marvel = true, cover = c.cover))
    }
}

/** Perfil → Historial de lectura. */
@Composable
fun ReadingHistoryScreen() {
    ReadingHistory.load()
    var clearing by remember { mutableStateOf(false) }
    val sessions = ReadingHistory.sessions.toList()
    val week = ReadingHistory.lastWeek()
    val time = SimpleDateFormat("HH:mm", Locale.getDefault())
    Page("Historial de lectura") {
        item {
            Card(Modifier.padding(top = 8.dp)) {
                Text("Últimos 7 días", color = AppColors.ink, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Stat(ReadingHistory.duration(week.seconds), "leyendo", Modifier.weight(1f))
                    Stat("${week.pages}", "páginas", Modifier.weight(1f))
                    Stat("${week.comics}", if (week.comics == 1) "cómic" else "cómics", Modifier.weight(1f))
                }
                if (week.days > 0) Text(if (week.days == 1) "Leíste 1 día de 7." else "Leíste ${week.days} días de 7.",
                                        color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (sessions.isEmpty()) item {
            Text("Todavía no hay lecturas. Cada vez que leas un cómic, se anota acá cuándo, qué páginas y cuánto tiempo.",
                 color = AppColors.ink2, modifier = Modifier.padding(top = 16.dp))
        }
        val grouped = sessions.groupBy { ReadingHistory.dayKey(it.start) }
        grouped.forEach { (day, list) ->
            item(key = "t-$day") { SectionTitle(ReadingHistory.dayLabel(list.first().start)) }
            items(list, key = { it.id }) { s ->
                val comic = Library.comic(s.comicID)
                // Tocar una lectura de Marvel abre la ficha del cómic.
                val open = if (s.marvel && s.cvIssueID != null) Modifier.clickable { Nav.push(Route.Issue(s.cvIssueID, s.title)) } else Modifier
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().then(open).padding(vertical = 6.dp)) {
                    if (comic != null) LocalCover(comic, Modifier.width(40.dp), showProgress = false)
                    else if (s.marvel) RemoteCover(s.cover, Modifier.width(40.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(comic?.displayTitle ?: s.title, color = AppColors.ink, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text(time.format(s.start) + if (s.pages == 0) "" else " · ${ReadingHistory.duration(s.seconds)} · " +
                             (if (s.fromPage == s.toPage) "página ${s.fromPage + 1}" else "páginas ${s.fromPage + 1}–${s.toPage + 1}"),
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        if (s.marvel) Text("En Marvel Comics", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        if (s.finished) Text("✓ Lo terminaste", color = AppColors.accent, fontWeight = FontWeight.SemiBold,
                                             style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { ReadingHistory.delete(s.id) }) { Icon(Icons.Filled.Close, "Borrar esta lectura", tint = AppColors.ink2) }
                }
                Divider()
            }
        }
        if (sessions.isNotEmpty()) item {
            TextButton(onClick = { clearing = true }, modifier = Modifier.padding(top = 12.dp)) {
                Text("Borrar todo el historial", color = AppColors.danger)
            }
        }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("¿Borrar todo el historial?") },
        text = { Text("Se borran las lecturas anotadas. Tus cómics y la página donde quedaste no cambian.") },
        confirmButton = { TextButton(onClick = { ReadingHistory.clear(); clearing = false }) { Text("Borrar", color = AppColors.danger) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancelar") } },
    )
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = AppColors.accent, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Text(label, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
    }
}
