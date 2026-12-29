package com.comicunlimited.app

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Colores principales para elegir (Personalizar), con versión clara y oscura, como en el iPhone. */
enum class Accent(val label: String, val light: Long, val dark: Long) {
    MAGENTA("Magenta", 0xFFD1006C, 0xFFFF4FA3),
    AZUL("Azul", 0xFF1F63D6, 0xFF5AA2FF),
    VERDE("Verde", 0xFF0B7F45, 0xFF3DD68C),
    NARANJA("Naranja", 0xFFC2500A, 0xFFFF9A4D),
    VIOLETA("Violeta", 0xFF6E36D9, 0xFFB18CFF),
    ROJO("Rojo", 0xFFC81E34, 0xFFFF5C6E),
    AMARILLO("Amarillo", 0xFF9A6B00, 0xFFFFD400),
}

/** Tamaño de las portadas: ancho de tarjeta en Inicio y columnas de la Biblioteca (como en el iPhone). */
enum class CoverSize(val label: String, val cardWidth: Int, val columns: Int) {
    SMALL("Chicas", 88, 4), MEDIUM("Medianas", 110, 3), LARGE("Grandes", 140, 2),
}

/** Cómo se muestra el avance en "Seguir leyendo". */
enum class ProgressText(val label: String) { LEFT("Quedan N páginas"), PAGE("Página X de Y"), PERCENT("N % leído");

    /** El avance escrito así (`page`: la primera es 1). */
    fun text(page: Int, total: Int): String = when (this) {
        LEFT -> (total - page).let { if (it <= 0) "Última página" else if (it == 1) "Queda 1 página" else "Quedan $it páginas" }
        PAGE -> "Página $page de $total"
        PERCENT -> "${page * 100 / maxOf(total, 1)} % leído"
    }
}

/** Modo claro, oscuro o el del teléfono. */
enum class ColorMode(val label: String) { AUTO("Automático"), LIGHT("Claro"), DARK("Oscuro") }

/**
 * Todo lo que la app guarda de configuración, solo en este teléfono.
 * Las contraseñas van cifradas con una llave del sistema (Android Keystore), que no sale del teléfono.
 * Los valores son "estado" de Compose: si cambian, las pantallas se actualizan solas.
 */
object Settings {
    lateinit var prefs: SharedPreferences
        private set
    /** Versión de prueba (nunca la que se publica): deja cambiar algunas direcciones para probar sin internet. */
    var debuggable = false
        private set

    var comicVineKey by mutableStateOf("")
        private set
    var metronUser by mutableStateOf("")
        private set
    var metronPassword by mutableStateOf("")
        private set
    var marvelEnabled by mutableStateOf(false)
        private set
    var welcomeDone by mutableStateOf(false)
        private set
    var accent by mutableStateOf(Accent.MAGENTA)
        private set
    var colorMode by mutableStateOf(ColorMode.AUTO)
        private set
    var coverSize by mutableStateOf(CoverSize.MEDIUM)
        private set
    var progressText by mutableStateOf(ProgressText.LEFT)
        private set

    /** Buscar la ficha de Comic Vine al importar (prendido de entrada, como en el iPhone). */
    var autoLink by mutableStateOf(true)
        private set
    /** Mostrar en gris los números que te faltan (carpetas de series). */
    var showMissing by mutableStateOf(true)
        private set
    /** Resultados del buscador por páginas (apagado: todos seguidos, se cargan más al bajar). Mismo nombre que en iOS. */
    var searchPaged by mutableStateOf(false)
        private set
    /** Cambia cada vez que se guardan o borran cuentas: las pantallas vuelven a cargar. */
    var accountsVersion by mutableStateOf(0)
        private set

    fun debugOverride(key: String): String? = if (debuggable) prefs.getString(key, null)?.takeIf { it.isNotBlank() } else null

    /** El botón Leer de las rutas abre Marvel Comics (si no, tus archivos). Misma clave que en iOS. */
    /** Ya se mostró la explicación con dibujos de Prelude, Core, tie-ins… */
    var routeTermsSeen by mutableStateOf(false)
        private set
    fun markRouteTermsSeen() { routeTermsSeen = true; prefs.edit().putBoolean("routes.termsSeen", true).apply() }
    var routesReadMarvel by mutableStateOf(false)
        private set
    fun changeRoutesReadMarvel(on: Boolean) { routesReadMarvel = on; prefs.edit().putString("routes.readWith", if (on) "marvel" else "library").apply() }
    fun changeAutoLink(on: Boolean) { autoLink = on; prefs.edit().putBoolean("settings.autoLink", on).apply() }
    fun changeShowMissing(on: Boolean) { showMissing = on; prefs.edit().putBoolean("settings.showMissing", on).apply() }
    fun changeSearchPaged(on: Boolean) { searchPaged = on; prefs.edit().putBoolean("search.paged", on).apply() }

    val hasComicVine get() = comicVineKey.isNotBlank()
    /** La clave de Metron ("API token", 0.15): con ella no hace falta la contraseña. */
    var metronToken by mutableStateOf("")
        private set
    val hasMetron get() = metronToken.isNotEmpty() || (metronUser.isNotBlank() && metronPassword.isNotEmpty())
    val metronLabel get() = if (metronUser.isBlank()) "Conectado con Metron" else "Conectado como $metronUser"
    /** Lo que se manda en cada consulta: la clave o, si no hay, usuario y contraseña. */
    val metronAuth get() = if (metronToken.isNotEmpty()) "Bearer $metronToken" else basicAuth(metronUser, metronPassword)
    fun basicAuth(user: String, password: String) =
        "Basic " + android.util.Base64.encodeToString("$user:$password".toByteArray(), android.util.Base64.NO_WRAP)

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
        debuggable = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        autoLink = prefs.getBoolean("settings.autoLink", true)
        showMissing = prefs.getBoolean("settings.showMissing", true)
        searchPaged = prefs.getBoolean("search.paged", false)
        routeTermsSeen = prefs.getBoolean("routes.termsSeen", false)
        routesReadMarvel = prefs.getString("routes.readWith", "library") == "marvel"
        comicVineKey = prefs.getString("comicvine.apiKey", "") ?: ""
        metronUser = prefs.getString("metron.user", "") ?: ""
        metronPassword = prefs.getString("metron.password", null)?.let { SecretStore.decrypt(it) } ?: ""
        metronToken = prefs.getString("metron.token", null)?.let { SecretStore.decrypt(it) } ?: ""
        marvelEnabled = prefs.getBoolean("marvel.enabled", false)
        welcomeDone = prefs.getBoolean("welcome.done", false)
        accent = Accent.entries.firstOrNull { it.name == prefs.getString("appearance.accent", null) } ?: Accent.MAGENTA
        colorMode = ColorMode.entries.firstOrNull { it.name == prefs.getString("appearance.mode", null) } ?: ColorMode.AUTO
        coverSize = CoverSize.entries.firstOrNull { it.name == prefs.getString("appearance.coverSize", null) } ?: CoverSize.MEDIUM
        progressText = ProgressText.entries.firstOrNull { it.name == prefs.getString("appearance.progressText", null) } ?: ProgressText.LEFT
    }

    fun chooseCoverSize(value: CoverSize) {
        coverSize = value
        prefs.edit().putString("appearance.coverSize", value.name).apply()
    }

    fun chooseProgressText(value: ProgressText) {
        progressText = value
        prefs.edit().putString("appearance.progressText", value.name).apply()
    }

    fun saveComicVineKey(key: String) {
        comicVineKey = key.trim()
        prefs.edit().putString("comicvine.apiKey", comicVineKey).apply()
        accountsVersion++
    }

    fun saveMetron(user: String, password: String) {
        metronUser = user.trim()
        metronPassword = password
        metronToken = ""
        prefs.edit()
            .remove("metron.token")
            .putString("metron.user", metronUser)
            .putString("metron.password", if (password.isEmpty()) null else SecretStore.encrypt(password))
            .apply()
        accountsVersion++
    }

    /** Guarda la clave que dio la página de Metron y borra la contraseña, que ya no hace falta. */
    fun saveMetronToken(token: String, user: String) {
        metronUser = user.trim()
        metronPassword = ""
        metronToken = token
        prefs.edit()
            .putString("metron.user", metronUser)
            .remove("metron.password")
            .putString("metron.token", SecretStore.encrypt(token))
            .apply()
        accountsVersion++
    }

    fun setMarvel(on: Boolean) {
        marvelEnabled = on
        prefs.edit().putBoolean("marvel.enabled", on).apply()
    }

    fun setWelcome(done: Boolean) {
        welcomeDone = done
        prefs.edit().putBoolean("welcome.done", done).apply()
    }

    fun chooseAccent(value: Accent) {
        accent = value
        prefs.edit().putString("appearance.accent", value.name).apply()
    }

    fun chooseColorMode(value: ColorMode) {
        colorMode = value
        prefs.edit().putString("appearance.mode", value.name).apply()
    }
}

/** Cifra y descifra textos con una llave guardada en el sistema (no se puede sacar del teléfono). */
object SecretStore {
    private const val ALIAS = "comicunlimited.secretos"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
    }

    fun decrypt(saved: String): String? = try {
        val (iv, data) = saved.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
