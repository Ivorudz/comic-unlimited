package com.comicunlimited.app

import android.provider.Settings as SystemSettings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

// Personalizar (como Appearance.swift y ModernStyle.swift del iPhone): letra de los títulos, Estilo moderno
// y qué filas se ven en Inicio y en qué orden. Mismas claves que el iPhone (`appearance.*`).

enum class TitleFont(val raw: String, val label: String) { COMIC("comic", "Cómic"), CLASSIC("classic", "Clásica") }

enum class HomeSection(val raw: String, val label: String) {
    CONTINUE("continueReading", "Seguir leyendo"),
    RECENT("recent", "Recién salidos"),
    FOR_YOU("forYou", "Para vos"),
    MY_SERIES("mySeries", "De tus series"),
    NEW_SERIES("newSeries", "Series nuevas"),
    GENRES("genres", "Géneros"),
    PUBLISHERS("publishers", "Editoriales"),
}

object Appearance {
    var titleFont by mutableStateOf(TitleFont.COMIC); private set
    /** Estilo moderno (fondo de colores en movimiento, vidrio, animaciones). Prendido de entrada, como en el iPhone. */
    var modern by mutableStateOf(true); private set
    val homeOrder = mutableStateListOf<HomeSection>()
    val homeHidden = mutableStateListOf<HomeSection>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val p = Settings.prefs
        titleFont = TitleFont.entries.firstOrNull { it.raw == p.getString("appearance.titleStyle", null) } ?: TitleFont.COMIC
        modern = p.getBoolean("appearance.modernRoutes", true)
        val order = (p.getString("appearance.homeOrder", null) ?: "").split(",").mapNotNull { r -> HomeSection.entries.firstOrNull { it.raw == r } }
        homeOrder.clear()
        homeOrder += order.distinct()
        HomeSection.entries.forEach { if (it !in homeOrder) homeOrder += it } // las nuevas van al final
        homeHidden.clear()
        homeHidden += (p.getString("appearance.homeHidden", null) ?: "").split(",").mapNotNull { r -> HomeSection.entries.firstOrNull { it.raw == r } }
    }

    fun changeTitleFont(v: TitleFont) { load(); titleFont = v; Settings.prefs.edit().putString("appearance.titleStyle", v.raw).apply() }
    fun changeModern(v: Boolean) { load(); modern = v; Settings.prefs.edit().putBoolean("appearance.modernRoutes", v).apply() }

    fun isVisible(s: HomeSection): Boolean { load(); return s !in homeHidden }
    val visibleHome: List<HomeSection> get() { load(); return homeOrder.filter { it !in homeHidden } }

    fun setVisible(s: HomeSection, on: Boolean) {
        load()
        if (on) homeHidden.remove(s) else if (s !in homeHidden) homeHidden += s
        saveHome()
    }

    fun move(s: HomeSection, step: Int) {
        load()
        val i = homeOrder.indexOf(s)
        val j = i + step
        if (i < 0 || j !in homeOrder.indices) return
        homeOrder.removeAt(i)
        homeOrder.add(j, s)
        saveHome()
    }

    fun resetHome() {
        load()
        homeOrder.clear(); homeOrder += HomeSection.entries
        homeHidden.clear()
        saveHome()
    }

    private fun saveHome() {
        Settings.prefs.edit()
            .putString("appearance.homeOrder", homeOrder.joinToString(",") { it.raw })
            .putString("appearance.homeHidden", homeHidden.joinToString(",") { it.raw })
            .apply()
    }
}

/** Estilo de los títulos grandes: "Cómic" = letra muy gruesa y ancha con una sombra corrida de color; "Clásica" = normal. */
@Composable
fun titleStyle(base: TextStyle): TextStyle {
    Appearance.load()
    return if (Appearance.titleFont == TitleFont.COMIC) base.copy(
        fontWeight = FontWeight.Black,
        textGeometricTransform = TextGeometricTransform(scaleX = 1.1f),
        shadow = Shadow(AppColors.current.cyan.copy(alpha = 0.55f), Offset(3f, 3f), 0f),
    ) else base.copy(fontWeight = FontWeight.Bold)
}

/** "Quitar animaciones" del teléfono (Accesibilidad): con eso prendido, todo queda quieto. */
@Composable
fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching { SystemSettings.Global.getFloat(context.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            .getOrDefault(false)
    }
}

// MARK: - Piezas del Estilo moderno

/**
 * Fondo moderno: manchas grandes y difusas del color principal y celeste que se mueven despacio
 * (como `ModernScreenBackground` del iPhone). Con el estilo apagado, el fondo liso de siempre.
 */
@Composable
fun ModernBackground(tint: Color? = null, content: @Composable BoxScope.() -> Unit) {
    Appearance.load()
    if (!Appearance.modern) { Box(Modifier.fillMaxSize(), content = content); return }
    val main = tint ?: AppColors.accent
    val cyan = AppColors.current.cyan
    val dark = AppColors.current.dark
    val still = reduceMotion()
    // El tiempo se lee solo al dibujar: así no se vuelve a armar la pantalla en cada cuadro.
    val time: androidx.compose.runtime.State<Float> = if (still) remember { mutableStateOf(0f) } else {
        val transition = rememberInfiniteTransition(label = "fondo")
        transition.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Restart),
                                label = "t")
    }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val a = if (dark) 0.30f else 0.20f
            fun blob(color: Color, cx: Float, cy: Float, r: Float) {
                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = a), color.copy(alpha = 0f)), Offset(cx, cy), r), r, Offset(cx, cy))
            }
            val w = size.width
            val h = size.height
            blob(main, w * (0.15f + 0.12f * cos(t)), h * (0.10f + 0.05f * sin(t)), w * 0.75f)
            blob(cyan, w * (0.95f + 0.10f * sin(t * 1.3f)), h * (0.35f + 0.08f * cos(t)), w * 0.70f)
            blob(main, w * (0.30f + 0.15f * sin(t * 0.8f)), h * (0.80f + 0.06f * cos(t * 1.1f)), w * 0.65f)
        }
        content()
    }
}

/** Colores de "vidrio" para tarjetas con el Estilo moderno. */
@Composable
fun cardColor(): Color = if (Appearance.modern) AppColors.card.copy(alpha = if (AppColors.current.dark) 0.62f else 0.74f) else AppColors.card

@Composable
fun cardBorder(): BorderStroke = if (Appearance.modern) BorderStroke(
    1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = if (AppColors.current.dark) 0.22f else 0.85f),
                                      AppColors.accent.copy(alpha = 0.25f), AppColors.line.copy(alpha = 0.4f))),
) else BorderStroke(1.dp, AppColors.line)

/** Se achica un poco al apretar (tarjetas con tapa), sin quitarle el toque a lo de adentro. */
fun Modifier.pressScale(): Modifier = composed {
    Appearance.load()
    if (!Appearance.modern) return@composed this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, tween(140), label = "press")
    this.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            pressed = true
            waitForUpOrCancellation()
            pressed = false
        }
    }.graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Entrada escalonada (aparece y sube un poco), como `AppearIn` del iPhone. */
fun Modifier.appearIn(index: Int): Modifier = composed {
    Appearance.load()
    if (!Appearance.modern || reduceMotion()) return@composed this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay((index * 60L).coerceAtMost(420))
        progress.animateTo(1f, tween(380))
    }
    this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 24.dp.toPx()
    }
}

// MARK: - Personalizar → Inicio

@Composable
fun HomeOrderScreen() {
    Appearance.load()
    Page("Inicio") {
        item {
            Text("Elegí qué filas ver en Inicio y en qué orden. Las que apagues no se ven (y no gastan consultas).",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
        }
        itemsIndexed(Appearance.homeOrder.toList(), key = { _, s -> s.raw }) { index, s ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Column(Modifier.weight(1f)) {
                    SwitchLine(s.label, Appearance.isVisible(s)) { Appearance.setVisible(s, it) }
                }
                IconButton(onClick = { Appearance.move(s, -1) }, enabled = index > 0) {
                    Icon(Icons.Filled.KeyboardArrowUp, "Subir", tint = if (index > 0) AppColors.ink else AppColors.line)
                }
                IconButton(onClick = { Appearance.move(s, 1) }, enabled = index < Appearance.homeOrder.lastIndex) {
                    Icon(Icons.Filled.KeyboardArrowDown, "Bajar", tint = if (index < Appearance.homeOrder.lastIndex) AppColors.ink else AppColors.line)
                }
            }
            Divider()
        }
        item {
            TextButton(onClick = { Appearance.resetHome() }, modifier = Modifier.padding(top = 10.dp)) {
                Text("Volver al orden de fábrica", color = AppColors.accent)
            }
        }
    }
}
