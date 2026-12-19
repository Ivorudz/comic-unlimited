package com.comicunlimited.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

// Une un archivo de tu Biblioteca con su ficha de Comic Vine (como ComicVineMatch.swift en el iPhone).
// 1) Lee el nombre del archivo: "Avengers 500 (2004) (digital).cbr" → serie "Avengers", número 500, año 2004.
// 2) Busca la serie en Comic Vine y, dentro de ella, ese número. Si no lo encuentra, se elige a mano.

/** Lo que se puede sacar del nombre de un archivo. */
class FileNameInfo(raw: String) {
    var series: String
    val number: String?
    var year: Int?

    init {
        var s = raw.replace('_', ' ')
        year = Regex("\\((19|20)\\d{2}\\)").find(s)?.value?.trim('(', ')')?.toIntOrNull()
        s = s.replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), " ")
        val tokens = s.split(' ').filter { it.isNotEmpty() }
        val isNumber = { t: String -> t.trim('#').matches(Regex("^\\d+(\\.\\d+)?$")) }
        val index = tokens.indexOfLast(isNumber)
        if (index > 0) {
            number = cleanNumber(tokens[index])
            series = cleanSeries(tokens.subList(0, index).joinToString(" "))
        } else {
            number = null
            series = cleanSeries(tokens.joinToString(" "))
        }
    }

    /** "#001" → "1", "000" → "0", "0.5" → "0.5" */
    private fun cleanNumber(token: String): String {
        val parts = token.trim('#').split('.', limit = 2)
        val whole = parts[0].trimStart('0').ifEmpty { "0" }
        return if (parts.size > 1) "$whole.${parts[1]}" else whole
    }

    private fun cleanSeries(text: String) = text.trim(' ', '-', '#', ':', ',', '.')
}

object ComicVineMatcher {
    /** Busca sola la ficha del archivo. Devuelve null si no está segura. */
    suspend fun find(info: FileNameInfo): Pair<CVVolume, CVIssue>? {
        findExact(info)?.let { return it }
        // "34 Fantastic Four 519": el primer número suele ser el orden del paquete. Prueba sin él.
        val words = info.series.split(' ')
        if (words.size > 1 && words[0].all { it.isDigit() }) {
            info.series = words.drop(1).joinToString(" ").trim(' ', '-', '#', ':', ',', '.')
            return findExact(info)
        }
        return null
    }

    private suspend fun findExact(info: FileNameInfo): Pair<CVVolume, CVIssue>? {
        val number = info.number ?: return null
        if (info.series.isBlank()) return null
        val target = normalize(info.series)
        fun score(v: CVVolume): Double {
            var s = 0.0
            val name = normalize(v.name ?: "")
            if (name == target) s += 10 else if (name.contains(target) || target.contains(name)) s += 4
            val year = info.year
            val start = v.startYear?.toIntOrNull()
            if (year != null && start != null) {
                if (start == year) s += 6 else if (start < year && year - start <= 15) s += 2 else if (start > year) s -= 3
            }
            val n = number.toDoubleOrNull()
            if (n != null && v.countOfIssues != null && n > v.countOfIssues) s -= 2
            return s
        }
        val candidates = ComicVine.searchSeries(info.series).map { it to score(it) }.filter { it.second > 3 }
            .sortedByDescending { it.second }.take(3)
        for ((series, _) in candidates) {
            val issue = ComicVine.findIssue(series.id, number) ?: continue
            // Si sabemos el año, el número tiene que ser de esa época (no una serie vieja con el mismo nombre).
            val issueYear = issue.coverDate?.take(4)?.toIntOrNull()
            if (info.year != null && issueYear != null && abs(issueYear - info.year!!) > 2) continue
            return series to issue
        }
        return null
    }

    fun normalize(s: String) = CVText.normalize(s).replace("the ", "").trim()

    /** Después de importar: busca la ficha de cada archivo nuevo. Si ya tenías ese número, saca el repetido. */
    suspend fun linkImported(result: ImportResult): ImportResult {
        val duplicates = result.duplicates.toMutableList()
        val added = result.added.toMutableList()
        for ((id, packYear) in result.addedIDs) {
            val comic = Library.comic(id) ?: continue
            val info = FileNameInfo(comic.title)
            if (info.year == null) info.year = packYear
            val found = runCatching { find(info) }.getOrNull() ?: continue
            if (Library.owner(found.second.id, except = id) != null) {
                Library.delete(id)
                added.remove(comic.title)
                duplicates += comic.title
            } else {
                Library.link(id, found.first, found.second, reviewed = false)
            }
        }
        return result.copy(added = added, duplicates = duplicates)
    }
}

// MARK: - Elegir la ficha a mano

@Composable
fun LinkPickerScreen(comicID: String) {
    val comic = Library.comic(comicID)
    var query by rememberSaveable { mutableStateOf(comic?.let { FileNameInfo(it.title).series } ?: "") }
    var results by remember { mutableStateOf<List<CVVolume>?>(null) }
    var picked by remember { mutableStateOf<CVVolume?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        scope.launch {
            loading = true; error = null
            try { results = ComicVine.searchSeries(q) } catch (e: Exception) { error = CVText.message(e) }
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (results == null && query.isNotBlank() && Settings.hasComicVine) search() }

    if (comic == null) { Page("Ficha de Comic Vine") {}; return }
    picked?.let { series ->
        PickIssue(comic, series, onBack = { picked = null })
        return
    }
    Page("Ficha de Comic Vine") {
        if (!Settings.hasComicVine) { item { NoKeyNotice() }; return@Page }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchField(query, "Nombre de la serie", { query = it }, ::search, Modifier.padding(top = 4.dp))
                Text("Archivo: ${comic.title}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        when {
            loading -> item { LoadingRow("Buscando…") }
            error != null -> item { ErrorNotice(error!!) { search() } }
            results != null -> {
                item { SectionTitle("Elegí la serie") }
                if (results!!.isEmpty()) item { Text("No encontré series con ese nombre.", color = AppColors.ink2) }
                items(results!!, key = { it.id }) { s -> SeriesRow(s) { picked = s } }
            }
        }
        if (comic.cvIssueID != null) item {
            SecondaryButton("Quitar la unión con Comic Vine", modifier = Modifier.padding(top = 20.dp)) {
                Library.unlink(comic.id)
                Nav.pop()
            }
        }
    }
}

/** Lista de números de una serie para elegir cuál es el archivo. */
@Composable
private fun PickIssue(comic: LocalComic, series: CVVolume, onBack: () -> Unit) {
    var number by rememberSaveable { mutableStateOf(FileNameInfo(comic.title).number ?: "") }
    val issues = remember(series.id) { mutableStateListOf<CVIssue>() }
    var total by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var repeated by remember { mutableStateOf<Pair<CVIssue, LocalComic>?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun load(more: Boolean) {
        try {
            val (page, t) = ComicVine.issuesOfSeries(series.id, if (more) issues.size else 0)
            if (!more) issues.clear()
            issues += page
            total = t
        } catch (e: Exception) { error = CVText.message(e) }
        loading = false
    }
    LaunchedEffect(series.id) { load(false) }
    androidx.activity.compose.BackHandler(onBack = onBack)

    val n = number.trim(' ', '#')
    val filtered = if (n.isEmpty()) issues.toList() else issues.filter { (it.issueNumber ?: "") == n || (it.issueNumber ?: "").startsWith(n) }

    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth()) {
        BackBar(series.name ?: "Serie", onBack)
        androidx.compose.foundation.lazy.LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp)) {
            item {
                SearchField(number, "Número (por ejemplo 500)", { number = it })
                Text("Escribí el número para encontrarlo más rápido.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            when {
                loading -> item { LoadingRow("Cargando…") }
                error != null -> item { Text(error!!, color = AppColors.ink2) }
                else -> {
                    item { SectionTitle("Elegí el número") }
                    items(filtered, key = { it.id }) { issue ->
                        IssueRow(issue) {
                            val other = Library.owner(issue.id, except = comic.id)
                            if (other != null) repeated = issue to other
                            else {
                                Library.link(comic.id, series, issue, reviewed = true)
                                Nav.pop()
                            }
                        }
                    }
                    if (issues.size < total) item {
                        SecondaryButton("Cargar más números", modifier = Modifier.padding(vertical = 12.dp)) { scope.launch { load(true) } }
                    }
                }
            }
        }
    }
    repeated?.let { (_, other) ->
        AlertDialog(
            onDismissRequest = { repeated = null },
            title = { Text("Ya tenés este cómic") },
            text = { Text("Está en \"${other.displayTitle}\". No puede haber dos archivos del mismo cómic.") },
            confirmButton = { TextButton(onClick = { Library.delete(comic.id); repeated = null; Nav.pop() }) { Text("Borrar este archivo repetido") } },
            dismissButton = { TextButton(onClick = { repeated = null }) { Text("Cancelar") } },
        )
    }
}

// MARK: - Revisar las fichas que eligió la app

@Composable
fun ReviewLinksScreen() {
    val pending = Library.comics.filter { it.needsReview }
    Page("Revisar fichas") {
        item {
            Text("Estas fichas las eligió la app sola. Mirá si la portada de Comic Vine coincide con la tuya.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
        }
        if (pending.isEmpty()) item { Text("¡Listo! No queda ninguna para revisar.", color = AppColors.ink, modifier = Modifier.padding(vertical = 20.dp)) }
        else item { SecondaryButton("Todas están bien") { pending.forEach { Library.markReviewed(it.id) } } }
        items(pending, key = { it.id }) { c ->
            Card(Modifier.padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        LocalCover(c, Modifier.fillMaxWidth(), showProgress = false)
                        Text("Tu archivo", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        RemoteCover(c.cvCoverURL, Modifier.fillMaxWidth())
                        Text("Comic Vine", color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text(c.cvTitle ?: c.displayTitle, color = AppColors.ink, fontWeight = FontWeight.Bold)
                Text("Archivo: ${c.title}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Es correcta", modifier = Modifier.weight(1f)) { Library.markReviewed(c.id) }
                    SecondaryButton("Cambiar", modifier = Modifier.weight(1f)) { Nav.push(Route.LinkPicker(c.id)) }
                }
            }
        }
    }
}
