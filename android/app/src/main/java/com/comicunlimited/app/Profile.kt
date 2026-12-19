package com.comicunlimited.app

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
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

/** Pestaña Perfil. Por ahora: Configuración (Cuentas, Personalizar, ver la bienvenida). */
@Composable
fun ProfileScreen() {
    var page by rememberSaveable { mutableStateOf("perfil") }
    BackHandler(enabled = page != "perfil") { page = "perfil" }

    when (page) {
        "cuentas" -> Column(Modifier.fillMaxSize()) {
            BackBar("Cuentas") { page = "perfil" }
            AccountsScreen()
        }
        "personalizar" -> Column(Modifier.fillMaxSize()) {
            BackBar("Personalizar") { page = "perfil" }
            AppearanceScreen()
        }
        else -> ProfileMain(open = { page = it })
    }
}

@Composable
private fun ProfileMain(open: (String) -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
           verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BigTitle("Perfil")
        Text("Tus listas, comentarios e historial llegan en las próximas etapas.", color = AppColors.ink2,
             style = MaterialTheme.typography.bodyMedium)
        SectionTitle("Configuración")
        SettingsRow(Icons.Filled.Key, "Cuentas", "Comic Vine, Metron y Marvel Comics") { open("cuentas") }
        SettingsRow(Icons.Filled.Palette, "Personalizar", "Color principal y modo claro u oscuro") { open("personalizar") }
        SettingsRow(Icons.Filled.WavingHand, "Ver la bienvenida otra vez") { Settings.setWelcome(false) }
        Text("Cómic Unlimited para Android · versión $version", color = AppColors.ink2,
             style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 18.dp))
    }
}

// MARK: Cuentas

@Composable
fun AccountsScreen() {
    val uri = LocalUriHandler.current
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
                SecondaryButton("Conseguir mi clave", Icons.Filled.OpenInBrowser) { uri.openUri("https://comicvine.gamespot.com/api/") }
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
                Text("Conectado como ${Settings.metronUser}", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Probar", modifier = Modifier.weight(1f)) {
                        metronResult = "Probando…"
                        scope.launch { metronResult = AccountCheck.metron(Settings.metronUser, Settings.metronPassword) }
                    }
                    SecondaryButton("Cerrar sesión", modifier = Modifier.weight(1f)) {
                        Settings.saveMetron("", ""); metronUser = ""; metronResult = null
                    }
                }
            } else {
                Text("Opcional: Próximos (lo que sale cada semana) y filas por género.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodyMedium)
                SecondaryButton("Crear cuenta en metron.cloud", Icons.Filled.OpenInBrowser) { uri.openUri("https://metron.cloud") }
                MetronFields(metronUser, metronPassword, { metronUser = it }, { metronPassword = it })
                PrimaryButton("Guardar", enabled = metronUser.isNotBlank() && metronPassword.isNotEmpty()) {
                    Settings.saveMetron(metronUser, metronPassword)
                    metronPassword = ""
                    metronResult = "Probando…"
                    scope.launch { metronResult = AccountCheck.metron(Settings.metronUser, Settings.metronPassword) }
                }
                Text("La contraseña queda guardada solo en este teléfono, cifrada.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall)
            }
            metronResult?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
        }

        SectionTitle("Marvel Comics")
        Card {
            MarvelToggle()
            Text(if (Settings.marvelEnabled) "Leer en Marvel Comics llega en la etapa 5 de la versión de Android."
                 else "Viene apagado. Prendelo solo si tenés suscripción a Marvel Comics.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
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
            var size by remember { mutableStateOf(CoverCache.sizeText()) }
            Text("Las tapas de tus archivos ocupan $size.", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            Text("Se vuelven a armar solas cuando hacen falta.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.size(24.dp))
    }
}
