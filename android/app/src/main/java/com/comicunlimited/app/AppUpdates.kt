package com.comicunlimited.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

// MARK: - Aviso de versión nueva
//
// Mira en GitHub (la Release fija "android" del proyecto, que es público: sin clave ni cuenta) si hay una
// versión más nueva que la instalada. Como mucho una vez cada 6 horas. Se compara el número de compilación
// (versionCode = número de corrida de GitHub Actions; la Release "android" solo se arma desde main).
// "Actualizar" baja el APK adentro de la app y abre el instalador de Android, que siempre pide confirmar.

object AppUpdates {
    data class Release(val version: String, val build: Int, val notes: String, val apkURL: String) {
        fun toJson(): JSONObject = JSONObject().put("version", version).put("build", build)
            .put("notes", notes).put("apk", apkURL)
        companion object {
            fun fromJson(o: JSONObject) = runCatching {
                Release(o.getString("version"), o.getInt("build"), o.optString("notes"), o.getString("apk"))
            }.getOrNull()
        }
    }

    private const val LATEST = "https://api.github.com/repos/ivorudz/comic-unlimited/releases/tags/android"
    private const val SAVED = "updates.latest"
    private const val CHECKED = "updates.lastCheck"
    private const val DISMISSED = "updates.dismissed"

    /** La última versión vista en GitHub (queda guardada para avisar aunque no haya internet). */
    var latest by mutableStateOf<Release?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    /** La versión cuyo aviso de Inicio se cerró con la X (vuelve a avisar con la siguiente). */
    var dismissed by mutableIntStateOf(0)
        private set
    /** Avance de la descarga (0 a 1, -1 sin tamaño) o null si no se está bajando. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var downloadError by mutableStateOf<String?>(null)
        private set

    var currentVersion = ""
        private set
    var currentBuild = 0
        private set

    fun init(context: Context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            currentVersion = info.versionName ?: ""
            currentBuild = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
        }
        dismissed = Settings.prefs.getInt(DISMISSED, 0)
        latest = Settings.prefs.getString(SAVED, null)?.let { runCatching { Release.fromJson(JSONObject(it)) }.getOrNull() }
    }

    /** La versión nueva, si hay una más nueva que la instalada (una armada a mano, sin número de compilación, no avisa). */
    val available: Release?
        get() = latest?.takeIf { currentBuild > 1 && it.build > currentBuild }

    /** El aviso de Inicio (no se muestra si lo cerraste para esa versión). */
    val showBanner: Boolean get() = available?.let { it.build != dismissed } ?: false

    fun dismissBanner() {
        val a = available ?: return
        dismissed = a.build
        Settings.prefs.edit().putInt(DISMISSED, a.build).apply()
    }

    /** Revisa GitHub. Sin [force], solo si pasaron 6 horas desde la última vez. */
    suspend fun check(force: Boolean = false) {
        if (checking) return
        val last = Settings.prefs.getLong(CHECKED, 0L)
        if (!force && System.currentTimeMillis() - last < 6 * 3600_000L) return
        checking = true
        lastError = null
        try {
            val release = withContext(Dispatchers.IO) {
                val connection = URL(LATEST).openConnection() as HttpURLConnection
                connection.connectTimeout = 20_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "ComicUnlimited")
                try {
                    if (connection.responseCode != 200) throw IllegalStateException("HTTP ${connection.responseCode}")
                    parse(connection.inputStream.bufferedReader().readText())
                } finally {
                    connection.disconnect()
                }
            }
            Settings.prefs.edit().putLong(CHECKED, System.currentTimeMillis()).apply()
            if (release != null) {
                latest = release
                Settings.prefs.edit().putString(SAVED, release.toJson().toString()).apply()
            }
        } catch (e: Exception) {
            lastError = "No se pudo revisar ahora. Probá de nuevo más tarde."
        } finally {
            checking = false
        }
    }

    /** Título "… (ahora 0.10.1, compilación 120)" → versión 0.10.1, compilación 120. */
    fun parse(json: String): Release? = runCatching {
        val o = JSONObject(json)
        val name = o.optString("name")
        val match = Regex("ahora ([0-9.]+), compilación (\\d+)").find(name) ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        var apk: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name") == "ComicUnlimited.apk") apk = a.optString("browser_download_url")
        }
        Release(match.groupValues[1], match.groupValues[2].toInt(), novedades(o.optString("body")), apk ?: return null)
    }.getOrNull()

    /** Lo que va después de "## Novedades" (lo arma GitHub Actions con el historial). */
    fun novedades(body: String): String {
        val i = body.indexOf("## Novedades")
        return if (i < 0) "" else body.substring(i + "## Novedades".length).trim()
    }

    private fun apkFile() = File(AppFiles.cache, "actualizacion/ComicUnlimited.apk")

    /** Baja la versión nueva y abre el instalador de Android (la primera vez pide el permiso para instalar). */
    fun download(activityContext: Context, release: Release) {
        if (progress != null) return
        val context = activityContext.applicationContext
        progress = 0f
        downloadError = null
        AppFiles.scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { fetch(release.apkURL) { p -> AppFiles.scope.launch { progress = p } } }
                // Que sea esta app y más nueva (el instalador además se fija que la firma sea la misma).
                val info = context.packageManager.getPackageArchiveInfo(file.path, 0)
                val build = info?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toInt() else @Suppress("DEPRECATION") it.versionCode }
                if (info?.packageName != context.packageName || (build ?: 0) <= currentBuild) {
                    file.delete()
                    throw IllegalStateException("El archivo que llegó no es una versión nueva de esta app.")
                }
                install(context)
            } catch (e: Exception) {
                downloadError = e.message?.takeIf { it.isNotBlank() && e is IllegalStateException }
                    ?: "No se pudo bajar. Revisá la conexión y probá de nuevo."
            } finally {
                progress = null
            }
        }
    }

    /** ¿Ya hay una versión bajada lista para instalar? (por si se cortó en el permiso). */
    fun downloaded(): Boolean = apkFile().let { it.exists() && it.length() > 0 }

    /** Abre el instalador de Android con la versión bajada (o el permiso, si todavía no está dado). */
    fun install(activityContext: Context) {
        val context = activityContext.applicationContext
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            needsPermission = true
            return
        }
        needsPermission = false
        val uri = FileProvider.getUriForFile(context, context.packageName + ".actualizacion", apkFile())
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Se mandó a dar el permiso de instalar: al volver, el botón dice "Instalar". */
    var needsPermission by mutableStateOf(false)
        private set

    private fun fetch(link: String, onProgress: (Float) -> Unit): File {
        val target = apkFile()
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        var url = URL(link)
        var redirects = 0
        var connection: HttpURLConnection
        // Sigue las redirecciones a mano (GitHub manda a otro servidor), solo a https.
        while (true) {
            if (url.protocol.lowercase() != "https") throw IllegalStateException("Dirección no segura.")
            connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 30_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("User-Agent", "ComicUnlimited")
            val code = connection.responseCode
            if (code in 300..399 && redirects < 8) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                url = URL(url, location ?: throw IllegalStateException("HTTP $code"))
                redirects++
                continue
            }
            if (code !in 200..299) {
                connection.disconnect()
                throw java.io.IOException("HTTP $code")
            }
            break
        }
        try {
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 150) {
                            lastReport = now
                            onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        target.delete()
        if (!part.renameTo(target)) throw java.io.IOException("No se pudo guardar.")
        return target
    }
}

// MARK: - Aviso en Inicio

@Composable
fun UpdateBanner(release: AppUpdates.Release) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cardColor())
            .clickable { Nav.push(Route.AppUpdate) }.padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Filled.SystemUpdate, null, tint = AppColors.accent, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text("Hay una versión nueva: ${release.version}", color = AppColors.ink, fontWeight = FontWeight.Bold,
                 style = MaterialTheme.typography.bodyMedium)
            Text("Tocá para ver qué trae y actualizar", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = { AppUpdates.dismissBanner() }) {
            Icon(Icons.Filled.Close, "Avisarme con la próxima versión", tint = AppColors.ink2)
        }
    }
}

// MARK: - Fila en Perfil → Configuración

@Composable
fun AppUpdateRow() {
    val scope = rememberCoroutineScope()
    val available = AppUpdates.available
    val mine = "Tenés la ${AppUpdates.currentVersion}" +
        (if (AppUpdates.currentBuild > 1) " (compilación ${AppUpdates.currentBuild})" else "")
    val status = when {
        AppUpdates.lastError != null -> "$mine. ${AppUpdates.lastError}"
        available != null -> "$mine. Hay una nueva: ${available.version}."
        AppUpdates.latest != null -> "$mine. Es la más nueva."
        else -> "$mine."
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cardColor())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Versión de la app", color = AppColors.ink, fontWeight = FontWeight.SemiBold,
                 style = MaterialTheme.typography.bodyMedium)
            Text(status, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        when {
            AppUpdates.checking -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = AppColors.accent)
            available != null -> Button(onClick = { Nav.push(Route.AppUpdate) },
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent)) {
                Text("Actualizar", fontWeight = FontWeight.Bold)
            }
            else -> OutlinedButton(onClick = { scope.launch { AppUpdates.check(force = true) } }) {
                Text("Buscar", color = AppColors.ink)
            }
        }
    }
}

// MARK: - Pantalla de la versión nueva

@Composable
fun AppUpdateScreen() {
    val context = LocalContext.current
    val release = AppUpdates.available
    Column(Modifier.fillMaxSize()) {
    BackBar("Versión nueva") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
           verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (release == null) {
            Text("Ya tenés la versión más nueva (${AppUpdates.currentVersion}).", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Text("Cómic Unlimited ${release.version}", color = AppColors.ink, fontWeight = FontWeight.Black,
             style = titleStyle(MaterialTheme.typography.headlineSmall))
        Text("Tenés la ${AppUpdates.currentVersion}. Tus cómics, listas y ajustes se quedan como están.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        val lines = release.notes.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.removePrefix("- ").replace("**", "") }
        if (lines.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cardColor()).padding(14.dp),
                   verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Qué trae", color = AppColors.ink, fontWeight = FontWeight.Bold)
                lines.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", color = AppColors.accent)
                        Text(line, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        val progress = AppUpdates.progress
        when {
            progress != null -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Bajando…", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                if (progress < 0f) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AppColors.accent)
                else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = AppColors.accent)
            }
            AppUpdates.needsPermission && AppUpdates.downloaded() -> Button(onClick = { AppUpdates.install(context) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent)) {
                Text("Instalar", fontWeight = FontWeight.Black)
            }
            else -> Button(onClick = { AppUpdates.download(context, release) }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent)) {
                Text("Actualizar", fontWeight = FontWeight.Black)
            }
        }
        AppUpdates.downloadError?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodySmall) }
        Text("La app baja la versión nueva y Android pregunta si querés instalarla: tocá \"Instalar\". " +
             "La primera vez Android pide permiso para que esta app pueda instalar actualizaciones: prendelo y volvé.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
    }
}
