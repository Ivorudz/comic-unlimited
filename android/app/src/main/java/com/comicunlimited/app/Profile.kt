package com.comicunlimited.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Pestaña Perfil (0.11): tu encabezado (comunidad y nivel de Rutas), números del año, accesos (Estadísticas, Medallas,
 * Mis comentarios, Historial, Tu año en cómics), favoritos y tus listas en filas de tapas. La Configuración está aparte,
 * en el engranaje de arriba (SettingsScreens.kt).
 */
@Composable
fun ProfileScreen() {
    var editingFavorites by remember { mutableStateOf(false) }
    val stats = ReadingStats.current()
    val year = ReadingStats.thisYear
    val goal = ReadingGoal.goal()
    val score = GuideProgress.total(GuideProgress.readSet())
    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScroll(Tab.PERFIL)).padding(vertical = 16.dp)) {
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BigTitle("Perfil", Modifier.weight(1f))
                IconButton(onClick = { Nav.push(Route.Configuration) }) {
                    Icon(Icons.Filled.Settings, "Configuración", tint = AppColors.ink)
                }
            }
            ProfileHeader(score)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { Nav.push(Route.Stats) }) {
                StatBox(ReadingStats.number(stats.reads(year).size), "Leídos en $year", Modifier.weight(1f),
                        detail = if (goal > 0) "Meta: $goal" else null)
                StatBox(ReadingStats.number(stats.pages(year)), "Páginas", Modifier.weight(1f))
                StatBox(ReadingStats.hoursText(stats.seconds(year)), "Horas", Modifier.weight(1f))
                StatBox("${stats.currentStreak}", "Días seguidos", Modifier.weight(1f))
            }
            val reviews = RealLibrary.reviews.size
            val shortcuts = listOf(
                Triple(Icons.Filled.BarChart, "Estadísticas", Route.Stats as Route),
                Triple(Icons.Filled.EmojiEvents, "Medallas", Route.MedalList),
                Triple(Icons.Filled.ChatBubble, if (reviews > 0) "Mis comentarios ($reviews)" else "Mis comentarios", Route.MyReviews),
                Triple(Icons.Filled.History, "Historial", Route.ReadingHistory),
                Triple(Icons.Filled.AutoAwesome, "Tu año en cómics", Route.YearReview),
            )
            shortcuts.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (icon, title, route) -> Shortcut(icon, title, Modifier.weight(1f)) { Nav.push(route) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            FavoritesShowcase { editingFavorites = true }
        }
        val entries = RealLibrary.entries.values.sortedByDescending { it.updated }
        listOf(ReadStatus.READING, ReadStatus.WANT, ReadStatus.READ).forEach { status ->
            val items = entries.filter { it.status == status }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${status.listTitle} · ${items.size}", color = AppColors.ink, fontWeight = FontWeight.Bold,
                     style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) AccentLink("Ver todo") { Nav.push(Route.ProfileList(status)) }
            }
            if (items.isEmpty()) {
                Text(when (status) {
                    ReadStatus.READING -> "No tenés cómics en Leyendo. Abrí la ficha de un cómic o de una serie y tocá Leyendo."
                    ReadStatus.WANT -> "Tu lista de pendientes está vacía. En la ficha de un cómic, tocá Quiero leer."
                    ReadStatus.READ -> "Cuando marques un cómic como Leído (o le pongas estrellas), va a aparecer acá."
                }, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 18.dp))
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
                    items(items.take(20), key = { it.key }) { e ->
                        val subtitle = when (e.kind) {
                            EntryKind.SERIES -> "Serie"
                            EntryKind.ARC -> "Arco"
                            EntryKind.ISSUE -> e.rating?.let { "★".repeat(it) }
                                ?: e.thumbs?.let { if (it < 0) "👎" else if (it == 1) "👍" else "👍👍" }
                        }
                        CoverCard(e.coverURL, e.title, subtitle, Settings.coverSize.cardWidth.dp) { openEntry(e) }
                    }
                }
            }
        }
        Text((if (AccountProgress.isOn) "Tus listas, puntajes y estadísticas se guardan en tu cuenta." else "Tus listas, puntajes y estadísticas quedan guardados solo en este teléfono.") + " Datos y portadas: Comic Vine. Las portadas pertenecen a sus editoriales.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 26.dp))
    }
    if (editingFavorites) FavoritesEditor { editingFavorites = false }
}

@Composable
private fun Shortcut(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 54.dp).clip(RoundedCornerShape(12.dp)).background(cardColor())
            .border(cardBorder(), RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = AppColors.accent, modifier = Modifier.size(22.dp))
        Text(title, color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
             maxLines = 2, modifier = Modifier.padding(start = 10.dp))
    }
}

/** Arriba del Perfil: tu perfil de la comunidad (si entraste) y tu nivel de Rutas. */
@Composable
private fun ProfileHeader(score: GuideProgress.Score) {
    val me = Community.me
    val featured = FeaturedMedal.medal(Medals.all(ReadingStats.current(), score))
    if (Community.isLoggedIn && me != null) LaunchedEffect(me.id) { Community.loadMe(); Community.loadFriends() }
    Card {
        if (Community.isLoggedIn && me != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { Nav.push(Route.EditProfile) }) {
                AvatarView(me, 60.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(me.name, color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                    val n = Community.friends.size
                    Text("@${me.username} · $n ${if (n == 1) "amigo" else "amigos"}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    me.bio?.takeIf { it.isNotEmpty() }?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                }
                featured?.let { Box(Modifier.padding(end = 10.dp)) { MedalBadge(it, 50.dp) } }
                Text("Editar", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(60.dp).clip(CircleShape).background(AppColors.chip), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Person, null, tint = AppColors.ink2, modifier = Modifier.size(30.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Tu perfil", color = AppColors.ink, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                    Text("Entrá a la pestaña Comunidad para tener nombre, foto y amigos.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                featured?.let { MedalBadge(it, 50.dp) }
            }
        }
        val level = GuideProgress.level(score.points)
        Row(Modifier.clip(CircleShape).background(AppColors.accent).clickable { Nav.push(Route.MedalList) }.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Map, null, tint = AppColors.onAccent, modifier = Modifier.size(16.dp))
            Text("Nivel ${level.index + 1} · ${level.name} · ${ReadingStats.number(score.points)} pts", color = AppColors.onAccent,
                 fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Abre la ficha de algo de tus listas (los números de Metron se guardan con número negativo). */
fun openEntry(e: RealEntry) {
    when (e.kind) {
        EntryKind.ISSUE -> Nav.push(if (e.id < 0) Route.MetronIssue(-e.id) else Route.Issue(e.id, e.title))
        EntryKind.SERIES -> Nav.push(Route.Series(e.id, e.title))
        EntryKind.ARC -> Nav.push(Route.Arc(e.id, e.title))
    }
}

@Composable
fun SwitchLine(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Text(text, color = AppColors.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange,
               colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent, checkedThumbColor = AppColors.onAccent))
    }
}

// MARK: Cuentas

@Composable
fun AccountsScreen() {
    var typingMetron by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var cvKey by rememberSaveable { mutableStateOf("") }
    var cvResult by remember { mutableStateOf<String?>(null) }
    var metronUser by rememberSaveable { mutableStateOf(Settings.metronUser) }
    var metronPassword by rememberSaveable { mutableStateOf("") }
    var metronResult by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 18.dp, vertical = 8.dp),
           verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("Comic Vine")
        Card {
            if (Settings.hasComicVine) {
                Text("Clave guardada (termina en …${Settings.comicVineKey.takeLast(4)})", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Probar", modifier = Modifier.weight(1f)) {
                        cvResult = "Probando…"
                        scope.launch { cvResult = AccountCheck.comicVine(Settings.comicVineKey) }
                    }
                    SecondaryButton("Borrar", modifier = Modifier.weight(1f)) { Settings.saveComicVineKey(""); cvResult = null }
                }
            } else {
                Text("Hace falta para las portadas, las fichas y el buscador. Es gratis.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodyMedium)
                PrimaryButton("Conseguir mi clave") { AccountSignUp.open = SignUpService.COMIC_VINE }
                Text("Creá tu cuenta gratis o entrá acá mismo: la app guarda tu clave sola. Si ya la tenés, pegala abajo.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                ComicVineKeyField(cvKey) { cvKey = it }
                PrimaryButton("Guardar", enabled = cvKey.isNotBlank()) {
                    Settings.saveComicVineKey(cvKey)
                    cvKey = ""
                    cvResult = "Probando…"
                    scope.launch { cvResult = AccountCheck.comicVine(Settings.comicVineKey) }
                }
            }
            cvResult?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
        }

        SectionTitle("Metron")
        Card {
            if (Settings.hasMetron) {
                Text(Settings.metronLabel, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Probar", modifier = Modifier.weight(1f)) {
                        metronResult = "Probando…"
                        scope.launch { metronResult = AccountCheck.metron() }
                    }
                    SecondaryButton("Cerrar sesión", modifier = Modifier.weight(1f)) {
                        Settings.saveMetron("", ""); metronUser = ""; metronResult = null
                    }
                }
            } else {
                Text("Opcional: Próximos (lo que sale cada semana) y filas por género.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodyMedium)
                PrimaryButton("Conectar mi cuenta") { metronResult = null; AccountSignUp.open = SignUpService.METRON }
                Text("Creá tu cuenta gratis o entrá acá mismo: la app guarda tu clave sola, sin tu contraseña.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                if (typingMetron) {
                    MetronFields(metronUser, metronPassword, { metronUser = it }, { metronPassword = it })
                    PrimaryButton("Guardar", enabled = metronUser.isNotBlank() && metronPassword.isNotEmpty()) {
                        Settings.saveMetron(metronUser, metronPassword)
                        metronPassword = ""
                        metronResult = "Probando…"
                        scope.launch { metronResult = AccountCheck.metron() }
                    }
                    Text("La contraseña queda guardada solo en este teléfono, cifrada.", color = AppColors.ink2,
                         style = MaterialTheme.typography.bodySmall)
                } else {
                    TextButton(onClick = { typingMetron = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Prefiero escribir usuario y contraseña", color = AppColors.accent)
                    }
                }
            }
            metronResult?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
        }

        SectionTitle("Marvel Comics")
        Card {
            Text("Opcional. Si tenés suscripción a Marvel Comics, leé esos cómics adentro de la app (botón \"Leer en Marvel Comics\" de cada ficha): la app entra sola a tu cuenta y busca cada cómic la primera vez.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            MarvelToggle()
            if (Settings.marvelEnabled) MarvelAccountFields()
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
fun ComicVineKeyField(key: String, onKey: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = key, onValueChange = onKey, singleLine = true,
            placeholder = { Text("Pegá tu clave acá") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            colors = fieldColors(),
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = { clipboard.getText()?.text?.let { onKey(it.trim()) } },
                       shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, AppColors.line),
                       modifier = Modifier.heightIn(min = 54.dp)) {
            Text("Pegar", color = AppColors.ink, fontWeight = FontWeight.Bold)
        }
    }
    val trimmed = key.trim()
    if (trimmed.isNotEmpty() && trimmed.length != 40) {
        Text("Las claves de Comic Vine tienen 40 letras y números (esta tiene ${trimmed.length}). Revisá que esté completa.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun MetronFields(user: String, password: String, onUser: (String) -> Unit, onPassword: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = user, onValueChange = onUser, singleLine = true,
                          label = { Text("Usuario de Metron") }, colors = fieldColors(),
                          keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                          modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = password, onValueChange = onPassword, singleLine = true,
                          label = { Text("Contraseña de Metron") }, colors = fieldColors(),
                          visualTransformation = PasswordVisualTransformation(),
                          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                          modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.accent, unfocusedBorderColor = AppColors.line,
    focusedTextColor = AppColors.ink, unfocusedTextColor = AppColors.ink, cursorColor = AppColors.accent,
    focusedLabelColor = AppColors.accent, unfocusedLabelColor = AppColors.ink2,
    focusedContainerColor = AppColors.card, unfocusedContainerColor = AppColors.card,
)

/** Cómo entra la app a tu cuenta de Marvel Comics: con Google o con mail y contraseña de WEBTOON. */
@Composable
private fun MarvelAccountFields() {
    MarvelAccount.load()
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var saved by remember { mutableStateOf(MarvelAccount.isSet) }
    SwitchLine("Entrar con Google", MarvelAccount.useGoogle) { MarvelAccount.changeUseGoogle(it) }
    Text(if (MarvelAccount.useGoogle) "La app toca \"Get Started\" y \"Continue with Google\" sola, con la cuenta de Google que la página ya recuerde. No hace falta poner contraseña acá."
         else "La app toca \"Log in with Another Account\" y completa tu mail y contraseña de WEBTOON (solo en páginas de inicio de sesión de Marvel Comics, WEBTOON o Disney).",
         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    if (MarvelAccount.useGoogle) return
    if (saved) {
        Text("Guardada: ${MarvelAccount.email}", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
        AccentLink("Quitar cuenta de Marvel Comics") { MarvelAccount.forget(); saved = false }
    } else {
        OutlinedTextField(value = email, onValueChange = { email = it }, singleLine = true,
                          label = { Text("Mail de Marvel Comics") }, colors = fieldColors(),
                          keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
                          modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = password, onValueChange = { password = it }, singleLine = true,
                          label = { Text("Contraseña de Marvel Comics") }, colors = fieldColors(),
                          visualTransformation = PasswordVisualTransformation(),
                          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                          modifier = Modifier.fillMaxWidth())
        PrimaryButton("Guardar", enabled = email.isNotBlank() && password.isNotEmpty()) {
            MarvelAccount.save(email, password)
            password = ""
            saved = MarvelAccount.isSet
        }
        Text("La contraseña queda guardada solo en este teléfono, cifrada.", color = AppColors.ink2,
             style = MaterialTheme.typography.bodySmall)
    }
}

/** Interruptor de Marvel Comics: antes de prenderlo muestra el aviso (igual que en el iPhone). */
@Composable
fun MarvelToggle() {
    var asking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Leer en Marvel Comics", color = AppColors.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Switch(
            checked = Settings.marvelEnabled,
            onCheckedChange = { on -> if (on) asking = true else Settings.setMarvel(false) },
            colors = SwitchDefaults.colors(checkedTrackColor = AppColors.accent, checkedThumbColor = AppColors.onAccent),
        )
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Antes de prenderlo") },
            text = { Text(MARVEL_WARNING) },
            confirmButton = { TextButton(onClick = { Settings.setMarvel(true); asking = false }) { Text("Entiendo, prender") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancelar") } },
        )
    }
}

const val MARVEL_WARNING = "Necesitás tu propia cuenta de Marvel Comics con suscripción. La página de Marvel solo deja leer en computadora, así que la app se presenta como una computadora y entra sola a tu cuenta. Marvel no lo ofrece oficialmente y podría no permitirlo: usalo solo para uso personal y bajo tu responsabilidad. Se apaga cuando quieras en Perfil → Configuración → Cuentas."

// MARK: Personalizar

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp)) {
        SectionTitle("Color principal")
        Card {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Accent.entries.forEach { accent ->
                    val color = Color(if (AppColors.current.dark) accent.dark else accent.light)
                    val selected = Settings.accent == accent
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                           modifier = Modifier.width(64.dp).clickable { Settings.chooseAccent(accent) }) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(color)
                                .border(if (selected) 3.dp else 0.dp, AppColors.ink, CircleShape),
                            contentAlignment = Alignment.Center) {
                            if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = AppColors.onAccent)
                        }
                        Text(accent.label, color = AppColors.ink, style = MaterialTheme.typography.labelSmall,
                             modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        SectionTitle("Modo")
        Card {
            ChoiceChips(ColorMode.entries, Settings.colorMode, { it.label }) { Settings.chooseColorMode(it) }
            Text("Automático sigue el modo del teléfono.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        Appearance.load()
        SectionTitle("Letra de los títulos")
        Card {
            ChoiceChips(TitleFont.entries, Appearance.titleFont, { it.label }) { Appearance.changeTitleFont(it) }
            Text("Cómic Unlimited", style = titleStyle(MaterialTheme.typography.headlineMedium), color = AppColors.ink,
                 modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        SectionTitle("Estilo")
        Card {
            SwitchLine("Estilo moderno", Appearance.modern) { Appearance.changeModern(it) }
            Text("Rutas, Inicio y Biblioteca con fondo de colores en movimiento, vidrio, sombras y animaciones. Apagalo para volver al estilo anterior.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        SectionTitle("Inicio")
        SettingsRow(Icons.Filled.Reorder, "Filas de Inicio", "Elegí qué filas ver en Inicio y en qué orden.") { Nav.push(Route.HomeOrder) }
        SectionTitle("Tamaño de portadas")
        Card {
            ChoiceChips(CoverSize.entries, Settings.coverSize, { it.label }) { Settings.chooseCoverSize(it) }
            Text("En Inicio y en las grillas de la Biblioteca.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        SectionTitle("Avance en Seguir leyendo")
        Card {
            ChoiceChips(ProgressText.entries, Settings.progressText, { it.label }) { Settings.chooseProgressText(it) }
        }
        SectionTitle("Portadas guardadas")
        Card {
            var size by remember { mutableStateOf(RemoteImages.sizeText()) }
            Text("Las portadas de Comic Vine y Metron quedan guardadas un tiempo (como en un navegador) y ocupan $size. Se borran solas a los 30 días.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            SecondaryButton("Borrar portadas guardadas") { RemoteImages.clear(); size = RemoteImages.sizeText() }
            Text("Las tapas de tus archivos ocupan ${CoverCache.sizeText()} y se vuelven a armar solas.", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.size(24.dp))
    }
}
