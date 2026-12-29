package com.comicunlimited.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

// Al volver de leer a una ruta (como RouteCelebration.swift del iPhone): la pantalla baja desde donde empezaste hasta
// donde terminaste (los números se van marcando al pasar) y después aparece una tarjeta con confeti, los puntos que
// sumaste y las medallas nuevas. Con "Quitar animaciones" del teléfono se muestra solo la tarjeta.

/** Lo que leíste desde la última vez que lo festejamos (mientras la app está abierta). */
object RouteTrip {
    /** Lo que ya estaba leído cuando abriste el primer cómic. */
    private var before: Set<Int>? = null
    /** Lo que ya se mostró en cada ruta. */
    private val shown = mutableStateMapOf<String, Set<Int>>()

    /** Empezaste a leer algo (Library.opened y MarvelReading.opened). */
    fun started() {
        if (before == null) before = GuideProgress.readSet()
    }

    /** Ya los tenías leídos cuando empezaste: releerlos no suma puntos. */
    fun hadRead(ids: List<Int>) = ids.isNotEmpty() && before?.containsAll(ids) == true

    /** Los números de esta ruta que terminaste y todavía no se festejaron. */
    fun news(route: RouteData, read: Set<Int>): Set<Int> {
        val seen = shown[route.id].orEmpty()
        val old = before ?: return emptySet()
        val fresh = read.filter { it !in old && it !in seen }
        if (fresh.isEmpty()) return emptySet()
        val positions = GuideRoutesStore.positions(route)
        return fresh.filter { it in positions }.toSet()
    }

    fun celebrated(ids: Set<Int>, routeID: String) { shown[routeID] = shown[routeID].orEmpty() + ids }
}

/** Lo que ganaste en una ruta en esta lectura. */
class RouteGain(route: RouteData, read: Set<Int>, news: Set<Int>) {
    val issues = news.size
    val points: Int
    /** Eras que completaste. */
    val eras: Int
    /** Medallas de historias que ganaste o que subieron de nivel. */
    val medals: List<Medal>

    init {
        val before = read - news
        val old = GuideProgress.score(route, before)
        val new = GuideProgress.score(route, read)
        points = maxOf(0, new.points - old.points)
        eras = maxOf(0, new.medals - old.medals)
        medals = RouteStories.medalStops(route.id).mapNotNull { (_, story) ->
            val level = StoryProgress(story, read).level
            if (level > StoryProgress(story, before).level) StoryMedals.medal(story, level) else null
        }
    }

    val summary: String
        get() {
            val parts = mutableListOf(if (issues == 1) "Leíste 1 número" else "Leíste $issues números")
            if (medals.size == 1) parts += "ganaste una medalla"
            if (medals.size > 1) parts += "ganaste ${medals.size} medallas"
            if (eras > 0) parts += if (eras == 1) "completaste una era" else "completaste $eras eras"
            return if (parts.size == 1) parts[0] + "." else parts.dropLast(1).joinToString(", ") + " y " + parts.last() + "."
        }
}

/** La tarjeta del final, con confeti por encima. */
@Composable
fun RouteGainOverlay(gain: RouteGain, color: Color, onClose: () -> Unit) {
    val still = reduceMotion()
    val shown = remember { Animatable(if (still) 1f else 0f) }
    var counted by remember { mutableIntStateOf(if (still) gain.points else 0) }
    val haptics = LocalHapticFeedback.current
    BackHandler(onBack = onClose)
    LaunchedEffect(gain) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (still) return@LaunchedEffect
        launch { shown.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) }
        // Los puntos van subiendo.
        for (step in 1..12) {
            delay(60)
            counted = gain.points * step / 12
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f * shown.value.coerceIn(0f, 1f)))
            .pointerInput(Unit) { detectTapGestures { onClose() } },
        contentAlignment = Alignment.Center) {
        val scale = 0.7f + 0.3f * shown.value
        Column(
            Modifier.padding(horizontal = 32.dp, vertical = 20.dp).widthIn(max = 360.dp).fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale; alpha = shown.value.coerceIn(0f, 1f) }
                .clip(RoundedCornerShape(26.dp)).background(AppColors.paper).border(2.dp, color, RoundedCornerShape(26.dp))
                // Tocar la tarjeta no la cierra.
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (gain.medals.isEmpty()) {
                Icon(Icons.Filled.Stars, null, tint = Color(0xFFFFC21A), modifier = Modifier.size(72.dp))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    gain.medals.take(3).forEach { medal ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            MedalBadge(medal, if (gain.medals.size == 1) 120.dp else 82.dp)
                            Text(medal.title, color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodySmall,
                                 textAlign = TextAlign.Center)
                            Text(StoryProgress.NAMES[maxOf(0, (medal.level ?: 1) - 1)], color = AppColors.ink2, fontWeight = FontWeight.Bold,
                                 style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Text("+$counted puntos", color = AppColors.ink, style = titleStyle(MaterialTheme.typography.headlineMedium), textAlign = TextAlign.Center,
                 modifier = Modifier.semantics { contentDescription = "Sumaste ${gain.points} puntos" })
            Text(gain.summary, color = AppColors.ink2, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            PrimaryButton("Seguir", modifier = Modifier.fillMaxWidth(), onClick = onClose)
        }
        if (!still) Confetti(color)
    }
}

/** Papelitos que caen durante unos segundos (el mismo dibujo que en el iPhone). */
@Composable
private fun Confetti(color: Color) {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (t < CONFETTI_SECONDS) t = withFrameNanos { (it - start) / 1e9f }
    }
    val colors = listOf(color, Color(0xFFFFC21A), AppColors.accent, Color(0xFF00B8D4), Color.White)
    Canvas(Modifier.fillMaxSize()) { if (t < CONFETTI_SECONDS) drawConfetti(t, colors) }
}

private const val CONFETTI_SECONDS = 4f

/** Un número entre 0 y 1, siempre el mismo para cada papelito. */
private fun random(index: Int, salt: Int): Float {
    val x = sin((index * 127 + salt * 311) * 0.739) * 43758.5453
    return (x - floor(x)).toFloat()
}

private fun DrawScope.drawConfetti(t: Float, colors: List<Color>) {
    val fade = ((CONFETTI_SECONDS - t) / 0.8f).coerceIn(0f, 1f)
    for (i in 0 until 110) {
        val local = t - random(i, 1) * 0.9f
        if (local <= 0) continue
        val y = -20.dp.toPx() + local * (0.38f + random(i, 2) * 0.35f) * size.height
        if (y > size.height + 20.dp.toPx()) continue
        val x = random(i, 3) * size.width + sin(local * (2 + random(i, 4) * 3) + i) * 22.dp.toPx()
        val w = (6 + random(i, 5) * 6).dp.toPx()
        val turn = local * (2 + random(i, 6) * 5)
        withTransform({
            translate(x, y)
            rotate(Math.toDegrees(turn.toDouble()).toFloat(), Offset.Zero)
            scale(1f, maxOf(0.15f, abs(cos(turn * 1.3f))), Offset.Zero)
        }) {
            val corner = Offset(-w / 2, -w / 3)
            val box = Size(w, w * 0.66f)
            if (i % 3 == 0) drawOval(colors[i % colors.size], corner, box, alpha = fade) else drawRect(colors[i % colors.size], corner, box, alpha = fade)
        }
    }
}
