package com.comicunlimited.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

// "Cómo se lee una historia" (como StoryTerms.swift en el iPhone): la explicación con dibujos de Prelude, Core,
// tie-ins, Red skies y Epilogue. Aparece sola la primera vez que se ven y después se abre desde cada parada.

/** La primera vez que se ven los términos, avisa para mostrar la explicación. */
@Composable
fun ExplainTermsOnce(show: () -> Unit) {
    if (Settings.routeTermsSeen) return
    LaunchedEffect(Unit) {
        if (Settings.routeTermsSeen) return@LaunchedEffect
        Settings.markRouteTermsSeen()
        show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryTermsSheet(onDismiss: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    var path by remember { mutableStateOf(RoutePath.ESSENTIAL) }
    val roles = if (page == 0) listOf(StoryRole.PRELUDE, StoryRole.CORE, StoryRole.EPILOGUE)
                else listOf(StoryRole.ESSENTIAL, StoryRole.COMPLEMENTARY, StoryRole.REDSKIES)
    val visible = if (page < 2) roles else when (path) {
        RoutePath.ESSENTIAL -> listOf(StoryRole.CORE, StoryRole.ESSENTIAL, StoryRole.EPILOGUE)
        RoutePath.WITH_EXTRAS -> listOf(StoryRole.PRELUDE, StoryRole.CORE, StoryRole.ESSENTIAL, StoryRole.COMPLEMENTARY, StoryRole.EPILOGUE)
        RoutePath.EVERYTHING, RoutePath.CUSTOM -> StoryRole.entries.toList()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.paper) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
               verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(when (page) { 0 -> "Una historia, de principio a fin"; 1 -> "Los cruces con otras series"; else -> "Cuánto querés leer" },
                 color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
            Text(when (page) {
                0 -> "La ruta sigue la historia, no la fecha en que salió cada cómic. Cada rectángulo del dibujo es un número y la línea es la historia."
                1 -> "Un tie-in es un número de otra serie que se conecta con la historia. Algunos importan más que otros."
                else -> "Tocá cada camino para ver qué incluye. El tuyo se elige con la ruedita de la ruta, y ahí también podés armar uno Personalizado."
            }, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            StoryDiagram(visible)
            if (page == 2) ChoiceChips(RoutePath.ready, path, { it.label }) { path = it }
            (if (page == 2) visible else roles).forEach { role ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StoryRoleBadge(role)
                    if (page < 2) Text(role.meaning, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.semantics { contentDescription = "Paso ${page + 1} de 3" }) {
                repeat(3) { Box(Modifier.size(7.dp).clip(CircleShape).background(if (it == page) AppColors.accent else AppColors.line)) }
            }
            PrimaryButton(if (page < 2) "Siguiente" else "Entendido", modifier = Modifier.fillMaxWidth()) { if (page < 2) page++ else onDismiss() }
        }
    }
}

/**
 * El dibujo, en una hoja de 320 × 190 (las mismas medidas que en el iPhone): Prelude, Core y Epilogue sobre la línea;
 * el tie-in esencial sale y vuelve; el complementario acompaña al costado; el Red skies queda suelto, bajo un cielo rojo.
 */
@Composable
private fun StoryDiagram(visible: List<StoryRole>) {
    val measurer = rememberTextMeasurer()
    val ink = AppColors.ink
    val order = listOf(StoryRole.PRELUDE, StoryRole.EPILOGUE, StoryRole.ESSENTIAL, StoryRole.COMPLEMENTARY, StoryRole.REDSKIES, StoryRole.CORE)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.card).padding(12.dp).aspectRatio(320f / 190f)
        .semantics { contentDescription = "Dibujo: Prelude, Core y Epilogue van seguidos en una línea. El tie-in esencial sale de la línea y vuelve, el complementario va al costado y el Red skies queda suelto." }) {
        order.forEach { role ->
            Canvas(Modifier.fillMaxSize().alpha(if (role in visible) 1f else 0.16f)) { drawRole(role, size.width / 320f, measurer, ink) }
        }
    }
}

private fun DrawScope.drawRole(role: StoryRole, k: Float, measurer: TextMeasurer, ink: Color) {
    fun line(width: Float, dash: FloatArray? = null, build: Path.() -> Unit) {
        drawPath(Path().apply(build), role.color, style = Stroke(width * k, cap = StrokeCap.Round,
                 pathEffect = dash?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { d[it] * k }) }))
    }
    // Un número: rectángulo con forma de tapa y dos rayitas.
    fun issue(x: Float, y: Float, w: Float) {
        val h = w * 1.5f
        drawRoundRect(role.color, Offset((x - w / 2) * k, (y - h / 2) * k), Size(w * k, h * k), CornerRadius(3 * k))
        for ((dy, part) in listOf(-0.22f to 0.6f, -0.04f to 0.4f)) {
            drawRect(Color.White.copy(alpha = 0.85f), Offset((x - w * part / 2) * k, (y + h * dy) * k), Size(w * part * k, 2 * k))
        }
    }
    fun name(x: Float, y: Float, right: Boolean = false) {
        val text = measurer.measure(role.label, TextStyle(color = ink, fontSize = (10.5f * k).toSp(), fontWeight = FontWeight.Bold), maxLines = 1)
        drawText(text, topLeft = Offset(x * k - if (right) text.size.width.toFloat() else text.size.width / 2f, y * k - text.size.height / 2f))
    }
    when (role) {
        StoryRole.PRELUDE -> {
            line(4f) { moveTo(12 * k, 105 * k); lineTo(92 * k, 105 * k) }
            issue(34f, 105f, 20f); issue(66f, 105f, 20f)
            name(50f, 133f)
        }
        StoryRole.CORE -> {
            line(7f) { moveTo(96 * k, 105 * k); lineTo(232 * k, 105 * k) }
            for (x in listOf(112f, 147f, 182f, 217f)) issue(x, 105f, 27f)
            name(164f, 137f)
        }
        StoryRole.EPILOGUE -> {
            line(4f) { moveTo(236 * k, 105 * k); lineTo(306 * k, 105 * k) }
            issue(272f, 105f, 20f)
            name(272f, 133f)
        }
        StoryRole.ESSENTIAL -> {
            line(4f) {
                moveTo(130 * k, 105 * k)
                quadraticTo(130 * k, 34 * k, 164 * k, 34 * k)
                quadraticTo(199 * k, 34 * k, 199 * k, 105 * k)
            }
            issue(164f, 34f, 20f)
            name(148f, 19f, right = true)
        }
        StoryRole.COMPLEMENTARY -> {
            line(3f, floatArrayOf(2f, 7f)) {
                moveTo(130 * k, 128 * k)
                quadraticTo(130 * k, 166 * k, 164 * k, 166 * k)
                lineTo(214 * k, 166 * k)
            }
            issue(164f, 166f, 20f); issue(196f, 166f, 20f)
            name(128f, 170f, right = true)
        }
        StoryRole.REDSKIES -> {
            // El cielo rojo, sin línea que lo una a la historia.
            for ((r, alpha) in listOf(30f to 0.18f, 22f to 0.3f, 14f to 0.45f)) {
                drawArc(role.color.copy(alpha = alpha), 180f, 180f, true, Offset((278 - r) * k, (40 - r) * k), Size(2 * r * k, 2 * r * k))
            }
            issue(278f, 44f, 20f)
            name(278f, 70f)
        }
    }
}
