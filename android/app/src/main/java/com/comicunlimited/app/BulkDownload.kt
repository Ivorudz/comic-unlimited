package com.comicunlimited.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import kotlin.math.abs

// "Descargar los que faltan" (como BulkDownload.swift): en un arco o en una de Mis listas, busca cada número
// que no tenés en tus catálogos (fuentes JSON) y los baja uno tras otro a la Biblioteca.
// Solo une por serie + número (y año, para no confundir series con el mismo nombre de otra época).
// Tu página WordPress no entra acá: sus publicaciones hay que abrirlas una por una.

/** Un número que te falta. [year] = año de tapa (si se sabe). */
data class WantedIssue(val id: String, val title: String, val series: String, val number: String?, val year: Int?) {
    companion object {
        fun of(cvID: Int?, series: String, number: String?, date: String?) = WantedIssue(
            id = cvID?.let { "cv:$it" } ?: "$series#${number ?: ""}",
            title = CVText.issueTitle(series, number),
            series = series, number = number,
            year = date?.take(4)?.toIntOrNull(),
        )
    }
}

object BulkFinder {
    class Found(val wanted: WantedIssue, val comic: SourceComic, val sourceName: String)

    private class Candidate(val comic: SourceComic, val sourceName: String, val issueYear: Int?, val volumeYear: Int?)

    /** Serie "limpia" para comparar: sin mayúsculas, tildes, "The", signos ni el año entre paréntesis. */
    fun cleanSeries(raw: String): Pair<String, Int?> {
        var text = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val yearMatch = Regex("\\((\\d{4})\\)").find(text)
        val year = yearMatch?.groupValues?.get(1)?.toIntOrNull()
        if (yearMatch != null) text = text.removeRange(yearMatch.range)
        text = text.replace("&", " and ")
        val kept = text.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
        val words = kept.split(' ').filter { it.isNotEmpty() }.toMutableList()
        if (words.firstOrNull() == "the") words.removeAt(0)
        // "Vol. 3" / "v3" al final: se saca (el año decide la época).
        words.lastOrNull()?.let { if (it.length > 1 && it[0] == 'v' && it.drop(1).toIntOrNull() != null) words.removeAt(words.lastIndex) }
        if (words.size >= 2 && words[words.size - 2] == "vol" && words.last().toIntOrNull() != null) {
            words.removeAt(words.lastIndex); words.removeAt(words.lastIndex)
        }
        return words.joinToString(" ") to year
    }

    /** Número "limpio": sin "#" ni ceros adelante ("007" → "7", "0" queda "0"). */
    fun cleanNumber(n: String?): String {
        val t = n?.trim(' ', '#')?.takeIf { it.isNotEmpty() } ?: return ""
        val trimmed = t.dropWhile { it == '0' }
        return if (trimmed.isEmpty() || trimmed.startsWith(".")) "0$trimmed" else trimmed.lowercase()
    }

    /** Para cada número que falta, el cómic de tus catálogos que le corresponde (si hay). */
    fun find(wanted: List<WantedIssue>, sources: List<SavedSource>): Pair<List<Found>, List<WantedIssue>> {
        val index = HashMap<String, MutableList<Candidate>>()
        for (source in sources) {
            for (comic in source.manifest.comics) {
                if (!comic.download.lowercase().startsWith("https://")) continue
                var series = comic.series
                var number = comic.number
                var issueYear = comic.year?.take(4)?.toIntOrNull()
                if (series == null || number == null) {
                    // Sin serie o número: se leen del título, como el nombre de un archivo.
                    val info = FileNameInfo(comic.title)
                    series = series ?: info.series
                    number = number ?: info.number
                    issueYear = issueYear ?: info.year
                }
                if (series.isNullOrBlank() || number == null) continue
                val (name, volumeYear) = cleanSeries(series)
                if (name.isEmpty()) continue
                index.getOrPut("$name#${cleanNumber(number)}") { mutableListOf() } +=
                    Candidate(comic, source.manifest.name, issueYear, volumeYear)
            }
        }
        val found = mutableListOf<Found>()
        val missing = mutableListOf<WantedIssue>()
        for (item in wanted) {
            val (name, volumeYear) = cleanSeries(item.series)
            val pick = index["$name#${cleanNumber(item.number)}"]?.let { choose(it, item.year ?: volumeYear) }
            if (pick == null) missing += item else found += Found(item, pick.comic, pick.sourceName)
        }
        return found to missing
    }

    /** Entre los de la misma serie y número, el de la misma época. Si no se puede saber, ninguno
     *  (mejor no bajar nada que bajar el de otra serie con el mismo nombre). */
    private fun choose(candidates: List<Candidate>, year: Int?): Candidate? {
        if (year == null) return candidates.singleOrNull()
        // 1) Año del número a 1 año o menos.
        candidates.filter { it.issueYear != null && abs(it.issueYear - year) <= 1 }
            .minByOrNull { abs(it.issueYear!! - year) }?.let { return it }
        // 2) Serie que empezó antes (o el mismo año): la más nueva de esas.
        candidates.filter { it.issueYear == null && it.volumeYear != null && it.volumeYear <= year + 1 }
            .maxByOrNull { it.volumeYear!! }?.let { return it }
        // 3) Sin años en ningún lado y uno solo: ese.
        return candidates.singleOrNull()?.takeIf { it.issueYear == null && it.volumeYear == null }
    }
}

/** "Descargar los que faltan (N)". Solo aparece si te falta alguno y tenés catálogos. */
@Composable
fun MissingDownloadButton(name: String, wanted: List<WantedIssue>) {
    SourceStore.load()
    if (wanted.isEmpty() || SourceStore.sources.isEmpty()) return
    SecondaryButton("Descargar los que faltan (${wanted.size})", Icons.Filled.Download) {
        Nav.push(Route.MissingDownload(name, wanted))
    }
}

@Composable
fun MissingDownloadScreen(name: String, wanted: List<WantedIssue>) {
    SourceStore.load()
    var result by remember { mutableStateOf<Pair<List<BulkFinder.Found>, List<WantedIssue>>?>(null) }
    LaunchedEffect(wanted) {
        val sources = SourceStore.sources.toList()
        result = withContext(Dispatchers.Default) { BulkFinder.find(wanted, sources) }
    }
    Page("Descargar los que faltan") {
        val (found, missing) = result ?: run { item { LoadingRow("Buscando en tus catálogos…") }; return@Page }
        val pending = found.filter {
            val key = it.comic.download
            key !in SourceStore.downloaded && !SourceStore.progress.containsKey(key) && key !in SourceStore.queued
        }
        val busy = found.any { SourceStore.progress.containsKey(it.comic.download) || it.comic.download in SourceStore.queued }
        item {
            Column(Modifier.padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(name, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("Te faltan ${wanted.size}. En tus catálogos encontré ${found.size}.", color = AppColors.ink2)
                if (pending.isNotEmpty()) {
                    PrimaryButton(if (pending.size == 1) "Descargar 1" else "Descargar los ${pending.size}") {
                        SourceStore.downloadAll(pending.map { it.comic })
                    }
                }
                if (busy) TextButton(onClick = { SourceStore.cancelQueue() }) {
                    Text("Cancelar los que esperan", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
                Text("Se bajan de a uno y van a la Biblioteca. Podés salir de esta pantalla: siguen bajando mientras la app esté abierta.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (found.isNotEmpty()) {
            item { SectionTitle("Encontrados (${found.size})") }
            found.forEach { f ->
                item(key = "f-" + f.wanted.id) {
                    Column {
                        Text("${f.wanted.title} · de \"${f.sourceName}\"", color = AppColors.ink2, fontWeight = FontWeight.SemiBold,
                             style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                        SourceComicRow(f.comic)
                    }
                }
            }
        }
        if (missing.isNotEmpty()) {
            item { SectionTitle("No están en tus catálogos (${missing.size})") }
            missing.forEach { m ->
                item(key = "m-" + m.id) {
                    Text(m.title, color = AppColors.ink2, modifier = Modifier.padding(vertical = 6.dp))
                }
            }
            item {
                Text("Para estos, abrí la ficha de cada uno → Descargar: ahí también se busca en tu página WordPress y podés probar con otras palabras.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}
