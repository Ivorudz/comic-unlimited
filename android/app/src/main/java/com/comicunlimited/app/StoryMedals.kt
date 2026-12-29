package com.comicunlimited.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// La medalla de cada historia de las rutas, con tres niveles según cuánto leíste (como StoryMedals.swift del iPhone):
// La historia (Core, tie-in esencial y Epilogue), Completa (suma Prelude y tie-in complementario) y Todo
// (suma los Red skies). Se ven en el camino de la ruta, donde termina cada historia, y en Perfil → Medallas.

private val Gold = Color(0xFFFFC21A)

/** Cuánto leíste de una historia. */
class StoryProgress(story: RouteStory, done: Set<Int>) {
    /** Los códigos que pide cada nivel (cada uno incluye al anterior). */
    val needs: List<List<Int>>
    val read: List<Int>
    /** 0 = todavía sin medalla, 1 = La historia, 2 = Completa, 3 = Todo. */
    val level: Int
    val total: Int get() = needs[2].size

    init {
        // Los Prelude que ninguna lista comparada pone en la historia se sugieren en la ruta, pero la medalla no los pide.
        val counted = story.groups.filterNot { it.role == StoryRole.PRELUDE && it.found.maxOrNull() == 0 }
        fun ids(roles: Set<StoryRole>) = counted.filter { it.role in roles }.flatMap { it.ids }
        needs = listOf(ids(MAIN), ids(MAIN + StoryRole.PRELUDE + StoryRole.COMPLEMENTARY), ids(StoryRole.entries.toSet()))
        read = needs.map { list -> list.count { it in done } }
        var n = 0
        if (needs[0].isNotEmpty()) while (n < 3 && read[n] == needs[n].size) n++
        level = n
    }

    /** "Te faltan 3 para La historia" (null si ya está todo). */
    val nextText: String?
        get() {
            if (level >= 3) return null
            val left = needs[level].size - read[level]
            return "${if (left == 1) "Te falta 1" else "Te faltan $left"} para ${NAMES[level]}"
        }

    companion object {
        val NAMES = listOf("La historia", "Completa", "Todo")
        private val MAIN = setOf(StoryRole.CORE, StoryRole.ESSENTIAL, StoryRole.EPILOGUE)
    }
}

/** Las medallas de historias: su código, cómo se comparten y sus colores (los mismos que en el iPhone). */
object StoryMedals {
    const val PREFIX = "historia-"

    /** La medalla de una historia en ese nivel (0 = sin ganar: gris). */
    fun medal(story: RouteStory, level: Int, progress: String? = null) = Medal(
        PREFIX + story.id, story.kind.icon, story.title,
        if (level == 0) "${story.kind.label} de ${story.year}."
        else listOf("Leíste la historia", "La leíste completa", "Leíste todo")[level - 1] + " (nivel $level de 3).",
        earned = level > 0, progress = progress, level = level,
    )

    fun storyOf(medal: Medal): RouteStory? = RouteStories.story(medal.id.removePrefix(PREFIX))

    /** La medalla de una historia a partir de lo que compartió un amigo ("historia-civilwar-2"). */
    fun shared(id: String): Medal? {
        if (!id.startsWith(PREFIX) || id.length < PREFIX.length + 3) return null
        val level = id.last().digitToIntOrNull()?.takeIf { it in 1..3 } ?: return null
        return RouteStories.story(id.substring(PREFIX.length, id.length - 2))?.let { medal(it, level) }
    }

    private val palette = listOf(
        0xFF93C5FD to 0xFF2563EB, 0xFFFCA5A5 to 0xFFDC2626, 0xFFFDE68A to 0xFFF59E0B, 0xFF86EFAC to 0xFF16A34A,
        0xFFD8B4FE to 0xFF9333EA, 0xFFF9A8D4 to 0xFFDB2777, 0xFF5EEAD4 to 0xFF0D9488, 0xFFFDBA74 to 0xFFEA580C,
    )

    /** Cada historia tiene siempre los mismos colores. */
    fun colors(id: String): Pair<Long, Long> = palette[id.sumOf { it.code } % palette.size]

    /** 80, 81, 82, 85 → "80–82, 85". */
    fun ranges(numbers: List<String>): String {
        val parts = ArrayList<Pair<String, String>>()
        numbers.forEach { n ->
            val last = parts.lastOrNull()
            val a = last?.second?.toIntOrNull()
            val b = n.toIntOrNull()
            if (last != null && a != null && b == a + 1) parts[parts.size - 1] = last.first to n else parts += n to n
        }
        return parts.joinToString(", ") { if (it.first == it.second) it.first else "${it.first}–${it.second}" }
    }

    /** Los números que faltan para el nivel que sigue, por serie ("Thor #80–82"). */
    fun missing(progress: StoryProgress, read: Set<Int>, route: RouteData?): String? {
        if (progress.level >= 3) return null
        val sources = (listOf(route) + RouteInfo.all.map { GuideRoutesStore.route(it.id) }).filterNotNull()
        val numbers = LinkedHashMap<String, ArrayList<String>>()
        progress.needs[progress.level].filter { it !in read }.forEach { id ->
            val data = sources.firstOrNull { id in GuideRoutesStore.positions(it) } ?: return@forEach
            val item = data.items[GuideRoutesStore.positions(data).getValue(id)]
            numbers.getOrPut(data.series[item.series].label) { ArrayList() } += item.number
        }
        return numbers.entries.joinToString("\n") { "${it.key} #${ranges(it.value)}" }.ifEmpty { null }
    }
}

/** Cómo se comparte con tus amigos: la de una historia lleva su nivel al final ("historia-civilwar-2"). */
val Medal.sharedID: String get() = if (level != null) "$id-$level" else id

// MARK: - En el camino de la ruta

/** La medalla donde termina una historia. Tocarla muestra los tres niveles. `way`: en el camino en zigzag va sobre la línea. */
@Composable
fun StoryMedalStop(story: RouteStory, read: Set<Int>, color: Color, way: Boolean, onOpen: () -> Unit) {
    val progress = StoryProgress(story, read)
    val medal = StoryMedals.medal(story, progress.level)
    val line = AppColors.line
    Box(Modifier.fillMaxWidth()) {
        if (way) Canvas(Modifier.matchParentSize()) {
            drawLine(line, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 4.dp.toPx(), StrokeCap.Round,
                     PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 9.dp.toPx())))
        }
        Surface(onClick = onOpen, color = AppColors.card, shape = RoundedCornerShape(18.dp),
                border = BorderStroke(if (progress.level > 0) 2.dp else 1.dp, if (progress.level > 0) medal.colors[1] else line),
                modifier = Modifier.fillMaxWidth().padding(vertical = if (way) 14.dp else 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                MedalBadge(medal, 58.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(story.title, color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodyMedium,
                         maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (progress.level > 0) "Medalla: ${StoryProgress.NAMES[progress.level - 1]}" else progress.nextText ?: "",
                         color = AppColors.ink2, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                }
                if (progress.level < 3) PointsChip(GuideProgress.POINTS_STORY[progress.level + 1] - GuideProgress.POINTS_STORY[progress.level])
                else Icon(Icons.Filled.Verified, "Medalla completa", tint = color, modifier = Modifier.size(24.dp))
            }
        }
    }
}

/** "+30 ★": los puntos que sumarías. */
@Composable
fun PointsChip(points: Int, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.clip(RoundedCornerShape(50)).background(Gold.copy(alpha = 0.28f))
            .border(1.dp, Gold.copy(alpha = 0.8f), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 2.dp)
            .clearAndSetSemantics { contentDescription = "Suma $points puntos" }) {
        Text("+$points", color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
        Icon(Icons.Filled.Star, null, tint = AppColors.ink, modifier = Modifier.size(11.dp))
    }
}

// MARK: - Los tres niveles

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryMedalSheet(story: RouteStory, route: RouteData?, onDismiss: () -> Unit) {
    val read = GuideProgress.readSet()
    val progress = StoryProgress(story, read)
    val medal = StoryMedals.medal(story, progress.level)
    FeaturedMedal.load()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.paper) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MedalBadge(medal, 120.dp)
                Text(story.title, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text("${story.kind.label} · ${story.year}", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                Text(story.about, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            SectionTitle("Niveles")
            repeat(3) { LevelRow(story, progress, it) }
            StoryMedals.missing(progress, read, route)?.let { text ->
                SectionTitle("Te falta para ${StoryProgress.NAMES[progress.level]}")
                Text(text, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
            }
            if (medal.earned) {
                val featured = FeaturedMedal.id == medal.id
                SecondaryButton(if (featured) "Sacar de mi perfil" else "Mostrar en mi perfil") { FeaturedMedal.set(if (featured) null else medal.id) }
            }
        }
    }
}

@Composable
private fun LevelRow(story: RouteStory, progress: StoryProgress, index: Int) {
    val done = progress.level > index
    val same = index > 0 && progress.needs[index].size == progress.needs[index - 1].size
    val what = listOf("Core, tie-ins esenciales y Epilogue.", "Suma Prelude y tie-ins complementarios.", "Suma los Red skies.")[index]
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MedalBadge(StoryMedals.medal(story, if (done) index + 1 else 0), 46.dp)
        Column(Modifier.weight(1f)) {
            Text(StoryProgress.NAMES[index], color = AppColors.ink, fontWeight = FontWeight.Bold)
            Text(if (same) "Esta historia no tiene más para sumar: viene con el nivel anterior." else what, color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall)
            Text("${progress.read[index]} de ${progress.needs[index].size}", color = AppColors.ink2, fontWeight = FontWeight.SemiBold,
                 style = MaterialTheme.typography.bodySmall)
        }
        if (done) Icon(Icons.Filled.CheckCircle, "Ganado", tint = AppColors.accent)
        else PointsChip(GuideProgress.POINTS_STORY[index + 1] - GuideProgress.POINTS_STORY[index])
    }
}
