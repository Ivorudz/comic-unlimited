package com.comicunlimited.app

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// Cuenta de la comunidad (0.10, como CommunityAccount.swift del iPhone 0.56): olvidé la contraseña, cambiarla,
// cambiar el nombre de usuario, borrar la cuenta, silenciados e invitar con código QR.

@Composable
private fun ErrorText(text: String?) {
    text?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MismatchText(password: String, repeated: String) {
    if (repeated.isNotEmpty() && repeated != password) {
        Text("Las dos contraseñas no son iguales.", color = AppColors.accent, fontWeight = FontWeight.SemiBold,
             style = MaterialTheme.typography.bodySmall)
    }
}

/** "Me olvidé la contraseña": te llega un mail con un código y con ese código ponés una nueva. */
@Composable
fun ForgotPasswordScreen(startEmail: String) {
    var email by rememberSaveable { mutableStateOf(startEmail) }
    var sent by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showHelp by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Page("Me olvidé la contraseña") {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(email, { email = it.trim() }, label = { Text("Tu mail") }, singleLine = true,
                                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), colors = fieldColors(),
                                  shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                if (!sent) {
                    PrimaryButton(if (working) "Mandando…" else "Mandarme un código", enabled = !working && email.contains("@")) {
                        scope.launch {
                            working = true; error = null
                            try { Community.sendRecovery(email); sent = true } catch (e: Exception) { error = e.message }
                            working = false
                        }
                    }
                    Hint("Te llega un mail con un código de 6 números. Si no aparece en unos minutos, mirá en Spam.")
                } else {
                    Text("Te mandamos un mail a $email. Escribí el código que dice:", color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(code, { code = it.filter { c -> c.isLetterOrDigit() } }, label = { Text("Código del mail") }, singleLine = true,
                                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors(),
                                      shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    PasswordInput(password, "Contraseña nueva (6 o más)") { password = it }
                    PasswordInput(repeated, "Repetí la contraseña nueva") { repeated = it }
                    MismatchText(password, repeated)
                    PrimaryButton(if (working) "Un momento…" else "Cambiar la contraseña y entrar",
                                  enabled = !working && code.length >= 6 && password.length >= 6 && password == repeated) {
                        scope.launch {
                            working = true; error = null
                            try { Community.recover(email, code, password); Nav.pop() } catch (e: Exception) { error = e.message }
                            working = false
                        }
                    }
                    AccentLink("Mandar otro código") { sent = false; code = "" }
                }
                ErrorText(error)
                Spacer(Modifier.size(6.dp))
                AccentLink(if (showHelp) "Ocultar ayuda para quien creó la comunidad" else "¿No llega el mail? (para quien creó la comunidad)") { showHelp = !showHelp }
                if (showHelp) Card {
                    Text("1. En Supabase: Authentication → Emails → \"Reset Password\". En el mensaje, agregá esta línea y guardá:",
                         color = AppColors.ink, style = MaterialTheme.typography.bodySmall)
                    Text("Tu código: {{ .Token }}", color = AppColors.ink, fontFamily = FontFamily.Monospace,
                         style = MaterialTheme.typography.bodySmall)
                    Text("2. El servicio de mail que trae Supabase solo manda a los mails del equipo del proyecto y pocos por hora. Para que les llegue a todos tus amigos, configurá un servicio de mail en Authentication → Emails → SMTP Settings (por ejemplo, el de tu Gmail con una \"contraseña de aplicación\").",
                         color = AppColors.ink, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun ChangePasswordScreen() {
    var current by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Page("Cambiar la contraseña") {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (done) {
                    Text("¡Listo! Cambiaste la contraseña.", color = AppColors.ink, fontWeight = FontWeight.Bold)
                    PrimaryButton("Volver") { Nav.pop() }
                    return@Column
                }
                PasswordInput(current, "Contraseña de ahora") { current = it }
                Hint("¿No te la acordás? Salí de tu cuenta y tocá \"Me olvidé la contraseña\".")
                SectionTitle("Contraseña nueva")
                PasswordInput(password, "Contraseña nueva (6 o más)") { password = it }
                PasswordInput(repeated, "Repetí la contraseña nueva") { repeated = it }
                MismatchText(password, repeated)
                PrimaryButton(if (working) "Un momento…" else "Cambiar la contraseña",
                              enabled = !working && current.isNotEmpty() && password.length >= 6 && password == repeated) {
                    scope.launch {
                        working = true; error = null
                        try { Community.changePassword(current, password); done = true } catch (e: Exception) { error = e.message }
                        working = false
                    }
                }
                ErrorText(error)
            }
        }
    }
}

private val USERNAME_RULE = Regex("^[a-z0-9_]{3,24}$")

@Composable
fun ChangeUsernameScreen() {
    var username by rememberSaveable { mutableStateOf(Community.me?.username ?: "") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Page("Nombre de usuario") {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(username, { username = it.lowercase().trim() }, label = { Text("Nombre de usuario") }, singleLine = true,
                                  colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Hint("De 3 a 24: letras minúsculas, números o _. Tus amigos siguen siendo tus amigos; te encuentran por el nombre nuevo.")
                PrimaryButton(if (working) "Guardando…" else "Guardar",
                              enabled = !working && USERNAME_RULE.matches(username) && username != Community.me?.username) {
                    scope.launch {
                        working = true; error = null
                        try { Community.changeUsername(username); Nav.pop() } catch (e: Exception) { error = e.message }
                        working = false
                    }
                }
                ErrorText(error)
            }
        }
    }
}

@Composable
fun DeleteAccountScreen() {
    var confirm by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Page("Borrar mi cuenta") {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Se borra tu cuenta de ${Community.activeName} y todo lo tuyo ahí: comentarios, puntajes, listas compartidas, respuestas, reacciones, recomendaciones, clubes que creaste y tus amigos. No se puede deshacer.",
                     color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                Hint("Lo que tenés en este teléfono (tus cómics, tus listas y tus comentarios) no se borra.")
                if (!Community.hasV4) {
                    Text(Community.NEEDS_UPDATE, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(confirm, { confirm = it }, label = { Text("Para confirmar, escribí BORRAR") }, singleLine = true,
                                  colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                TextButton(enabled = !working && confirm.trim().uppercase() == "BORRAR" && Community.hasV4, onClick = {
                    scope.launch {
                        working = true; error = null
                        try { Community.deleteAccount(); Nav.popToRoot(Tab.COMUNIDAD) } catch (e: Exception) { error = e.message }
                        working = false
                    }
                }) {
                    Text(if (working) "Borrando…" else "Borrar mi cuenta para siempre", color = AppColors.danger, fontWeight = FontWeight.Bold)
                }
                ErrorText(error)
            }
        }
    }
}

/** Las personas que silenciaste o bloqueaste (solo en este teléfono). */
@Composable
fun MutedPeopleScreen() {
    val people = Community.muted.entries.sortedBy { it.value }
    Page("Silenciados") {
        if (people.isEmpty()) item {
            Text("No silenciaste a nadie. Para silenciar o bloquear a alguien, entrá a su perfil y tocá ⋮.", color = AppColors.ink2,
                 modifier = Modifier.padding(top = 12.dp))
        }
        people.forEach { (id, username) ->
            item(key = id) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("@$username", color = AppColors.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { Community.unmute(id) }) { Text("Dejar de silenciar", color = AppColors.accent, fontWeight = FontWeight.Bold) }
                    }
                    HorizontalDivider(color = AppColors.line)
                }
            }
        }
        item {
            Hint("Silenciar: dejás de ver sus comentarios, respuestas, recomendaciones y actividad, pero siguen siendo amigos. Si lo bloqueaste, para volver a ser amigos agregalo de nuevo en Amigos.")
        }
    }
}

// MARK: - Invitar con código QR

/** Dibuja un código QR (negro sobre blanco, con su margen), hecho con `QrCode`. */
@Composable
fun QrImage(text: String, modifier: Modifier = Modifier) {
    val grid = remember(text) { runCatching { QrCode.encode(text) }.getOrNull() }
    if (grid == null) {
        Text("El código es muy largo para un QR.", color = AppColors.ink2)
        return
    }
    Canvas(modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
        val n = grid.size + 8
        val cell = size.minDimension / n
        for (y in grid.indices) for (x in grid.indices) {
            if (grid[y][x]) drawRect(Color.Black, Offset((x + 4) * cell, (y + 4) * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

@Composable
fun InviteQRScreen() {
    val context = LocalContext.current
    Page("Invitar con QR") {
        item {
            Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                   verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(Community.activeName, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                Box(Modifier.fillMaxWidth().widthIn(max = 360.dp), contentAlignment = Alignment.Center) {
                    QrImage(Community.inviteCode, Modifier.fillMaxWidth())
                }
                Hint("Tu amigo abre Cómic Unlimited → Comunidad → \"Escanear QR\" y apunta a esta pantalla. También puede escanearlo con la cámara del teléfono, copiar el texto y tocar \"Pegar\". El código no incluye ninguna contraseña.")
                SecondaryButton("Compartir el código", Icons.Filled.Share) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Community.inviteCode)
                    runCatching { context.startActivity(Intent.createChooser(send, "Compartir el código")) }
                }
            }
        }
    }
}

/** Botón "Pegar" para el código de invitación (lee lo copiado). */
@Composable
fun PasteInviteButton(onPaste: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    SecondaryButton("Pegar", Icons.Filled.ContentPaste) {
        val text = clipboard.getText()?.text ?: ""
        // Si se copió el mensaje entero de la invitación, se queda solo con el código.
        val code = Regex("CU[1C]-[A-Za-z0-9+/=_-]+").find(text)?.value ?: text.trim()
        onPaste(code)
    }
}

// MARK: - Aviso de novedades arriba (respuestas, recomendaciones y pedidos)

@Composable
fun CommunityNewsBanner(text: String, onOpen: () -> Unit, onClose: () -> Unit) {
    androidx.compose.material3.Surface(shape = RoundedCornerShape(18.dp), color = AppColors.card, shadowElevation = 10.dp,
                                       border = cardBorder(), modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
            Text("💬", modifier = Modifier.padding(end = 10.dp))
            Column(Modifier.weight(1f)) {
                Text("Comunidad", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                Text(text, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            }
            TextButton(onClick = onClose) { Text("✕", color = AppColors.ink2) }
        }
    }
}


// MARK: - Escanear el QR de una invitación (escáner de Google)

/**
 * Botón "Escanear QR": abre el escáner de Google (Google Play Services). La cámara la maneja Google,
 * así que la app no pide permiso de cámara. Devuelve el texto del QR si trae un código CU1.
 */
@Composable
fun ScanInviteButton(onCode: (String) -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    SecondaryButton("Escanear QR", Icons.Filled.QrCodeScanner) {
        error = null
        val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        runCatching {
            com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { barcode ->
                    val text = barcode.rawValue ?: ""
                    val code = Regex("CU[1C]-[A-Za-z0-9+/=_-]+").find(text)?.value
                    if (code != null) onCode(code) else error = "Ese QR no es una invitación de Cómic Unlimited."
                }
                .addOnFailureListener {
                    error = "No se pudo abrir el escáner. Necesita los servicios de Google Play (la primera vez los baja). Podés escanear con la cámara del teléfono, copiar el texto y tocar \"Pegar\"."
                }
        }.onFailure { error = "No se pudo abrir el escáner en este teléfono. Usá \"Pegar\"." }
    }
    error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodySmall) }
}

// MARK: - Tu cuenta (0.21): la de Cómic Unlimited, con tu progreso guardado

@Composable
fun AccountScreen() {
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Page("Tu cuenta") {
        item {
            if (!Community.isLoggedIn) { CommunityLoginCard(); return@item }
            SectionTitle("Cuenta")
            Card {
                Text("@${Community.me?.username ?: ""}", color = AppColors.ink, fontWeight = FontWeight.Bold)
                Text(Community.email, color = AppColors.ink2)
                AccentLink("Editar mi perfil") { Nav.push(Route.EditProfile) }
                AccentLink("Cambiar el nombre de usuario") { Nav.push(Route.ChangeUsername) }
                AccentLink("Cambiar la contraseña") { Nav.push(Route.ChangePassword) }
                AccentLink("Silenciados" + if (Community.muted.isNotEmpty()) " (${Community.muted.size})" else "") { Nav.push(Route.MutedPeople) }
                SecondaryButton("Salir de tu cuenta") { Community.signOut(); Nav.pop() }
            }
            ProgressSection()
            SectionTitle("Avanzado")
            Card {
                Community.spaces.filter { it.id != Community.activeID }.forEach { space ->
                    AccentLink("Ver ${space.name}") { Community.switchTo(space.id); Nav.pop() }
                }
                AccentLink("Usar otro servidor") { Community.addingSpace = true; Nav.pop(); Nav.selectTab(Tab.COMUNIDAD) }
                AccentLink(if (copied) "¡Copiado!" else "Copiar el texto de la base de datos") { clipboard.setText(AnnotatedString(CommunitySetup.UPDATE_V3)); copied = true }
                Hint("No hace falta tocar nada de esto. Es para quien administra un servidor propio de Supabase.")
            }
            TextButton(onClick = { Nav.push(Route.DeleteAccount) }, modifier = Modifier.padding(top = 12.dp)) {
                Text("Borrar mi cuenta", color = AppColors.danger, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun ProgressSection() {
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SectionTitle("Tu progreso")
    Card {
        SwitchLine("Guardar mi progreso en la cuenta", AccountProgress.enabled) { error = null; AccountProgress.turn(it) }
        Text(when {
            !AccountProgress.enabled -> "Apagado: lo nuevo queda solo en este teléfono."
            AccountProgress.status == AccountProgress.Status.WORKING -> "Guardando…"
            AccountProgress.status == AccountProgress.Status.UNAVAILABLE -> "El servidor todavía no tiene esta función."
            AccountProgress.savedAt == 0L -> "Todavía no se guardó."
            else -> ago(AccountProgress.savedAt).let { "Guardado " + if (it == "ahora") "recién" else it }
        }, color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        AccountProgress.message?.let { ErrorText(it) }
        ErrorText(error)
        Hint("Lo leído, tus listas, puntajes, rutas, medallas, historial y por dónde ibas. Entrá con tu cuenta en otro teléfono y aparece todo. Los archivos de los cómics no se guardan: al importarlos de nuevo, siguen donde los dejaste. Las claves de Comic Vine, Metron y Marvel tampoco.")
        if (AccountProgress.isOn) AccentLink("Guardar ahora") { AppFiles.scope.launch { AccountProgress.sync() } }
        AccentLink("Borrar lo guardado en la cuenta") { confirm = true }
    }
    if (confirm) ConfirmDialog("¿Borrar tu progreso de la cuenta?", "Lo de este teléfono queda. Se apaga el guardado; lo podés prender de nuevo cuando quieras.", "Borrar", { confirm = false }) {
        scope.launch { error = runCatching { AccountProgress.forget() }.exceptionOrNull()?.let(Community::explain) }
    }
}

/** Entraste con otra cuenta en un teléfono que ya tenía el progreso de alguien. */
@Composable
fun ProgressOwnerDialog() = androidx.compose.material3.AlertDialog(
    onDismissRequest = {}, containerColor = AppColors.card,
    title = { Text("¿Sumar lo de este teléfono a tu cuenta?", color = AppColors.ink) },
    text = { Text("Lo leído, las listas y los puntajes que hay acá se guardaban en otra cuenta. Si es tuyo, sumalo. Si es de otra persona, no: entonces en este teléfono no se guarda ni se trae nada.", color = AppColors.ink2) },
    confirmButton = { TextButton(onClick = { AccountProgress.answerOwner(true) }) { Text("Es mío, sumarlo", color = AppColors.accent) } },
    dismissButton = { TextButton(onClick = { AccountProgress.answerOwner(false) }) { Text("No", color = AppColors.ink2) } },
)
