package com.comicunlimited.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Bienvenida de la primera vez (como Welcome.swift): qué hace la app, clave de Comic Vine,
 * Metron (opcional), Marvel (opcional) y listo. Se puede saltear cada cuenta.
 */
@Composable
fun WelcomeScreen(onFinish: (toLibrary: Boolean) -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var forward by rememberSaveable { mutableStateOf(true) }
    var cvKey by rememberSaveable { mutableStateOf("") }
    var metronUser by rememberSaveable { mutableStateOf("") }
    var metronPassword by rememberSaveable { mutableStateOf("") }
    // Los pasos: el de la cuenta aparece solo si esta versión trae el servidor común.
    val steps = remember { WelcomeStep.entries.filter { it != WelcomeStep.ACCOUNT || CommonServer.isSet } }
    val last = steps.lastIndex
    val current = steps[step.coerceIn(0, last)]

    fun go(delta: Int) {
        val next = step + delta
        if (next in 0..last) { forward = delta > 0; step = next }
    }

    // Consiguió la clave en la página de Comic Vine o de Metron: al cerrarla sigue sola con el paso siguiente.
    var connecting by remember { mutableStateOf<SignUpService?>(null) }
    LaunchedEffect(AccountSignUp.open) {
        if (AccountSignUp.open == null) when (connecting) {
            SignUpService.COMIC_VINE -> if (current == WelcomeStep.COMIC_VINE && Settings.hasComicVine) { cvKey = ""; go(1) }
            SignUpService.METRON -> if (current == WelcomeStep.METRON && Settings.hasMetron) { metronPassword = ""; go(1) }
            null -> Unit
        }
        connecting = AccountSignUp.open
    }

    val primaryTitle = when (current) {
        WelcomeStep.HELLO -> "Empezar"
        WelcomeStep.ACCOUNT -> if (Community.isLoggedIn) "Seguir" else null
        WelcomeStep.COMIC_VINE -> if (Settings.hasComicVine) "Seguir" else if (cvKey.isBlank()) "Conseguir mi clave" else "Guardar y seguir"
        WelcomeStep.METRON -> if (Settings.hasMetron) "Seguir" else if (metronUser.isBlank() && metronPassword.isEmpty()) "Conectar mi cuenta" else "Guardar y seguir"
        WelcomeStep.MARVEL -> "Seguir"
        WelcomeStep.DONE -> "Importar mis cómics"
    }
    val primaryEnabled = when (current) {
        // Escribió solo el usuario o solo la contraseña.
        WelcomeStep.METRON -> Settings.hasMetron || metronUser.isBlank() == metronPassword.isEmpty()
        else -> true
    }
    val secondaryTitle = when (current) {
        WelcomeStep.ACCOUNT -> if (Community.isLoggedIn) null else "Ahora no"
        WelcomeStep.COMIC_VINE -> if (Settings.hasComicVine) null else "Ahora no"
        WelcomeStep.METRON -> if (Settings.hasMetron) null else "Saltar"
        WelcomeStep.DONE -> "Ir al Inicio"
        else -> null
    }

    Surface(color = AppColors.paper, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            // Arriba: volver y los puntitos de avance.
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) {
                    IconButton(onClick = { go(-1) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = AppColors.ink)
                    }
                } else {
                    Spacer(Modifier.width(48.dp))
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0..last) {
                        Box(Modifier.size(if (i == step) 10.dp else 7.dp).clip(CircleShape)
                            .background(if (i <= step) AppColors.accent else AppColors.line))
                    }
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val sign = if (forward) 1 else -1
                    slideInHorizontally { it * sign } togetherWith slideOutHorizontally { -it * sign }
                },
                label = "paso",
                modifier = Modifier.weight(1f),
            ) { shown ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 8.dp),
                       verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    when (steps[shown.coerceIn(0, last)]) {
                        WelcomeStep.HELLO -> HelloPage()
                        WelcomeStep.ACCOUNT -> AccountPage { go(1) }
                        WelcomeStep.COMIC_VINE -> ComicVinePage(cvKey) { cvKey = it }
                        WelcomeStep.METRON -> MetronPage(metronUser, metronPassword, { metronUser = it }, { metronPassword = it })
                        WelcomeStep.MARVEL -> MarvelPage()
                        WelcomeStep.DONE -> DonePage()
                    }
                }
            }

            // Abajo: botón principal y, a veces, uno para saltear.
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp)) {
                if (primaryTitle != null) PrimaryButton(primaryTitle, enabled = primaryEnabled) {
                    when {
                        // Sin nada escrito, el botón abre la página para conseguir la clave (AccountSignUp.kt).
                        current == WelcomeStep.COMIC_VINE && !Settings.hasComicVine && cvKey.isBlank() -> { AccountSignUp.open = SignUpService.COMIC_VINE; return@PrimaryButton }
                        current == WelcomeStep.METRON && !Settings.hasMetron && metronUser.isBlank() -> { AccountSignUp.open = SignUpService.METRON; return@PrimaryButton }
                        current == WelcomeStep.COMIC_VINE && !Settings.hasComicVine -> { Settings.saveComicVineKey(cvKey); cvKey = "" }
                        current == WelcomeStep.METRON && !Settings.hasMetron -> { Settings.saveMetron(metronUser, metronPassword); metronPassword = "" }
                        step == last -> { onFinish(true); return@PrimaryButton }
                    }
                    go(1)
                }
                if (secondaryTitle != null) {
                    TextButton(onClick = { if (step == last) onFinish(false) else go(1) },
                               modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(secondaryTitle, color = AppColors.ink2, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private enum class WelcomeStep { HELLO, ACCOUNT, COMIC_VINE, METRON, MARVEL, DONE }

@Composable
private fun AccountPage(onDone: () -> Unit) {
    Header(Icons.Filled.Person, "Tu cuenta", "Guarda lo que leíste, tus listas y puntajes para cuando cambies de teléfono, y te deja entrar a comunidades con tus amigos. Es gratis y opcional.")
    when {
        !Community.isLoggedIn -> CommunityLoginCard(welcome = true, onDone = onDone)
        else -> {
            Saved("Entraste como @${Community.me?.username ?: Community.email}")
            if (AccountProgress.status == AccountProgress.Status.WORKING) Text("Trayendo tu progreso…", color = AppColors.ink2)
        }
    }
}

@Composable
private fun HelloPage() {
    Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) { WelcomeLogo(96.dp) }
    Text("Te damos la bienvenida a Cómic Unlimited", style = MaterialTheme.typography.headlineLarge,
         fontWeight = FontWeight.Black, color = AppColors.ink)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Feature(Icons.AutoMirrored.Filled.MenuBook, "Leé tus cómics", "Importá tus archivos (.cbz, .cbr, .cb7 o PDF) y leelos con zoom a la viñeta.")
        Feature(Icons.Filled.CalendarMonth, "Enterate qué sale", "Lanzamientos de cada semana, con fichas, portadas y autores.")
        Feature(Icons.Filled.Map, "Rutas de lectura", "¿No sabés por dónde empezar? Seguí un camino paso a paso.")
        Feature(Icons.Filled.Forum, "Comunidad", "Comentarios y puntajes con tus amigos.")
    }
    Text("Antes de empezar, vamos a conectar un par de cuentas gratis. Son 2 minutos y todo se puede saltear.",
         color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ComicVinePage(key: String, onKey: (String) -> Unit) {
    var pasting by rememberSaveable { mutableStateOf(false) }
    Header(Icons.Filled.Key, "Tu clave de Comic Vine",
           "Comic Vine es una enciclopedia de cómics gratuita. La app la usa para las portadas, las fichas y el buscador. Cada persona necesita su propia clave (es gratis).")
    if (Settings.hasComicVine) {
        Saved("Clave guardada")
    } else {
        Card {
            Numbered(1, "Tocá «Conseguir mi clave». Se abre la página de Comic Vine acá adentro.")
            Numbered(2, "Creá tu cuenta gratis, o entrá si ya tenés una.")
            Numbered(3, "Listo: la app encuentra tu clave y la guarda sola.")
        }
        if (pasting || key.isNotEmpty()) {
            ComicVineKeyField(key, onKey)
        } else {
            TextButton(onClick = { pasting = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Ya tengo mi clave", color = AppColors.accent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MetronPage(user: String, password: String, onUser: (String) -> Unit, onPassword: (String) -> Unit) {
    var typing by rememberSaveable { mutableStateOf(false) }
    Header(Icons.Filled.CalendarMonth, "Metron (opcional)",
           "Otra base de datos de cómics, también gratis. Con tu cuenta, Próximos muestra lo que sale cada semana y Inicio arma filas por género.")
    if (Settings.hasMetron) {
        Saved(Settings.metronLabel)
    } else {
        Card {
            Numbered(1, "Tocá «Conectar mi cuenta». Se abre la página de Metron acá adentro.")
            Numbered(2, "Creá tu cuenta gratis (te mandan un mail para confirmarla), o entrá si ya tenés una.")
            Numbered(3, "Listo: la app crea tu clave y la guarda sola, sin tu contraseña.")
        }
        if (typing || user.isNotEmpty() || password.isNotEmpty()) {
            MetronFields(user, password, onUser, onPassword)
            Text("Queda guardada solo en este teléfono. Conviene usar una contraseña que no uses en otros sitios.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        } else {
            TextButton(onClick = { typing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Prefiero escribir usuario y contraseña", color = AppColors.accent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MarvelPage() {
    Header(Icons.AutoMirrored.Filled.MenuBook, "Marvel Comics (opcional)",
           "Si tenés suscripción a Marvel Comics (Marvel Unlimited), podés leer esos cómics adentro de esta app, con tu cuenta. Viene apagado.")
    Card {
        MarvelToggle()
        Text("Antes de prenderlo te mostramos un aviso. Si no tenés suscripción, dejalo apagado.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DonePage() {
    Header(Icons.Filled.Verified, "¡Listo!",
           "Para empezar, importá tus cómics a la Biblioteca: desde la carpeta de Descargas, Google Drive o cualquier carpeta del teléfono.")
    Card {
        if (CommonServer.isSet) Status("Tu cuenta", Community.isLoggedIn)
        Status("Comic Vine", Settings.hasComicVine)
        Status("Metron", Settings.hasMetron)
        Status("Marvel Comics", Settings.marvelEnabled)
    }
    Text("Todo esto se cambia cuando quieras en Perfil → Configuración → Cuentas.",
         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
}

// MARK: piezas

@Composable
private fun Feature(icon: ImageVector, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, contentDescription = null, tint = AppColors.accent, modifier = Modifier.size(28.dp))
        Column {
            Text(title, color = AppColors.ink, fontWeight = FontWeight.Bold)
            Text(text, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Header(icon: ImageVector, title: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = AppColors.accent, modifier = Modifier.padding(top = 12.dp).size(40.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = AppColors.ink)
        Text(text, color = AppColors.ink2)
    }
}

@Composable
private fun Numbered(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(AppColors.accent), contentAlignment = Alignment.Center) {
            Text("$n", color = AppColors.onAccent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelMedium)
        }
        Text(text, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Saved(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AppColors.accent)
        Text(text, color = AppColors.ink, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Status(name: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, contentDescription = null,
             tint = if (ok) AppColors.accent else AppColors.ink2)
        Text(name, color = AppColors.ink, modifier = Modifier.weight(1f))
        Text(if (ok) "Listo" else "Sin conectar", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}

/** El logo de la app dibujado con código: tres viñetas inclinadas con degradado (como el ícono). */
@Composable
fun WelcomeLogo(size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val radius = CornerRadius(w * 0.18f)
        drawRoundRect(Brush.linearGradient(listOf(Color(0xFF23202E), Color(0xFF0E0D14))), cornerRadius = radius)
        rotate(-6f) {
            val gap = w * 0.05f
            val left = w * 0.16f
            val top = h * 0.18f
            val full = w * 0.68f
            val half = (full - gap) / 2
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFF3D8B), Color(0xFFFF7A59)), Offset(left, top), Offset(left + full, top + half)),
                          Offset(left, top), Size(full, half * 0.9f), CornerRadius(w * 0.05f))
            val y2 = top + half * 0.9f + gap
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFF6D3FE0))),
                          Offset(left, y2), Size(half, h * 0.82f - y2), CornerRadius(w * 0.05f))
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF2563EB)), Offset(left + half + gap, y2), Offset(left + full, h * 0.82f)),
                          Offset(left + half + gap, y2), Size(half, h * 0.82f - y2), CornerRadius(w * 0.05f))
        }
    }
}
