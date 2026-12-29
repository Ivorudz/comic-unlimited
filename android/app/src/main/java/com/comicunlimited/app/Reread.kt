package com.comicunlimited.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId

// Volver a leer (como Reread.swift en el iPhone): al terminar un cómic, si los que siguen ya los leíste,
// la app avisa cuáles y cuándo, y se elige entre saltearlos o volver a leerlos.
// Releer no borra nada: siguen en Leído, con sus estrellas, comentarios, puntos y medallas.

/** Un cómic que sigue y ya leíste. [key]: "cv:ID" (Comic Vine) o "file:ID" (un archivo tuyo sin ficha). */
data class SkippedIssue(val key: String, val title: String, val date: Long?)

/** Los que elegiste volver a leer y todavía no terminaste otra vez: no se saltean. */
object RereadPlan {
    private const val KEY = "reread.pending"
    private var state by mutableStateOf<Set<String>?>(null)
    val keys: Set<String>
        get() = state ?: Settings.prefs.getStringSet(KEY, null).orEmpty().toSet().also { state = it }

    /** Los números de Comic Vine que están esperando que los releas. */
    val issues: Set<Int> get() = keys.mapNotNull { it.removePrefix("cv:").toIntOrNull() }.toSet()

    fun add(items: List<SkippedIssue>) = set(keys + items.map { it.key })
    /** Lo terminaste otra vez (o ya no lo querés releer). */
    fun done(finished: Collection<String>) { if (finished.any { it in keys }) set(keys - finished.toSet()) }
    fun clear() = set(emptySet())

    private fun set(new: Set<String>) {
        state = new
        Settings.prefs.edit().putStringSet(KEY, new).apply()
    }

    fun keys(comic: LocalComic): List<String> {
        val ids = listOfNotNull(comic.cvIssueID) + comic.contents.orEmpty().map { it.cvID }
        return if (ids.isEmpty()) listOf("file:${comic.id}") else ids.map { "cv:$it" }
    }

    /** Cuándo leíste un número (null si no quedó guardado, por ejemplo en las marcas de versiones viejas). */
    fun readDate(cvID: Int): Long? =
        RealLibrary.entry("issue-$cvID")?.takeIf { it.status == ReadStatus.READ }?.finishedAt
            ?: Library.comics.firstOrNull { c -> c.finished && (c.cvIssueID == cvID || c.contents.orEmpty().any { it.cvID == cvID }) }?.lastOpened
}

/** Las frases del aviso. */
object SkipText {
    /** "Fallen Son #1, #2 y #3", "Thor #80 y 6 más". */
    fun names(titles: List<String>, limit: Int = 4): String {
        val shown = if (titles.size > limit + 1) titles.take(limit) else titles
        var series: String? = null
        val parts = shown.map { title ->
            val name = title.substringBeforeLast(" #", "")
            val short = if (name.isNotEmpty() && name == series) "#" + title.substringAfterLast(" #") else title
            series = name.ifEmpty { null }
            short
        }.toMutableList()
        if (shown.size < titles.size) parts += "${titles.size - shown.size} más"
        return if (parts.size < 2) parts.firstOrNull().orEmpty() else parts.dropLast(1).joinToString(", ") + " y " + parts.last()
    }

    /** "el 12 de marzo de 2025" o "entre el … y el …"; vacío si no se sabe. */
    fun dates(dates: List<Long?>, zone: ZoneId = ZoneId.systemDefault()): String {
        val known = dates.filterNotNull().sorted()
        if (known.isEmpty()) return ""
        fun day(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val (first, last) = known.first() to known.last()
        return when {
            known.size < dates.size -> "el último, el ${longDate(last)}"
            day(first) == day(last) -> "el ${longDate(last)}"
            else -> "entre el ${longDate(first)} y el ${longDate(last)}"
        }
    }

    fun title(count: Int) = if (count == 1) "El que sigue ya lo leíste" else "Los $count que siguen ya los leíste"

    fun detail(items: List<SkippedIssue>): String {
        val dates = dates(items.map { it.date })
        return names(items.map { it.title }) + if (dates.isEmpty()) "." else " · $dates."
    }

    fun again(count: Int) = if (count == 1) "Volver a leerlo" else "Volver a leerlos"
}

/**
 * El aviso al terminar: qué cómics se van a saltear y los dos botones. [nextTitle] = con cuál se sigue si los
 * salteás (null = no hay ninguno sin leer después).
 */
@Composable
fun SkipCard(skipped: List<SkippedIssue>, nextTitle: String?, modifier: Modifier = Modifier, onSkip: () -> Unit, onAgain: () -> Unit) {
    Surface(color = AppColors.card, contentColor = AppColors.ink, shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AppColors.line), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(SkipText.title(skipped.size), color = AppColors.ink, fontWeight = FontWeight.ExtraBold,
                 style = MaterialTheme.typography.titleMedium)
            Text(SkipText.detail(skipped), color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            if (nextTitle != null) {
                PrimaryButton("Saltear", onClick = onSkip)
                Text("Seguís con $nextTitle", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            SecondaryButton(SkipText.again(skipped.size), onClick = onAgain)
        }
    }
}

/** Mientras releés: cuántos quedan, y dejar de releer. */
@Composable
fun RereadingNote(color: androidx.compose.ui.graphics.Color = AppColors.ink2) {
    val left = RereadPlan.keys.size
    if (left == 0) return
    Row {
        TextButton(onClick = { RereadPlan.clear() }) {
            Text((if (left == 1) "Te queda 1 para volver a leer" else "Te quedan $left para volver a leer") + " · Saltear",
                 color = color, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** El mismo aviso en una ventana (al pasar al siguiente en Marvel Comics y al tocar "Ya lo terminé"). */
@Composable
fun SkipDialog(skipped: List<SkippedIssue>, nextTitle: String?, onSkip: () -> Unit, onAgain: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(SkipText.title(skipped.size)) },
        text = { Text(SkipText.detail(skipped) + (nextTitle?.let { "\n\nSi los salteás, seguís con $it." } ?: "")) },
        confirmButton = { TextButton(onClick = onAgain) { Text(SkipText.again(skipped.size)) } },
        dismissButton = { TextButton(onClick = onSkip) { Text("Saltear") } },
    )
}
