package com.comicunlimited.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Rutas modernas (como RoutesModern.swift del iPhone): cada ruta es una tarjeta grande con su color,
// un aro de avance y un dibujo hecho con código (sin logos): escudo con rayo, hélice de ADN, telaraña con araña,
// luna con murciélagos y ciudad, planeta con anillo y estrellas, y páginas apiladas. Se mueve con el Estilo moderno
// (todo quieto con "Quitar animaciones" del teléfono).

/** Valor que da vueltas de 0 a 1 cada `millis` (0 si todo va quieto). */
@Composable
private fun loop(millis: Int, label: String): State<Float> {
    if (reduceMotion()) return remember { mutableFloatStateOf(0f) }
    val t = rememberInfiniteTransition(label = label)
    return t.animateFloat(0f, 1f, infiniteRepeatable(tween(millis, easing = LinearEasing), RepeatMode.Restart), label = label)
}

/** El dibujo de cada ruta. */
@Composable
fun RouteEmblem(routeID: String, modifier: Modifier, color: Color = Color.White) {
    Canvas(modifier) { drawEmblem(routeID, color) }
}

private fun DrawScope.drawEmblem(id: String, c: Color) {
    val w = size.width
    val h = size.height
    val s = minOf(w, h)
    val cx = w / 2
    val cy = h / 2
    val line = Stroke(width = s * 0.045f, cap = StrokeCap.Round)
    when (id) {
        "avengers" -> {
            // Escudo con un rayo.
            val shield = Path().apply {
                moveTo(cx, cy - s * 0.46f)
                lineTo(cx + s * 0.38f, cy - s * 0.32f)
                cubicTo(cx + s * 0.38f, cy + s * 0.10f, cx + s * 0.20f, cy + s * 0.34f, cx, cy + s * 0.46f)
                cubicTo(cx - s * 0.20f, cy + s * 0.34f, cx - s * 0.38f, cy + s * 0.10f, cx - s * 0.38f, cy - s * 0.32f)
                close()
            }
            drawPath(shield, c.copy(alpha = 0.22f))
            drawPath(shield, c, style = line)
            val bolt = Path().apply {
                moveTo(cx + s * 0.06f, cy - s * 0.30f)
                lineTo(cx - s * 0.14f, cy + s * 0.04f)
                lineTo(cx + s * 0.01f, cy + s * 0.04f)
                lineTo(cx - s * 0.06f, cy + s * 0.30f)
                lineTo(cx + s * 0.15f, cy - s * 0.06f)
                lineTo(cx + s * 0.00f, cy - s * 0.06f)
                close()
            }
            drawPath(bolt, c)
        }
        "xmen" -> {
            // Hélice de ADN.
            val top = cy - s * 0.46f
            val span = s * 0.92f
            val amp = s * 0.26f
            val a = Path()
            val b = Path()
            for (i in 0..40) {
                val t = i / 40f
                val y = top + span * t
                val x1 = cx + amp * sin(t * 2.4f * PI.toFloat() * 2 / 2)
                val x2 = cx - amp * sin(t * 2.4f * PI.toFloat() * 2 / 2)
                if (i == 0) { a.moveTo(x1, y); b.moveTo(x2, y) } else { a.lineTo(x1, y); b.lineTo(x2, y) }
                if (i % 4 == 2) drawLine(c.copy(alpha = 0.55f), Offset(x1, y), Offset(x2, y), s * 0.025f, StrokeCap.Round)
            }
            drawPath(a, c, style = line)
            drawPath(b, c.copy(alpha = 0.8f), style = line)
        }
        "spiderman" -> {
            // Telaraña con una araña colgando.
            val r = s * 0.46f
            val center = Offset(cx, cy - s * 0.04f)
            for (k in 0 until 8) {
                val ang = k * PI.toFloat() / 4
                drawLine(c.copy(alpha = 0.8f), center, Offset(center.x + r * cos(ang), center.y + r * sin(ang)), s * 0.02f)
            }
            for (ring in 1..3) {
                val rr = r * ring / 3.2f
                val p = Path()
                for (k in 0..8) {
                    val ang = k * PI.toFloat() / 4
                    val pt = Offset(center.x + rr * cos(ang), center.y + rr * sin(ang))
                    if (k == 0) p.moveTo(pt.x, pt.y) else {
                        val mid = (k - 0.5f) * PI.toFloat() / 4
                        p.quadraticTo(center.x + rr * 0.82f * cos(mid), center.y + rr * 0.82f * sin(mid), pt.x, pt.y)
                    }
                }
                drawPath(p, c.copy(alpha = 0.75f), style = Stroke(s * 0.018f))
            }
            val spider = Offset(cx + s * 0.18f, cy + s * 0.28f)
            drawLine(c, Offset(spider.x, center.y), spider, s * 0.012f)
            drawCircle(c, s * 0.06f, spider)
            for (k in 0 until 4) {
                val dy = (k - 1.5f) * s * 0.03f
                drawLine(c, spider, Offset(spider.x - s * 0.12f, spider.y + dy * 2), s * 0.014f)
                drawLine(c, spider, Offset(spider.x + s * 0.12f, spider.y + dy * 2), s * 0.014f)
            }
        }
        "batman" -> {
            // Luna con murciélagos y una ciudad abajo.
            val moon = Offset(cx + s * 0.08f, cy - s * 0.12f)
            drawCircle(c.copy(alpha = 0.95f), s * 0.28f, moon)
            fun bat(x: Float, y: Float, k: Float) {
                val p = Path().apply {
                    moveTo(x, y)
                    quadraticTo(x - s * 0.06f * k, y - s * 0.05f * k, x - s * 0.13f * k, y - s * 0.01f * k)
                    quadraticTo(x - s * 0.07f * k, y + s * 0.00f, x, y + s * 0.03f * k)
                    quadraticTo(x + s * 0.07f * k, y + s * 0.00f, x + s * 0.13f * k, y - s * 0.01f * k)
                    quadraticTo(x + s * 0.06f * k, y - s * 0.05f * k, x, y)
                    close()
                }
                drawPath(p, Color(0xFF1A1C22))
            }
            bat(moon.x - s * 0.04f, moon.y - s * 0.02f, 1.1f)
            bat(moon.x - s * 0.30f, moon.y - s * 0.22f, 0.6f)
            bat(moon.x + s * 0.30f, moon.y - s * 0.28f, 0.5f)
            val base = cy + s * 0.46f
            val widths = listOf(0.12f, 0.09f, 0.14f, 0.08f, 0.11f, 0.13f, 0.1f)
            val heights = listOf(0.30f, 0.42f, 0.24f, 0.50f, 0.34f, 0.28f, 0.38f)
            var x = cx - s * 0.48f
            widths.forEachIndexed { i, bw ->
                drawRect(c.copy(alpha = 0.55f), Offset(x, base - s * heights[i]), Size(s * bw, s * heights[i]))
                x += s * bw + s * 0.01f
            }
        }
        "justiceleague" -> {
            // Planeta con anillo y estrellas.
            val center = Offset(cx, cy)
            drawCircle(c.copy(alpha = 0.9f), s * 0.24f, center)
            drawCircle(c.copy(alpha = 0.25f), s * 0.24f, Offset(center.x + s * 0.06f, center.y - s * 0.05f))
            rotate(-18f, center) {
                drawOval(c, Offset(center.x - s * 0.44f, center.y - s * 0.09f), Size(s * 0.88f, s * 0.18f), style = Stroke(s * 0.035f))
            }
            fun star(x: Float, y: Float, r: Float) {
                val p = Path()
                for (k in 0 until 10) {
                    val rr = if (k % 2 == 0) r else r * 0.42f
                    val ang = -PI.toFloat() / 2 + k * PI.toFloat() / 5
                    if (k == 0) p.moveTo(x + rr * cos(ang), y + rr * sin(ang)) else p.lineTo(x + rr * cos(ang), y + rr * sin(ang))
                }
                p.close()
                drawPath(p, c)
            }
            star(cx - s * 0.36f, cy - s * 0.34f, s * 0.07f)
            star(cx + s * 0.36f, cy + s * 0.32f, s * 0.06f)
            star(cx + s * 0.30f, cy - s * 0.38f, s * 0.04f)
        }
        else -> {
            // Páginas apiladas.
            for (k in 2 downTo 0) {
                rotate(-10f + k * 9f, Offset(cx, cy + s * 0.3f)) {
                    drawRoundRect(c.copy(alpha = 0.35f + (2 - k) * 0.25f), Offset(cx - s * 0.24f, cy - s * 0.36f), Size(s * 0.48f, s * 0.7f),
                                  androidx.compose.ui.geometry.CornerRadius(s * 0.04f))
                }
            }
            for (l in 0 until 4) {
                drawLine(Color.Black.copy(alpha = 0.25f), Offset(cx - s * 0.16f, cy - s * 0.2f + l * s * 0.12f),
                         Offset(cx + s * 0.16f, cy - s * 0.2f + l * s * 0.12f), s * 0.03f, StrokeCap.Round)
            }
        }
    }
}

/** Aro de avance con el porcentaje adentro. */
@Composable
fun ProgressRing(fraction: Float, size: Dp, color: Color = Color.White, label: String? = null) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.11f
            val inset = stroke / 2
            val arc = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(label ?: "${(fraction * 100).toInt()} %", color = color, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelMedium)
    }
}

/** Reflejo que cruza la tarjeta cada 7 segundos (escalonado por tarjeta) y un borde de luz arriba. */
@Composable
private fun Sheen(index: Int) {
    val time = loop(7000, "brillo-$index")
    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        drawLine(Color.White.copy(alpha = 0.35f), Offset(size.width * 0.08f, 1f), Offset(size.width * 0.92f, 1f), 2f)
        val local = ((t * 7000f - index * 220f) % 7000f + 7000f) % 7000f / 1600f // 0..1 durante 1,6 s
        if (local > 1f) return@Canvas
        val x = -size.width * 0.5f + local * size.width * 2f
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                                      Offset(x - size.width * 0.25f, 0f), Offset(x + size.width * 0.25f, size.height)))
    }
}

/** Tarjeta moderna de una ruta (pestaña Rutas). */
@Composable
fun ModernRouteCard(info: RouteInfo, route: RouteData, score: GuideProgress.Score, read: Set<Int>, index: Int, onClick: () -> Unit) {
    val path = GuideProgress.path(info.id)
    val next = GuideProgress.next(route, path, read - RereadPlan.issues)
    val essential = route.essentialCount
    val essentialRead = androidx.compose.runtime.remember(route, read) { route.items.count { !it.isExtra && it.cvID in read } }
    val float = loop(5200, "flota-$index")
    Box(
        Modifier.fillMaxWidth().height(156.dp).appearIn(index).pressScale().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(info.color, info.color.copy(red = info.color.red * 0.55f, green = info.color.green * 0.55f,
                                                                                    blue = info.color.blue * 0.55f))))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
    ) {
        RouteEmblem(info.id, Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(118.dp)
            .graphicsLayer { translationY = (sin(float.value * 2 * PI) * 5).toFloat() * density })
        Column(Modifier.fillMaxSize().padding(16.dp).padding(end = 110.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(route.title, color = Color.White, style = titleStyle(MaterialTheme.typography.titleLarge).copy(shadow = null),
                     maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(info.subtitle, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall,
                     maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProgressRing(essentialRead.toFloat() / maxOf(essential, 1), 48.dp)
                Column(Modifier.padding(start = 10.dp)) {
                    Text("$essentialRead de $essential esenciales", color = Color.White, fontWeight = FontWeight.Bold,
                         style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    Text(when {
                        score.issues == 0 -> "Elegí por dónde empezar"
                        next != null -> "Seguí por: ${next.series.label} ${next.numbersText}"
                        else -> "¡Ruta completa!"
                    }, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Sheen(index)
    }
}

/** Encabezado moderno de la pantalla de una ruta: tarjeta grande con el dibujo flotando, aro, medallas y puntos. */
@Composable
fun ModernRouteHeader(route: RouteData, info: RouteInfo, eras: List<EraCount>, score: GuideProgress.Score, line: String) {
    val essentialRead = eras.sumOf { it.read }
    val essentialTotal = eras.sumOf { it.total }
    val float = loop(5200, "flota-cabeza")
    Box(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp).clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(info.color, info.color.copy(red = info.color.red * 0.5f, green = info.color.green * 0.5f,
                                                                                    blue = info.color.blue * 0.5f))))
            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(26.dp)),
    ) {
        RouteEmblem(info.id, Modifier.align(Alignment.TopEnd).padding(14.dp).size(120.dp)
            .graphicsLayer { translationY = (sin(float.value * 2 * PI) * 6).toFloat() * density })
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(info.subtitle.uppercase(), color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Black,
                 style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(end = 120.dp))
            Text(route.title, color = Color.White, style = titleStyle(MaterialTheme.typography.headlineMedium).copy(shadow = null),
                 modifier = Modifier.padding(end = 120.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                ProgressRing(essentialRead.toFloat() / maxOf(essentialTotal, 1), 64.dp)
                Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$essentialRead de $essentialTotal esenciales", color = Color.White, fontWeight = FontWeight.ExtraBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("🏅 ${score.medals + score.stories}/${score.eras + score.storyTotal}")
                        Chip("${score.points} pts")
                    }
                }
            }
            Text(line, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
        Sheen(0)
    }
}

@Composable
private fun Chip(text: String) {
    Text(text, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium,
         modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp))
}
