package com.comicunlimited.app

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.io.File

// Piezas compartidas de las fichas de Comic Vine (como en ComicVineBrowse.swift, ComicVineExtras.swift y People.swift).

@Composable
fun LoadingRow(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = AppColors.accent)
        Spacer(Modifier.width(10.dp))
        Text(text, color = AppColors.ink2)
    }
}

@Composable
fun ErrorNotice(text: String, retry: () -> Unit) {
    Card(Modifier.padding(top = 16.dp)) {
        Text(text, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
        PrimaryButton("Probar de nuevo", onClick = retry)
    }
}

/** Aviso corto en gris con borde (filas de Inicio sin datos). */
@Composable
fun Notice(text: String) {
    Surface(color = AppColors.card, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, AppColors.line),
            modifier = Modifier.fillMaxWidth()) {
        Text(text, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

/** Botón de texto con el color principal ("Ir a Configuración", "Probar de nuevo"…). */
@Composable
fun AccentLink(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).heightIn(min = 40.dp).padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun AccountsLink() = AccentLink("Ir a Configuración", Icons.Filled.Settings) { Nav.push(Route.Accounts) }

@Composable
fun NoKeyNotice() {
    Card {
        Text("Falta tu clave de Comic Vine", color = AppColors.ink, fontWeight = FontWeight.Bold)
        AccountsLink()
    }
}

/** De dónde salen los datos, con link a la ficha en Comic Vine. */
@Composable
fun AttributionFooter(link: String?, source: String = "Comic Vine") {
    val uri = LocalUriHandler.current
    Column(Modifier.padding(top = 28.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Datos y portadas: $source. Las portadas pertenecen a sus editoriales.", color = AppColors.ink2,
             style = MaterialTheme.typography.bodySmall)
        if (link != null) AccentLink("Ver esta ficha en $source") { runCatching { uri.openUri(link) } }
    }
}

/** Campo de búsqueda con lupa. */
@Composable
fun SearchField(value: String, placeholder: String, onChange: (String) -> Unit, onSearch: (() -> Unit)? = null,
                modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        keyboardOptions = KeyboardOptions(imeAction = if (onSearch != null) ImeAction.Search else ImeAction.Done),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
        shape = RoundedCornerShape(12.dp), colors = fieldColors(), modifier = modifier.fillMaxWidth(),
    )
}

/**
 * "De qué se trata": resumen corto arriba y, abajo, solo la parte de la historia, con "Leer más".
 * Si está prendido (Perfil → Configuración), se traduce solo en el teléfono (Translate.kt).
 */
@Composable
fun ComicVineSummary(deck: String?, description: String?) {
    val lead = CVText.plain(deck)
    var story = CVText.story(description)
    if (lead != null && story != null && story.startsWith(lead)) story = story.removePrefix(lead).trim()
    if (story.isNullOrBlank()) story = null
    val translate = TranslationSettings.wantsTranslation
    val language = TranslationSettings.language
    var original by rememberSaveable(lead, story) { mutableStateOf(false) }
    var failed by remember(lead, story, language) { mutableStateOf(false) }
    val translated by androidx.compose.runtime.produceState<Pair<String?, String?>?>(null, lead, story, translate, language) {
        value = null
        if (!translate) return@produceState
        val l = lead?.let { AutoTranslator.translate(it, language) }
        val s = story?.let { AutoTranslator.translate(it, language) }
        if ((lead == null || l != null) && (story == null || s != null)) value = l to s else failed = true
    }
    val show = translated?.takeIf { translate && !original }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (show?.first ?: lead)?.let { Text(it, color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium) }
        (show?.second ?: story)?.let { LongText(it) }
        when {
            show != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Traducido automáticamente del inglés (Comic Vine). ", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                     modifier = Modifier.weight(1f, fill = false))
                AccentLink("Ver original") { original = true }
            }
            translate && original -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("El texto viene de Comic Vine (en inglés). ", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                     modifier = Modifier.weight(1f, fill = false))
                AccentLink("Traducir") { original = false }
            }
            translate && translated == null && !failed -> Text(if (AutoTranslator.downloading) "Bajando el traductor (solo la primera vez)…" else "Traduciendo…",
                                                    color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            else -> Text(if (failed) "El texto viene de Comic Vine (en inglés). No se pudo traducir: hace falta internet la primera vez."
                         else "El texto viene de Comic Vine (en inglés).", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
    }
}

fun hasSummary(deck: String?, description: String?) = CVText.plain(deck) != null || CVText.story(description) != null

@Composable
fun LongText(text: String) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    Column(Modifier.animateContentSize()) {
        Text(text, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium,
             maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
        if (text.length > 300) AccentLink(if (expanded) "Leer menos" else "Leer más") { expanded = !expanded }
    }
}

/** Fila de una serie en el buscador. */
@Composable
fun SeriesRow(series: CVVolume, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        RemoteCover(series.image?.small, Modifier.width(56.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(series.name ?: "Sin título", color = AppColors.ink, fontWeight = FontWeight.Bold)
            Text(CVText.join(series.startYear, series.publisher?.name,
                             series.countOfIssues?.let { if (it == 1) "1 número" else "$it números" }),
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppColors.ink2)
    }
    Divider()
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.line))

/**
 * Fila de un número: tapa, #, nombre y fecha. `gray` = no lo tenés (carpetas de la Biblioteca, arcos):
 * dice "Te falta · Descargar" (busca serie y número en tus fuentes). Si lo tenés dentro de un TPB, "En TPB".
 */
@Composable
fun IssueRow(issue: CVIssue, gray: Boolean = false, showSeries: Boolean = false, seriesName: String? = null, onClick: () -> Unit) {
    val loose = issue.id > 0 && Library.byIssue(issue.id) != null
    val tpb = if (loose || issue.id <= 0) null else Library.collectedIssues[issue.id]
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoteCover(issue.image?.small, Modifier.width(44.dp), gray = gray)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val number = issue.issueNumber?.let { "#$it" } ?: "Sin número"
                Text(if (showSeries && issue.volume?.name != null) "${issue.volume.name} $number" else number,
                     color = if (gray) AppColors.ink2 else AppColors.ink, fontWeight = FontWeight.Bold,
                     maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (loose) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.Verified, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(14.dp))
                    Text(" En biblioteca", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (tpb != null) InTPBLabel(tpb)
            issue.name?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            CVText.monthYear(issue.coverDate)?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall) }
            if (gray && tpb == null) {
                val series = seriesName ?: issue.volume?.name
                Text("Te falta · Descargar", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
                     modifier = Modifier.clip(RoundedCornerShape(50)).clickable(enabled = series != null) {
                         Nav.push(Route.FindInSources(series ?: "", issue.issueNumber))
                     }.padding(vertical = 4.dp))
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppColors.ink2)
    }
    Divider()
}

/** Fila deslizable de personajes (foto redonda). Tocar uno abre su página en Comic Vine. */
@Composable
fun CharacterStrip(refs: List<CVRef>) {
    val uri = LocalUriHandler.current
    val info by produceState(emptyMap<Int, CVImageItem>(), refs) {
        value = runCatching { ComicVine.characters(refs.map { it.id }) }.getOrDefault(emptyList()).associateBy { it.id }
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier.bleed(18.dp).fillMaxWidth()) {
        items(refs, key = { it.id }) { ref ->
            Column(Modifier.width(84.dp).clip(RoundedCornerShape(10.dp))
                       .clickable { info[ref.id]?.siteUrl?.let { runCatching { uri.openUri(it) } } },
                   horizontalAlignment = Alignment.CenterHorizontally) {
                RemoteCircle(info[ref.id]?.image?.small, ref.name ?: "?", 72.dp)
                Text(ref.name ?: "", color = AppColors.ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                     textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** Fila deslizable de arcos ("Forma parte de"). Tocar uno abre el arco. */
@Composable
fun ArcStrip(refs: List<CVRef>) {
    val info by produceState(emptyMap<Int, CVImageItem>(), refs) {
        value = runCatching { ComicVine.storyArcs(refs.map { it.id }) }.getOrDefault(emptyList()).associateBy { it.id }
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier.bleed(18.dp).fillMaxWidth()) {
        items(refs, key = { it.id }) { ref ->
            Column(Modifier.width(110.dp).clip(RoundedCornerShape(8.dp)).clickable { Nav.push(Route.Arc(ref.id, ref.name ?: "Arco")) }) {
                RemoteCover(info[ref.id]?.image?.small, Modifier.fillMaxWidth())
                Text(ref.name ?: "Arco", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
                     maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Autores con foto, nombre y qué hicieron. Tocar uno abre su ficha con sus obras. */
@Composable
fun PeopleStrip(credits: List<CVText.CreditLine>, volumeID: Int?) {
    val info by produceState(emptyMap<Int, CVImageItem>(), credits) {
        value = runCatching { ComicVine.people(credits.map { it.personID }.filter { it > 0 }) }.getOrDefault(emptyList()).associateBy { it.id }
    }
    // Lo que se ve en esta ficha queda guardado para las tarjetas de sus obras.
    if (volumeID != null) credits.forEach { PersonRoles.add(it.roles, it.personID, volumeID) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier.bleed(18.dp).fillMaxWidth()) {
        items(credits, key = { it.name }) { c ->
            Column(Modifier.width(92.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = c.personID > 0) {
                Nav.push(Route.Person(c.personID, c.name))
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                RemoteCircle(info[c.personID]?.image?.small, c.name, 72.dp)
                Text(c.name, color = AppColors.ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                     textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(c.roles.joinToString(", "), color = AppColors.ink2, style = MaterialTheme.typography.labelSmall,
                     textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Qué hizo cada persona en cada serie (guardado en la caché: `personas-roles.json`). */
object PersonRoles {
    private lateinit var file: File
    private val saved = HashMap<String, Pair<List<String>, Boolean>>()

    fun init(context: android.content.Context) {
        if (::file.isInitialized) return
        file = File(context.cacheDir, "personas-roles.json")
        runCatching {
            val o = JSONObject(file.readText())
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                val roles = e.optJSONArray("roles")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                saved[k] = roles to e.optBoolean("sampled")
            }
        }
    }

    fun roles(person: Int, volume: Int) = saved["$person-$volume"]?.first.orEmpty()
    fun sampled(person: Int, volume: Int) = saved["$person-$volume"]?.second == true

    fun add(roles: List<String>, person: Int, volume: Int, sampled: Boolean = false) {
        if (!::file.isInitialized) return
        val key = "$person-$volume"
        val old = saved[key]
        val merged = (old?.first.orEmpty() + roles).distinct()
        val now = merged to (sampled || old?.second == true)
        if (old == now) return
        saved[key] = now
        runCatching {
            val o = JSONObject()
            saved.forEach { (k, v) -> o.put(k, JSONObject().put("roles", org.json.JSONArray(v.first)).put("sampled", v.second)) }
            file.writeText(o.toString())
        }
    }
}

/** Para que una fila deslizable llegue a los bordes de la pantalla aunque la columna tenga márgenes. */
fun Modifier.bleed(horizontal: androidx.compose.ui.unit.Dp) = this.then(Modifier.layout { measurable, constraints ->
    val extra = horizontal.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + extra * 2,
                                                         maxWidth = constraints.maxWidth + extra * 2))
    layout(placeable.width - extra * 2, placeable.height) { placeable.place(-extra, 0) }
})

/** Etiquetas que bajan de renglón solas. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun FlowChips(items: List<String>) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                               verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach {
            Text(it, color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
                 modifier = Modifier.clip(RoundedCornerShape(50)).background(AppColors.chip).padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
}

/** Botón grande secundario de ancho completo con ícono (Ver en la Biblioteca, Ver la serie completa…). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WideButton(text: String, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (primary) PrimaryButton(text, modifier = modifier, onClick = onClick) else SecondaryButton(text, modifier = modifier, onClick = onClick)
}
