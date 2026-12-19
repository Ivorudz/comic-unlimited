package com.comicunlimited.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import java.time.temporal.ChronoUnit

// Próximos (en Comunidad): qué cómics salen, día por día. Como UpcomingView.swift en el iPhone.
// Semanas que vienen: Metron primero. Semanas pasadas: Comic Vine primero (Comic Vine no tiene lo que no salió).

enum class Period(val label: String) { WEEK("Por semana"), MONTH("Por mes") }

object UpcomingModel {
    sealed interface State {
        data object Loading : State
        data class Loaded(val issues: List<Release>, val source: String) : State
        data class Failed(val message: String, val badLogin: Boolean) : State
    }

    var period by mutableStateOf(Period.WEEK)
    var weekIndex by mutableStateOf(0)
    var monthIndex by mutableStateOf(0)
    var publisherFilter by mutableStateOf("Todas")
    var state by mutableStateOf<State>(State.Loading)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    private val cache = HashMap<String, State.Loaded>()
    private var cacheVersion = -1

    val index get() = if (period == Period.WEEK) weekIndex else monthIndex
    val canGoBack get() = index > (if (period == Period.WEEK) -2 else -2)
    val canGoForward get() = index < (if (period == Period.WEEK) 7 else 3)
    fun step(delta: Int) { if (period == Period.WEEK) weekIndex += delta else monthIndex += delta }

    val loadKey get() = "${Settings.accountsVersion}|$period|$index|$publisherFilter"

    /** Primer y último día. La semana empieza hoy; el mes, el día 1. */
    val range: Pair<LocalDate, LocalDate>
        get() {
            val today = LocalDate.now()
            return if (period == Period.WEEK) {
                val start = today.plusDays(7L * weekIndex)
                start to start.plusDays(6)
            } else {
                val start = today.withDayOfMonth(1).plusMonths(monthIndex.toLong())
                start to start.plusMonths(1).minusDays(1)
            }
        }

    suspend fun load(force: Boolean = false) {
        if (!Settings.hasMetron && !Settings.hasComicVine) return
        if (cacheVersion != Settings.accountsVersion) { cache.clear(); cacheVersion = Settings.accountsVersion }
        val key = loadKey
        loadingMore = false
        if (!force) cache[key]?.let { state = it; return }
        state = State.Loading
        val (from, to) = range
        val isPast = index < 0
        val maxPages = if (period == Period.MONTH) 20 else 6
        val order = (if (isPast) listOf("Comic Vine", "Metron") else listOf("Metron", "Comic Vine"))
            .filter { if (it == "Metron") Settings.hasMetron else Settings.hasComicVine }
        val problems = mutableListOf<String>()
        var badLogin = false
        for (source in order) {
            try {
                val show: suspend (List<Release>) -> Unit = { partial ->
                    if (key == loadKey && partial.isNotEmpty()) { state = State.Loaded(sorted(partial), source); loadingMore = true }
                }
                val issues = if (source == "Metron") {
                    val publisher = Metron.publishers.firstOrNull { it.first == publisherFilter }
                    Metron.releases(from, to, publisher?.second, maxPages, show).map { r -> publisher?.let { r.copy(publisher = it.first) } ?: r }
                } else {
                    // Con Comic Vine no se muestra nada hasta saber la editorial: así no se cuelan mangas.
                    val list = ComicVine.releases(from, to)
                    val publishers = ComicVine.publishers(list.mapNotNull { it.volumeID })
                    ComicPublishers.onlyComics(list.map { r -> r.copy(publisher = r.volumeID?.let { publishers[it] }) })
                }
                if (source == "Comic Vine" && !isPast && issues.isEmpty() && problems.isNotEmpty()) {
                    problems += "Comic Vine solo tiene cómics que ya salieron, así que no puede mostrar los próximos. Tocá la flecha ← para ver lo que ya salió."
                    break
                }
                val loaded = State.Loaded(sorted(issues), source)
                cache[key] = loaded
                if (key == loadKey) { state = loaded; loadingMore = false }
                return
            } catch (e: Exception) {
                if ((e as? MetronException)?.badLogin == true || (e as? CVException)?.invalidKey == true) badLogin = true
                problems += CVText.message(e)
            }
        }
        if (key == loadKey) { state = State.Failed(problems.joinToString("\n\n"), badLogin); loadingMore = false }
    }

    private fun sorted(list: List<Release>) = list.sortedWith(compareBy({ it.date }, { it.title }))
}

@Composable
fun UpcomingScreen() {
    val m = UpcomingModel
    var query by rememberSaveable { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(m.loadKey) { m.load() }

    Page("Próximos") {
        if (!Settings.hasMetron && !Settings.hasComicVine) {
            item {
                Card {
                    Text("Para ver qué cómics salen, la app necesita una cuenta de Metron o una clave de Comic Vine. Con una alcanza.",
                         color = AppColors.ink)
                    AccountsLink()
                }
            }
            return@Page
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Cómics que salen en comiquerías de Estados Unidos, día por día.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodyMedium)
                ChoiceChips(Period.entries, m.period, { it.label }) { m.period = it }
                PeriodPicker()
                if (Settings.hasMetron) PublisherChips(listOf("Todas") + Metron.publishers.map { it.first })
            }
        }
        when (val st = m.state) {
            is UpcomingModel.State.Loading -> item { LoadingRow("Buscando lanzamientos…") }
            is UpcomingModel.State.Failed -> item {
                Card(Modifier.padding(top = 16.dp)) {
                    Text(st.message, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                    PrimaryButton("Probar de nuevo") { scope.launch { m.load(force = true) } }
                    if (st.badLogin) SecondaryButton("Revisar cuentas") { Nav.push(Route.Accounts) }
                }
            }
            is UpcomingModel.State.Loaded -> {
                val filterHere = st.source == "Comic Vine"
                val counts = st.issues.mapNotNull { it.publisher }.groupingBy { it }.eachCount()
                val top = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(6).map { it.key }
                val q = CVText.normalize(query)
                val filtered = st.issues.filter { r ->
                    (!filterHere || m.publisherFilter == "Todas" || r.publisher == m.publisherFilter) &&
                        (q.isEmpty() || CVText.normalize("${r.title} ${r.issueName ?: ""} ${r.publisher ?: ""}").contains(q))
                }
                if (filterHere && !Settings.hasMetron && top.isNotEmpty()) item { PublisherChips(listOf("Todas") + top) }
                item { SearchField(query, "Buscar serie", { query = it }, modifier = Modifier.padding(top = 14.dp)) }
                if (filtered.isEmpty()) item {
                    Text(when {
                        st.issues.isNotEmpty() -> "No hay cómics que coincidan con la búsqueda."
                        filterHere && m.index >= 0 -> "Comic Vine solo tiene cómics que ya salieron. Para ver los próximos hace falta Metron. Con la flecha ← podés ver lo que ya salió."
                        else -> "${st.source} todavía no tiene lanzamientos cargados para estas fechas."
                    }, color = AppColors.ink2, modifier = Modifier.padding(vertical = 20.dp))
                } else {
                    item {
                        Text("${filtered.size} ${if (filtered.size == 1) "cómic" else "cómics"}", color = AppColors.ink2,
                             style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 10.dp))
                    }
                    filtered.groupBy { it.date }.toSortedMap().forEach { (date, list) ->
                        item(key = "dia-$date") { DayHeader(date) }
                        items(list, key = { "${it.metronID ?: 0}-${it.id}" }) { r -> UpcomingRow(r) }
                    }
                }
                if (m.loadingMore) item { LoadingRow("Buscando más…") }
                item {
                    val uri = LocalUriHandler.current
                    Column(Modifier.padding(top = 24.dp)) {
                        Text("Las fechas pueden cambiar. Datos y portadas: ${st.source}. Las portadas pertenecen a sus editoriales.",
                             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        AccentLink("Abrir ${st.source}") {
                            runCatching { uri.openUri(if (filterHere) "https://comicvine.gamespot.com" else "https://metron.cloud") }
                        }
                    }
                }
            }
        }
        item {
            Text("Cuentas: en Perfil → Cuentas.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                 modifier = Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun PeriodPicker() {
    val m = UpcomingModel
    val (start, end) = m.range
    val label: String
    val detail: String
    if (m.period == Period.WEEK) {
        label = when {
            m.weekIndex == 0 -> "Esta semana"
            m.weekIndex == -1 -> "Semana pasada"
            m.weekIndex < -1 -> "Hace ${-m.weekIndex} semanas"
            else -> "Semana del ${CVText.shortDay.format(start)}"
        }
        detail = "${CVText.shortDay.format(start)} al ${CVText.shortDay.format(end)}"
    } else {
        label = with(CVText) { java.time.format.DateTimeFormatter.ofPattern("MMMM 'de' yyyy", java.util.Locale("es", "AR")).format(start).capitalized() }
        detail = when {
            m.monthIndex == 0 -> "Este mes"
            m.monthIndex == -1 -> "Mes pasado"
            m.monthIndex < -1 -> "Hace ${-m.monthIndex} meses"
            m.monthIndex == 1 -> "El mes que viene"
            else -> "En ${m.monthIndex} meses"
        }
    }
    val unit = if (m.period == Period.WEEK) "Semana" else "Mes"
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { m.step(-1) }, enabled = m.canGoBack) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "$unit anterior", tint = AppColors.accent)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = AppColors.ink, fontWeight = FontWeight.Bold)
                Text(detail, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { m.step(1) }, enabled = m.canGoForward) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "$unit siguiente", tint = AppColors.accent)
            }
        }
    }
}

@Composable
private fun PublisherChips(options: List<String>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier.bleed(18.dp).fillMaxWidth().padding(top = 6.dp)) {
        items(options) { option ->
            val on = UpcomingModel.publisherFilter == option
            Text(option, color = if (on) AppColors.paper else AppColors.ink, fontWeight = FontWeight.SemiBold,
                 modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) AppColors.ink else AppColors.chip)
                     .clickable { UpcomingModel.publisherFilter = option }.padding(horizontal = 14.dp, vertical = 9.dp))
        }
    }
}

@Composable
private fun DayHeader(date: LocalDate) {
    val days = ChronoUnit.DAYS.between(LocalDate.now(), date)
    val whenText = when {
        days < 0 -> "ya salió"
        days == 0L -> "hoy"
        days == 1L -> "mañana"
        else -> "en $days días"
    }
    Text(with(CVText) { weekday.format(date).capitalized() } + " · $whenText", color = AppColors.ink, fontWeight = FontWeight.Black,
         style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
}

@Composable
private fun UpcomingRow(r: Release) {
    Row(Modifier.fillMaxWidth().clickable { openRelease(r) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoteCover(r.cover, Modifier.width(48.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.title, color = AppColors.ink, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            r.issueName?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            r.publisher?.let { Text(ComicPublishers.displayName(it), color = AppColors.ink2, style = MaterialTheme.typography.labelSmall) }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppColors.ink2)
    }
    Divider()
}

/** Abre la ficha de un cómic de una fecha: la de Metron (que pasa sola a Comic Vine si la tiene) o la de Comic Vine. */
fun openRelease(r: Release) {
    val metron = r.metronID
    Nav.push(if (metron != null) Route.MetronIssue(metron) else Route.Issue(r.id, r.title))
}

@Composable
fun SmallSpinner() = CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AppColors.accent)
