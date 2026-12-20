package com.comicunlimited.app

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
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("comicID", comicID); put("title", title); cvIssueID?.let { put("cvIssueID", it) }
        put("start", start); put("end", end); put("seconds", seconds); put("fromPage", fromPage); put("toPage", toPage)
    }

    val pages get() = (toPage - fromPage).coerceAtLeast(0) + 1

    companion object {
        fun fromJson(o: JSONObject) = ReadingSession(
            o.getString("id"), o.getString("comicID"), o.optString("title"), if (o.has("cvIssueID")) o.optInt("cvIssueID") else null,
            o.getLong("start"), o.getLong("end"), o.optInt("seconds"), o.optInt("fromPage"), o.optInt("toPage"),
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

    private fun save() {
        val a = JSONArray()
        sessions.forEach { a.put(it.toJson()) }
        runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(a.toString())
            tmp.renameTo(file)
        }
    }

    /** Guarda una lectura. Si es el mismo cómic y pasaron menos de 10 minutos desde la anterior, se suman. */
    fun record(comic: LocalComic, start: Long, end: Long, seconds: Int, fromPage: Int, toPage: Int) {
        load()
        if (seconds < 10) return
        val last = sessions.firstOrNull()
        if (last != null && last.comicID == comic.id && start - last.end < 600_000) {
            sessions[0] = last.copy(end = end, seconds = last.seconds + seconds,
                                    fromPage = minOf(last.fromPage, fromPage), toPage = maxOf(last.toPage, toPage))
        } else {
            sessions.add(0, ReadingSession(UUID.randomUUID().toString(), comic.id, comic.displayTitle, comic.cvIssueID,
                                           start, end, seconds, minOf(fromPage, toPage), maxOf(fromPage, toPage)))
            while (sessions.size > 3000) sessions.removeAt(sessions.lastIndex)
        }
        save()
    }

    fun delete(id: String) { load(); sessions.removeAll { it.id == id }; save() }
    fun clear() { load(); sessions.clear(); save() }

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
            Text("Todavía no hay lecturas. Cada vez que leas un cómic tuyo, se anota acá cuándo, qué páginas y cuánto tiempo.",
                 color = AppColors.ink2, modifier = Modifier.padding(top = 16.dp))
        }
        val grouped = sessions.groupBy { ReadingHistory.dayKey(it.start) }
        grouped.forEach { (day, list) ->
            item(key = "t-$day") { SectionTitle(ReadingHistory.dayLabel(list.first().start)) }
            items(list, key = { it.id }) { s ->
                val comic = Library.comic(s.comicID)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    if (comic != null) LocalCover(comic, Modifier.width(40.dp), showProgress = false)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(comic?.displayTitle ?: s.title, color = AppColors.ink, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text("${time.format(s.start)} · ${ReadingHistory.duration(s.seconds)} · " +
                             (if (s.fromPage == s.toPage) "página ${s.fromPage + 1}" else "páginas ${s.fromPage + 1}–${s.toPage + 1}"),
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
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
