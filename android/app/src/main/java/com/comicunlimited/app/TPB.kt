package com.comicunlimited.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

// TPB (tomos recopilatorios), como TPB.swift del iPhone: un solo archivo que trae varios números.
// Cada TPB guarda qué números trae (por su código de Comic Vine). Así, en arcos, series, listas y rutas,
// esos números cuentan como tuyos ("En TPB") aunque no tengas los sueltos.
// Para proponer los números, la app lee el texto "Collects Avengers #500-503…" de la ficha de Comic Vine del TPB.

/** Un número que viene dentro de un TPB. `startPage` = página del TPB donde empieza (la marcás desde el lector). */
data class ContainedIssue(val cvID: Int, val title: String, val coverDate: String?, val cover: String?, val startPage: Int? = null) {
    fun toJson() = JSONObject().apply {
        put("cvID", cvID); put("title", title)
        coverDate?.let { put("coverDate", it) }; cover?.let { put("cover", it) }; startPage?.let { put("startPage", it) }
    }

    companion object {
        fun fromJson(o: JSONObject): ContainedIssue? {
            val id = o.optInt("cvID", -1).takeIf { it > 0 } ?: return null
            return ContainedIssue(id, o.optString("title"), o.optString("coverDate").ifBlank { null },
                                  o.optString("cover").ifBlank { null }, if (o.has("startPage")) o.optInt("startPage") else null)
        }
    }
}

/** Un número que es tuyo: suelto o dentro de un TPB. */
fun Library.owns(cvID: Int) = byIssue(cvID) != null || collectedIssues.containsKey(cvID)

/** Abre un número tuyo: el suelto, o el TPB que lo trae (en la página donde empieza, si la marcaste). */
fun Nav.readIssue(cvID: Int): Boolean {
    Library.byIssue(cvID)?.let { read(it); return true }
    val tpb = Library.collectedIssues[cvID] ?: return false
    tpb.contents?.firstOrNull { it.cvID == cvID }?.startPage?.let { Library.setPage(tpb.id, it) }
    read(Library.comic(tpb.id) ?: tpb)
    return true
}

// MARK: - Leer "Collects …"

object TPBParser {
    data class Group(val series: String, val year: Int?, val numbers: List<String>)

    /** "Collects Avengers #500-503 and Avengers Finale #1." → [Avengers: 500…503, Avengers Finale: 1] */
    fun parse(text: String): List<Group> {
        val start = Regex("(?i)\\b(collect(s|ing|ed)?|reprint(s|ing)?)\\b[:\\s]*").find(text) ?: return emptyList()
        var body = text.substring(start.range.last + 1).take(400)
        body = body.replace(Regex("(?i)\\b(vol|no)\\.\\s*"), "$1 ")
        Regex("\\.\\s+(?=[A-Z])|\\.$|\\n").find(body)?.let { body = body.substring(0, it.range.first) }
        val groups = mutableListOf<Group>()
        for (m in Regex("([A-Za-z0-9][^#]*?)\\s*#\\s*([0-9][0-9.,\\-–&\\s#and]*)").findAll(body)) {
            var series = m.groupValues[1].trim()
            series = series.replace(Regex("^(?i:(and|&|,|;|plus|issues?|material from)\\s+)+"), "")
            var year: Int? = null
            Regex("\\((\\d{4})\\)").find(series)?.let { y ->
                year = y.groupValues[1].toIntOrNull()
                series = series.removeRange(y.range)
            }
            series = series.replace(Regex("(?i)\\bvol\\s*\\d+\\b"), "").trim(' ', ',', ';', '&', '-')
            val numbers = parseNumbers(m.groupValues[2])
            if (series.isNotEmpty() && numbers.isNotEmpty()) groups += Group(series, year, numbers)
        }
        return groups
    }

    /** "500-503, 505 & 507" → ["500", "501", "502", "503", "505", "507"] */
    fun parseNumbers(text: String): List<String> {
        val tokens = text.replace(Regex("\\band\\b"), " ").split(',', '&', '#', ' ', '\t')
        val numbers = mutableListOf<String>()
        for (token in tokens) {
            if (token.isEmpty()) continue
            val parts = token.split('-', '–')
            val a = parts.getOrNull(0)?.toIntOrNull()
            val b = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size == 2 && a != null && b != null && b >= a && b - a <= 60) numbers += (a..b).map { it.toString() }
            else if (Regex("^\\d+(\\.\\d+)?$").matches(token)) numbers += token
        }
        return numbers
    }

    fun clean(number: String?): String {
        val n = (number ?: "").trim(' ', '#')
        val trimmed = n.trimStart('0')
        return if (trimmed.isEmpty() || trimmed.startsWith(".")) "0$trimmed" else trimmed
    }

    /** ["500","501","502","503"] → "500-503" */
    fun range(numbers: List<String>): String {
        val ints = numbers.mapNotNull { it.toIntOrNull() }
        if (ints.size == numbers.size && ints.size > 1 && ints == (ints.first()..ints.last()).toList()) return "${numbers.first()}-${numbers.last()}"
        return numbers.joinToString(", ")
    }
}

// MARK: - Botón en las fichas

/** "¿Es un TPB? Elegí qué números trae" / "TPB: trae N números · Editar". */
@Composable
fun TPBContentsButton(comic: LocalComic) {
    AccentLink(if (comic.isCollection) "TPB: trae ${comic.contents?.size ?: 0} números · Editar" else "¿Es un TPB? Elegí qué números trae",
               Icons.AutoMirrored.Filled.LibraryBooks) { Nav.push(Route.TPBEditor(comic.id)) }
}

/** Un número que no tenés suelto pero sí dentro de un TPB: "En TPB: …". */
@Composable
fun InTPBLabel(tpb: LocalComic) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.LibraryBooks, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(13.dp))
        Text(" En TPB: ${tpb.displayTitle}", color = AppColors.accent, fontWeight = FontWeight.SemiBold,
             style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// MARK: - Elegir qué números trae

private data class Candidate(val cvID: Int, val series: String, val number: String?, val coverDate: String?, val cover: String?) {
    val title get() = CVText.issueTitle(series, number)
}

@Composable
fun TPBEditorScreen(comicID: String) {
    val comic = Library.comic(comicID)
    val candidates = remember(comicID) { mutableStateListOf<Candidate>() }
    val selected = remember(comicID) { mutableStateListOf<Int>() }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var manualSeries by remember { mutableStateOf("") }
    var manualNumbers by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var tpbYear by remember { mutableStateOf<Int?>(null) }
    var loaded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun add(list: List<Candidate>, select: Boolean) {
        val known = candidates.map { it.cvID }.toSet()
        candidates += list.filter { it.cvID !in known }
        if (select) list.forEach { if (it.cvID !in selected) selected += it.cvID }
    }

    /** Busca la serie en Comic Vine (la de la época del TPB) y sus números. */
    suspend fun resolve(group: TPBParser.Group): List<Candidate> {
        val results = ComicVine.searchSeriesWide(group.series)
        val target = ComicVineMatcher.normalize(group.series)
        val year = group.year ?: tpbYear
        val named = results.filter { ComicVineMatcher.normalize(it.name ?: "") == target }
        val pool = named.ifEmpty { results }
        val series = pool.minByOrNull { v ->
            val start = v.startYear?.toIntOrNull()
            when {
                year == null || start == null -> 500
                group.year != null -> kotlin.math.abs(start - year)
                start <= year -> year - start
                else -> 100 + (start - year)
            }
        } ?: return emptyList()
        val issues = mutableListOf<CVIssue>()
        if (group.numbers.size <= 6) {
            for (number in group.numbers) ComicVine.findIssue(series.id, number)?.let { issues += it }
        } else {
            val wanted = group.numbers.toSet()
            var offset = 0
            while (offset < 300) {
                val (page, total) = ComicVine.issuesOfSeries(series.id, offset, ascending = true)
                issues += page.filter { TPBParser.clean(it.issueNumber) in wanted }
                offset += page.size
                if (page.isEmpty() || offset >= total || issues.map { TPBParser.clean(it.issueNumber) }.toSet() == wanted) break
            }
        }
        return issues.map { Candidate(it.id, series.name ?: group.series, it.issueNumber, it.coverDate, it.image?.small) }
            .sortedBy { TPBParser.clean(it.number).toDoubleOrNull() ?: 0.0 }
    }

    LaunchedEffect(comicID) {
        if (loaded || comic == null) return@LaunchedEffect
        loaded = true
        add(comic.contents.orEmpty().map { Candidate(it.cvID, it.title, null, it.coverDate, it.cover) }, select = true)
        if (!Settings.hasComicVine) {
            status = "Cargá tu clave de Comic Vine (en Perfil → Cuentas) para que la app te proponga los números."
            return@LaunchedEffect
        }
        val tpbID = comic.cvIssueID
        if (tpbID == null) {
            status = "Este archivo no tiene ficha de Comic Vine: agregá los números a mano (abajo)."
            return@LaunchedEffect
        }
        loading = true
        try {
            val detail = ComicVine.issue(tpbID)
            tpbYear = detail.coverDate?.take(4)?.toIntOrNull()
            val text = listOfNotNull(detail.deck, CVText.plain(detail.description)).joinToString("\n")
            val groups = TPBParser.parse(text)
            // Candidatos: los números de los arcos del TPB.
            val arcIssueIDs = mutableListOf<Int>()
            for (arc in detail.storyArcCredits.take(3)) {
                runCatching { ComicVine.storyArc(arc.id) }.getOrNull()?.let { full -> arcIssueIDs += full.issues.map { it.id } }
                ReadingOrderStore.order(arc.id)?.items?.mapNotNull { it.cvID }?.let { arcIssueIDs += it }
            }
            val seen = hashSetOf(tpbID)
            val ids = arcIssueIDs.filter { seen.add(it) }.take(200)
            val found = if (ids.isEmpty()) emptyList() else runCatching { ComicVine.issues(ids) }.getOrDefault(emptyList())
            val fromArcs = found.map { Candidate(it.id, it.volume?.name ?: "Serie", it.issueNumber, it.coverDate, it.image?.small) }
                .sortedWith(compareBy({ it.coverDate ?: "9999" }, { it.title }))
            // Los que dice "Collects …" quedan marcados.
            val pending = mutableListOf<TPBParser.Group>()
            val marked = mutableListOf<Candidate>()
            for (group in groups) {
                val target = ComicVineMatcher.normalize(group.series)
                val hits = fromArcs.filter { ComicVineMatcher.normalize(it.series) == target && TPBParser.clean(it.number) in group.numbers }
                marked += hits
                val foundNumbers = hits.map { TPBParser.clean(it.number) }.toSet()
                val missing = group.numbers.filter { it !in foundNumbers }
                if (missing.isNotEmpty()) pending += group.copy(numbers = missing)
            }
            add(fromArcs, select = false)
            add(marked, select = true)
            for (group in pending.take(4)) add(resolve(group), select = true)
            status = if (groups.isEmpty()) {
                if (fromArcs.isEmpty()) "Comic Vine no dice qué números trae. Agregalos a mano (abajo)."
                else "Comic Vine no dice qué números trae. Marcá los que correspondan, o agregalos a mano."
            } else "Comic Vine dice que trae: " + groups.joinToString(", ") { "${it.series} #${TPBParser.range(it.numbers)}" } + ". Revisá que esté bien."
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            status = CVText.message(e)
        } finally {
            loading = false
        }
    }

    Page(comic?.displayTitle ?: "TPB") {
        if (comic == null) return@Page
        item {
            Text("Marcá los números que vienen dentro de este tomo. Después van a aparecer a color en los arcos, las series, las listas y las rutas, con la marca \"En TPB\".",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
        }
        status?.let { text -> item { Text(text, color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp)) } }
        if (loading) item { LoadingRow("Buscando en Comic Vine…") }
        if (candidates.isNotEmpty()) {
            item { SectionTitle("Números (${selected.size} marcados)") }
            items(candidates.toList(), key = { it.cvID }) { c ->
                val on = c.cvID in selected
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { if (on) selected.remove(c.cvID) else selected += c.cvID }.padding(vertical = 8.dp)) {
                    Icon(if (on) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, contentDescription = null,
                         tint = if (on) AppColors.accent else AppColors.ink2)
                    Spacer(Modifier.width(10.dp))
                    RemoteCover(c.cover, Modifier.width(34.dp))
                    Column(Modifier.padding(start = 10.dp).weight(1f)) {
                        Text(c.title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        CVText.monthYear(c.coverDate)?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Divider(color = AppColors.line)
            }
        }
        item { SectionTitle("Agregar a mano") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(manualSeries, { manualSeries = it }, singleLine = true, placeholder = { Text("Serie (por ejemplo Avengers)") },
                                  colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(manualNumbers, { manualNumbers = it }, singleLine = true, placeholder = { Text("Números (por ejemplo 500-503, 505)") },
                                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                  colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                SecondaryButton(if (adding) "Buscando…" else "Agregar estos números", modifier = Modifier.fillMaxWidth()) {
                    val numbers = TPBParser.parseNumbers(manualNumbers)
                    if (adding || manualSeries.isBlank() || numbers.isEmpty()) return@SecondaryButton
                    if (!Settings.hasComicVine) { status = "Cargá tu clave de Comic Vine (en Perfil → Cuentas) para buscar los números."; return@SecondaryButton }
                    adding = true
                    scope.launch {
                        try {
                            val group = TPBParser.Group(manualSeries.trim(), null, numbers)
                            val found = resolve(group)
                            if (found.isEmpty()) status = "No encontré ${group.series} con esos números en Comic Vine."
                            else {
                                add(found, select = true)
                                manualNumbers = ""
                                status = "Agregados ${found.size} números de ${found.first().series}."
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            status = CVText.message(e)
                        } finally {
                            adding = false
                        }
                    }
                }
            }
        }
        item {
            Box(Modifier.padding(top = 20.dp)) {
                PrimaryButton("Guardar", enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    val old = comic.contents.orEmpty().associateBy { it.cvID }
                    Library.setContents(comicID, candidates.filter { it.cvID in selected }.map {
                        ContainedIssue(it.cvID, it.title, it.coverDate, it.cover, old[it.cvID]?.startPage)
                    })
                    Nav.pop()
                }
            }
        }
        if (comic.isCollection) item {
            TextButton(onClick = { Library.setContents(comicID, emptyList()); Nav.pop() }, modifier = Modifier.padding(top = 6.dp)) {
                Text("No es un TPB (quitar todos)", color = AppColors.danger)
            }
        }
    }
}
