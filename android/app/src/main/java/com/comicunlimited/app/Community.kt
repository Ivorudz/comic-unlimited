package com.comicunlimited.app

import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime

// Comunidad con amigos, como CommunityService.swift en el iPhone (la misma base de datos sirve para los dos).
// - Base de datos gratuita (Supabase) que crea una sola persona. La dirección del proyecto y su clave pública
//   se escriben en la app (o llegan con un código de invitación) y quedan solo en este teléfono.
// - Cada persona entra con mail y contraseña y elige un nombre de usuario.
// - Amigos: si vos agregás a alguien y esa persona te agrega a vos, ven sus comentarios y puntajes.
// - Las reglas de privacidad están en la base de datos (CommunitySetup.SQL): cada uno escribe solo lo suyo
//   y ve solo lo de sus amigos. Nunca se usa ni se pide la clave "service_role"/"secret".

data class CommunityProfile(
    val id: String,
    val username: String,
    val displayName: String? = null,
    val bio: String? = null,
    /** Un emoji como "foto" (si no hay, se usa la inicial). */
    val avatar: String? = null,
    val shareLists: Boolean? = null,
    val readCount: Int? = null,
) {
    /** Nombre para mostrar: el elegido, o el @usuario. */
    val name get() = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: "@$username"
    // "p:…" (foto) y "c:…" (héroe) no son emojis: sin foto se ve la inicial.
    val initial get() = avatar?.takeIf { it.isNotEmpty() && !it.contains(':') } ?: ((displayName?.firstOrNull() ?: username.firstOrNull() ?: '?').toString().uppercase())

    fun toJson() = JSONObject().apply {
        put("id", id); put("username", username)
        displayName?.let { put("display_name", it) }; bio?.let { put("bio", it) }; avatar?.let { put("avatar", it) }
        shareLists?.let { put("share_lists", it) }; readCount?.let { put("read_count", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = CommunityProfile(
            id = o.optString("id"), username = o.optString("username"),
            displayName = o.str("display_name"), bio = o.str("bio"), avatar = o.str("avatar"),
            shareLists = if (o.has("share_lists") && !o.isNull("share_lists")) o.optBoolean("share_lists") else null,
            readCount = o.int("read_count"),
        )
    }
}

/** Un comentario o puntaje (tuyo o de un amigo) guardado en la base de datos. */
data class RemoteReview(
    val userID: String, val comicKey: String, val cvID: Int?, val metronID: Int?, val kind: String?,
    val title: String, val coverURL: String?, val rating: Int?, val thumbs: Int?, val comment: String?,
    /** Lista ("quiero", "leyendo", "leido"), si comparte sus listas. */
    val status: String?, val updatedAt: String?, val authorName: String?, val authorAvatar: String?,
    /** Tiene spoilers (0.8): el comentario se ve tapado hasta que lo tocás. */
    val spoiler: Boolean = false,
    /** Páginas marcadas (0.10): número de página y nota, nunca la imagen. */
    val pages: List<PageRef>? = null,
) {
    val id get() = "$userID|$comicKey"
    val username get() = authorName ?: "alguien"
    val date: Long? get() = Community.dateMillis(updatedAt)

    companion object {
        fun fromJson(o: JSONObject): RemoteReview {
            val p = o.optJSONObject("profiles")
            return RemoteReview(o.optString("user_id"), o.optString("comic_key"), o.int("cv_id"), o.int("metron_id"), o.str("kind"),
                                o.optString("title"), o.str("cover_url"), o.int("rating"), o.int("thumbs"), o.str("comment"),
                                o.str("status"), o.str("updated_at"),
                                // Los comentarios de una comunidad traen el autor sin anidar.
                                p?.str("username") ?: o.str("username"), if (p != null) p.str("avatar") else o.str("avatar"),
                                o.optBoolean("spoiler", false), PageRef.list(o.optJSONArray("pages")))
        }
    }
}

class CommunityException(message: String, val server: Boolean = false, val code: Int = 0) : Exception(message)

/** Una comunidad guardada en el teléfono (0.9: se puede estar en varias; se ve una por vez). */
data class CommunitySpace(val id: String, val name: String, val url: String, val key: String) {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("url", url).put("key", key)
    companion object {
        fun fromJson(o: JSONObject) = CommunitySpace(o.optString("id"), o.optString("name"), o.optString("url"), o.optString("key"))
    }
}

/** El servidor común de Cómic Unlimited (0.21): acá viven las cuentas de todos. Su dirección y su clave pública se ponen
 *  al compilar, desde los secretos de GitHub (nunca están en el código). Sin eso, la comunidad anda como antes. */
object CommonServer {
    const val NAME = "Cómic Unlimited"
    val url get() = Settings.prefs.getString("debug.communityURL", null)?.takeIf { BuildConfig.DEBUG } ?: BuildConfig.COMMUNITY_URL
    val key get() = Settings.prefs.getString("debug.communityKey", null)?.takeIf { BuildConfig.DEBUG } ?: BuildConfig.COMMUNITY_KEY
    val isSet get() = url.startsWith("http") && key.isNotEmpty()
}

object Community {
    private const val URL_KEY = "community.url"
    private const val ANON_KEY = "community.key"
    private const val SPACES_KEY = "community.spaces"
    private const val ACTIVE_KEY = "community.active"
    /** La primera comunidad usa los nombres de guardado de siempre (así no hay que mudar nada). */
    const val LEGACY_ID = "principal"
    private const val SESSION_KEY = "community.session"
    private const val PROFILE_KEY = "community.profile"
    private const val V2_KEY = "community.v2"
    private const val V3_KEY = "community.v3"
    private const val V4_KEY = "community.v4"
    private const val V5_KEY = "community.v5"
    private const val V6_KEY = "community.v6"
    private const val MUTED_KEY = "community.muted"

    var spaces by mutableStateOf<List<CommunitySpace>>(emptyList())
        private set
    var activeID by mutableStateOf(LEGACY_ID)
        private set
    /** Se está sumando otra comunidad (se muestra la tarjeta del código aunque ya haya una). */
    var addingSpace by mutableStateOf(false)
    val activeSpace get() = spaces.firstOrNull { it.id == activeID }
    val activeName get() = activeSpace?.name ?: "Comunidad"

    /** Nombre de guardado de esta comunidad (la primera usa el de siempre). */
    fun scoped(base: String) = scoped(base, activeID)
    fun scoped(base: String, id: String) = if (id == LEGACY_ID) base else "$base.$id"
    const val BAD_KEY = "La clave de la comunidad no es válida. Tocá \"Cambiar el código de invitación\" y pegá el código de nuevo, entero (copialo con el botón desde el teléfono de quien te invitó)."

    private data class Session(var accessToken: String, var refreshToken: String, var expiresAt: Long, val userID: String, val email: String) {
        fun toJson() = JSONObject().put("accessToken", accessToken).put("refreshToken", refreshToken)
            .put("expiresAt", expiresAt).put("userID", userID).put("email", email)
    }

    var projectURL by mutableStateOf("")
        private set
    var apiKey by mutableStateOf("")
        private set
    /** El mail de la cuenta si la sesión venció sola (cambiaste la contraseña en otro teléfono, por ejemplo):
     *  se pide entrar de nuevo, con el mail ya escrito. */
    var expiredMail by mutableStateOf<String?>(null); private set
    private var session by mutableStateOf<Session?>(null)
    var me by mutableStateOf<CommunityProfile?>(null)
        private set
    /** La base de datos tiene los datos de perfil y listas (texto de actualización de la 0.30 pegado). */
    var hasProfileV2 by mutableStateOf(false)
        private set
    private var checkedV2 by mutableStateOf(false)
    /** La base de datos tiene lo de la 0.8 (respuestas, reacciones, recomendaciones, actividad, clubes y rutas). */
    var hasV3 by mutableStateOf(false)
        private set
    private var checkedV3 by mutableStateOf(false)
    /** La base de datos tiene lo de la 0.10 (borrar tu cuenta desde la app). */
    var hasV4 by mutableStateOf(false)
        private set
    private var checkedV4 by mutableStateOf(false)
    /** La base de datos tiene lo de la 0.14 (estadísticas, medallas y favoritos para tus amigos). */
    var hasV5 by mutableStateOf(false)
        private set
    private var checkedV5 by mutableStateOf(false)
    /** La base de datos tiene lo de la 0.21 (comunidades con invitación y tu progreso guardado en la cuenta). */
    var hasV6 by mutableStateOf(false)
        private set
    /** Personas silenciadas en esta comunidad (solo en este teléfono): código → @usuario. */
    var muted by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    val needsDatabaseUpdate get() = isLoggedIn && me != null && ((checkedV2 && !hasProfileV2) || (checkedV3 && !hasV3) || (checkedV4 && !hasV4) || (checkedV5 && !hasV5) || (checkedV4 && !hasV6))
    /** Se puede usar lo nuevo de la 0.8. */
    val social get() = isLoggedIn && me != null && hasV3
    val myID: String? get() = session?.userID

    /** Fecha de la base de datos en milisegundos. */
    fun dateMillis(text: String?): Long? =
        text?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }

    /** Amigos (se agregaron los dos), pedidos que te llegaron y pedidos que mandaste. */
    var friends by mutableStateOf<List<CommunityProfile>>(emptyList())
        private set
    var requests by mutableStateOf<List<CommunityProfile>>(emptyList())
        private set
    var pending by mutableStateOf<List<CommunityProfile>>(emptyList())
        private set

    val isConfigured get() = base != null && apiKey.isNotEmpty()
    val isLoggedIn get() = session != null && !entering
    /** Creando la cuenta o entrando: el formulario sigue en pantalla hasta que esté todo (si se saca antes, se corta a la mitad). */
    private var entering by mutableStateOf(false)
    /** Entraste pero todavía no elegiste nombre de usuario. */
    val needsUsername get() = isLoggedIn && me == null
    val email get() = session?.email ?: ""

    private val base: String? get() = address(projectURL)

    private fun address(url: String): String? {
        val text = url.trim().trimEnd('/')
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        // http:// solo en la versión de prueba, con un servidor en la misma computadora.
        val ok = uri.scheme == "https" || (BuildConfig.DEBUG && uri.scheme == "http")
        return if (ok && !uri.host.isNullOrEmpty()) text else null
    }

    // MARK: La cuenta de Cómic Unlimited (0.21)
    // Es la del servidor común; si esta versión no lo trae, la de la primera comunidad.

    val homeSpace: CommunitySpace?
        get() = if (CommonServer.isSet) spaces.firstOrNull { sameURL(it.url, CommonServer.url) }
                else spaces.firstOrNull { it.id == LEGACY_ID } ?: spaces.firstOrNull()
    /** Lo que se está viendo es el servidor común. */
    val isHome get() = activeID == homeSpace?.id
    /** La sesión del servidor común cuando se está viendo otro (leerla del teléfono cada vez es lento). */
    private var homeUserAway: String? = null
    val homeUserID: String? get() = if (isHome) session?.userID else homeUserAway

    /** Llama a una función de la base de datos del servidor común, aunque se esté viendo otra comunidad. */
    suspend fun homeRPC(name: String, body: JSONObject): String {
        if (isHome) return rest("POST", "rpc/$name", body)
        val space = homeSpace ?: throw notLoggedIn()
        val s = otherSession(space) ?: throw notLoggedIn()
        return send("POST", "${address(space.url)}/rest/v1/rpc/$name",
                    mapOf("apikey" to space.key, "Authorization" to "Bearer ${s.accessToken}"), body.toString())
    }

    /** El servidor común está siempre en la lista, sin que nadie tenga que pegar nada. */
    private fun addCommonServer() {
        if (!CommonServer.isSet) return
        val known = spaces.indexOfFirst { sameURL(it.url, CommonServer.url) }
        if (known >= 0) {
            if (spaces[known].key != CommonServer.key) spaces = spaces.toMutableList().also { it[known] = it[known].copy(key = CommonServer.key) }
            return
        }
        spaces = spaces + CommunitySpace(if (spaces.any { it.id == LEGACY_ID }) "comun" else LEGACY_ID, CommonServer.NAME, CommonServer.url, CommonServer.key)
    }

    /** Los avisos de la base de datos, en palabras comunes. */
    fun explain(e: Throwable): String {
        val text = e.message ?: ""
        return when {
            "cu_sin_perfil" in text -> "Primero elegí tu nombre de usuario."
            "cu_muchas_comunidades" in text -> "Ya administrás 10 comunidades, que es el máximo."
            "cu_codigo_invalido" in text -> "Ese código no existe o ya lo cambiaron. Pedí la invitación de nuevo."
            "cu_no_podes_entrar" in text -> "No podés entrar a esta comunidad."
            "cu_llena" in text -> "Esta comunidad ya tiene 200 personas, que es el máximo."
            "cu_sin_permiso" in text -> "Solo lo puede hacer quien administra la comunidad."
            "cu_mucho_progreso" in text -> "Tu cuenta llegó al máximo de lo que se puede guardar."
            e is CommunityException && e.code == 404 -> "El servidor todavía no tiene esta función."
            else -> text.ifEmpty { "Algo salió mal. Probá de nuevo." }
        }
    }

    private val refreshLock = Mutex()

    fun init() {
        val p = Settings.prefs
        val saved = runCatching { JSONArray(p.getString(SPACES_KEY, null) ?: "").objectList().map { CommunitySpace.fromJson(it) } }.getOrNull()
        val oldURL = p.getString(URL_KEY, "") ?: ""
        spaces = when {
            saved != null -> saved
            // De antes de la 0.9: la única comunidad pasa a ser la primera de la lista.
            oldURL.isNotEmpty() -> listOf(CommunitySpace(LEGACY_ID, "Mi comunidad", oldURL, p.getString(ANON_KEY, "") ?: ""))
            else -> emptyList()
        }
        addCommonServer()
        val active = p.getString(ACTIVE_KEY, "") ?: ""
        activeID = if (spaces.any { it.id == active }) active else spaces.firstOrNull()?.id ?: LEGACY_ID
        saveSpaces()
        loadActive()
    }

    private fun readSession(id: String): Session? =
        Settings.prefs.getString(scoped(SESSION_KEY, id), null)?.let { SecretStore.decrypt(it) }?.let { text ->
            runCatching {
                val o = JSONObject(text)
                Session(o.getString("accessToken"), o.getString("refreshToken"), o.getLong("expiresAt"), o.getString("userID"), o.optString("email"))
            }.getOrNull()
        }

    private fun readProfile(id: String): CommunityProfile? =
        Settings.prefs.getString(scoped(PROFILE_KEY, id), null)?.let { runCatching { CommunityProfile.fromJson(JSONObject(it)) }.getOrNull() }

    /** Carga la dirección, la clave, la sesión y el perfil de la comunidad elegida. */
    private fun loadActive() {
        val p = Settings.prefs
        projectURL = activeSpace?.url ?: ""
        apiKey = activeSpace?.key ?: ""
        hasProfileV2 = p.getBoolean(scoped(V2_KEY), false)
        hasV3 = p.getBoolean(scoped(V3_KEY), false)
        hasV4 = p.getBoolean(scoped(V4_KEY), false)
        hasV5 = p.getBoolean(scoped(V5_KEY), false)
        muted = runCatching {
            val o = JSONObject(p.getString(scoped(MUTED_KEY), "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.optString(it) }
        }.getOrDefault(emptyMap())
        hasV6 = p.getBoolean(scoped(V6_KEY), false)
        checkedV2 = false
        checkedV3 = false
        checkedV4 = false
        checkedV5 = false
        // La sesión va cifrada (es como una llave de tu cuenta).
        session = readSession(activeID)
        expiredMail = null
        me = readProfile(activeID)
        homeUserAway = if (isHome) null else homeSpace?.let { readSession(it.id)?.userID }
        friends = emptyList(); requests = emptyList(); pending = emptyList()
        Social.reset()
        Groups.reset()
        restoreCache()
    }

    /** Lo último que se vio de esta comunidad, guardado en el teléfono (CommunityCache.kt). */
    var cachedFeed: List<RemoteReview> = emptyList()
        private set

    private fun restoreCache() {
        cachedFeed = emptyList()
        val account = session?.userID ?: return
        val saved = CommunityCache.load(activeID, account) ?: return
        Groups.restore(saved.groups, saved.groupFeeds)
        cachedFeed = saved.feed.filter { !isMuted(it.userID) }
        friends = saved.friends
        requests = saved.requests.filter { !isMuted(it.id) }
        pending = saved.pending
        Social.restore(saved)
    }

    /** Guarda lo que se está viendo para la próxima vez que abras la app. */
    suspend fun saveCache(feed: List<RemoteReview>) {
        val account = session?.userID ?: return
        cachedFeed = feed
        Social.cache(account, feed, friends, requests, pending).save(activeID)
    }

    private fun saveSpaces() {
        Settings.prefs.edit().putString(SPACES_KEY, JSONArray(spaces.map { it.toJson() }).toString())
            .putString(ACTIVE_KEY, activeID).apply()
    }

    // MARK: Configuración e invitaciones

    private fun sameURL(a: String, b: String) = a.trim().trimEnd('/').lowercase() == b.trim().trimEnd('/').lowercase()

    /** Suma una comunidad (o vuelve a una que ya estaba con la misma dirección) y la deja elegida. */
    fun addSpace(name: String, url: String, key: String) {
        val cleanName = name.trim()
        val existing = spaces.indexOfFirst { sameURL(it.url, url) }
        if (existing >= 0) {
            val old = spaces[existing]
            spaces = spaces.toMutableList().also { it[existing] = old.copy(key = key.trim(), name = cleanName.ifEmpty { old.name }) }
            activeID = old.id
        } else {
            val id = if (spaces.any { it.id == LEGACY_ID }) java.util.UUID.randomUUID().toString().take(8) else LEGACY_ID
            // Por las dudas, nada viejo de otra comunidad con el mismo nombre de guardado.
            Settings.prefs.edit().remove(scoped(SESSION_KEY, id)).remove(scoped(PROFILE_KEY, id)).apply()
            spaces = spaces + CommunitySpace(id, cleanName.ifEmpty { "Comunidad ${spaces.size + 1}" }, url.trim(), key.trim())
            activeID = id
        }
        saveSpaces()
        loadActive()
    }

    /** Ver otra de tus comunidades. */
    fun switchTo(id: String) {
        if (id == activeID || spaces.none { it.id == id }) return
        activeID = id
        addingSpace = false
        saveSpaces()
        loadActive()
        AppFiles.scope.launch { syncAfterLogin() }
    }

    fun rename(id: String, name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty()) return
        spaces = spaces.map { if (it.id == id) it.copy(name = clean) else it }
        saveSpaces()
    }

    /** Saca la comunidad elegida del teléfono (cierra la sesión; no borra nada de la base de datos). */
    fun removeActiveSpace() {
        // El servidor común no se saca: solo se cierra la sesión.
        if (isHome && CommonServer.isSet) { signOut(); return }
        signOut()
        spaces = spaces.filter { it.id != activeID }
        activeID = spaces.firstOrNull()?.id ?: LEGACY_ID
        saveSpaces()
        loadActive()
    }

    /** Código para invitar amigos: lleva la dirección del proyecto, su clave pública y el nombre (no tu contraseña). */
    val inviteCode get() = "CU1-" + Base64.encodeToString("$projectURL\n$apiKey\n$activeName".toByteArray(), Base64.NO_WRAP)

    data class Invite(val url: String, val key: String, val name: String)

    /** Lee un código de invitación (el mismo del iPhone; desde la 0.9 trae el nombre). null si no es válido. */
    fun parseInvite(code: String): Invite? {
        val text = code.trim()
        val start = text.indexOf("CU1-").takeIf { it >= 0 } ?: return null
        val encoded = text.substring(start + 4).split(Regex("\\s+")).firstOrNull().orEmpty()
        val decoded = runCatching { String(Base64.decode(encoded, Base64.DEFAULT)) }.getOrNull() ?: return null
        val parts = decoded.split("\n")
        if (parts.size < 2 || runCatching { URI(parts[0]).host }.getOrNull().isNullOrEmpty() || parts[1].isEmpty()) return null
        return Invite(parts[0], parts[1], parts.getOrElse(2) { "" })
    }

    /** Prueba una dirección y una clave con un pedido liviano, antes de guardarlas. null si andan (o si no hay internet para saberlo). */
    suspend fun checkKey(url: String, key: String): String? {
        val b = url.trim().trimEnd('/')
        val uri = runCatching { URI(b) }.getOrNull()
        if (uri?.scheme != "https" || uri.host.isNullOrEmpty()) return "La dirección tiene que empezar con https://"
        val (code, text) = try {
            withContext(Dispatchers.IO) { Api.send("GET", "$b/auth/v1/settings", mapOf("apikey" to key.trim()), null) }
        } catch (e: Exception) {
            return null
        }
        return when {
            code in 200..299 -> null
            code == 401 || code == 403 || text.contains("API key", ignoreCase = true) -> BAD_KEY
            code == 404 -> "Esa dirección no es la de un proyecto de Supabase. Revisá el código de invitación."
            else -> null
        }
    }

    // MARK: Cuenta

    suspend fun signUp(email: String, password: String, username: String) {
        val name = username.lowercase().trim()
        val login = JSONObject().put("email", email).put("password", password)
        var known = false
        val r = try {
            auth("signup", login)
        } catch (e: CommunityException) {
            if (!e.server || "already" !in (e.message ?: "")) throw e
            // Ese mail ya tiene cuenta: si la contraseña es la misma, quedó a medias (el nombre estaba ocupado) y se sigue.
            known = true
            try {
                auth("token?grant_type=password", login)
            } catch (again: CommunityException) {
                throw if (again.server) CommunityException("Ya hay una cuenta con ese mail. Tocá \"Ya tengo cuenta\" y entrá con tu contraseña.") else again
            }
        }
        val s = makeSession(r, email)
            ?: throw CommunityException(if (CommonServer.isSet && isHome) "Te mandamos un mail para confirmar la cuenta. Abrí el link y después tocá \"Ya tengo cuenta\"." else "La cuenta se creó, pero Supabase pide confirmar el mail. En Supabase: Authentication → Sign In / Providers → Email → apagá \"Confirm email\" y volvé a entrar.")
        entering = true
        try {
            store(s)
            if (known) loadMe()
            if (me == null) createProfile(name)
            loadMe()
        } catch (e: Exception) {
            signOut()
            throw e
        } finally {
            entering = false
        }
        AppFiles.scope.launch { syncAfterLogin() }
    }

    suspend fun signIn(email: String, password: String) {
        val r = try {
            auth("token?grant_type=password", JSONObject().put("email", email).put("password", password))
        } catch (e: CommunityException) {
            if (e.server) throw CommunityException("El mail o la contraseña no son correctos.") else throw e
        }
        val s = makeSession(r, email) ?: throw CommunityException("El mail o la contraseña no son correctos.")
        entering = true
        try {
            store(s)
            loadMe()
        } finally {
            entering = false
        }
        AppFiles.scope.launch { syncAfterLogin() }
    }

    fun signOut() {
        session = null
        me = null
        friends = emptyList(); requests = emptyList(); pending = emptyList()
        cachedFeed = emptyList()
        CommunityCache.remove(activeID)
        Social.reset()
        Groups.reset()
        Settings.prefs.edit().remove(scoped(SESSION_KEY)).remove(scoped(PROFILE_KEY)).apply()
    }

    suspend fun createProfile(username: String) {
        val s = session ?: throw notLoggedIn()
        val name = username.lowercase().trim()
        try {
            rest("POST", "profiles", JSONObject().put("id", s.userID).put("username", name), prefer = "return=minimal")
        } catch (e: CommunityException) {
            if (e.code == 409 || (e.message ?: "").contains("23505")) throw CommunityException("Ese nombre de usuario ya lo usa otra persona. Probá con otro.")
            throw e
        }
        saveMe(CommunityProfile(s.userID, name))
    }

    private const val PROFILE_COLUMNS_V2 = "id,username,display_name,bio,avatar,share_lists,read_count"
    private val profileColumns get() = if (hasProfileV2) PROFILE_COLUMNS_V2 else "id,username"

    suspend fun loadMe() {
        val s = session ?: return
        // Primero con los datos nuevos del perfil; si la base de datos no los tiene, sin ellos.
        try {
            val list = restList("profiles?id=eq.${s.userID}&select=$PROFILE_COLUMNS_V2")
            setV2(true)
            list.firstOrNull()?.let { saveMe(CommunityProfile.fromJson(it)) }
        } catch (e: CommunityException) {
            if (!e.server) return
            setV2(false)
            runCatching { restList("profiles?id=eq.${s.userID}&select=id,username") }.getOrNull()
                ?.firstOrNull()?.let { saveMe(CommunityProfile.fromJson(it)) }
        }
        // ¿Ya está lo de la 0.8? (una consulta liviana a una tabla nueva)
        try {
            rest("GET", "route_progress?select=route&limit=1")
            setV3(true)
        } catch (e: CommunityException) {
            if (e.server) setV3(false)
        }
        // ¿Y lo de la 0.10?
        try {
            val version = rest("POST", "rpc/cu_schema", JSONObject()).trim().toIntOrNull() ?: 4
            setV4(true)
            hasV6 = version >= 6
            Settings.prefs.edit().putBoolean(scoped(V6_KEY), hasV6).apply()
        } catch (e: CommunityException) {
            if (e.server) {
                setV4(false)
                hasV6 = false
            }
        }
        // ¿Y lo de la 0.14?
        try {
            rest("GET", "profile_stats?select=user_id&limit=1")
            setV5(true)
        } catch (e: CommunityException) {
            if (e.server) setV5(false)
        }
    }

    private fun setV5(value: Boolean) {
        hasV5 = value
        checkedV5 = true
        Settings.prefs.edit().putBoolean(scoped(V5_KEY), value).apply()
    }

    /** Compartir tus números del año, medallas y favoritos con tus amigos (en este teléfono, por comunidad; prendido de entrada). */
    var sharesStats: Boolean
        get() = Settings.prefs.getBoolean(scoped("community.shareStats"), true)
        set(value) { Settings.prefs.edit().putBoolean(scoped("community.shareStats"), value).apply() }

    private fun setV4(value: Boolean) {
        hasV4 = value
        checkedV4 = true
        Settings.prefs.edit().putBoolean(scoped(V4_KEY), value).apply()
    }

    // MARK: Contraseña, nombre de usuario y borrar la cuenta (0.10)

    const val NEEDS_UPDATE = "Para esto, quien creó la comunidad tiene que pegar el texto de actualización en Supabase (el aviso \"Falta actualizar la base de datos\")."

    /** Cambiar la contraseña: primero se prueba la de ahora. */
    suspend fun changePassword(current: String, new: String) {
        val s = session ?: throw notLoggedIn()
        val r = try {
            auth("token?grant_type=password", JSONObject().put("email", s.email).put("password", current))
        } catch (e: CommunityException) {
            if (e.server) throw CommunityException("La contraseña de ahora no es correcta.") else throw e
        }
        store(makeSession(r, s.email) ?: throw CommunityException("La contraseña de ahora no es correcta."))
        setPassword(new)
    }

    private suspend fun setPassword(password: String) {
        val b = base ?: throw notLoggedIn()
        val s = session ?: throw notLoggedIn()
        try {
            send("PUT", "$b/auth/v1/user", mapOf("apikey" to apiKey, "Authorization" to "Bearer ${s.accessToken}"),
                 JSONObject().put("password", password).toString())
        } catch (e: CommunityException) {
            val why = e.message ?: ""
            if (why.contains("same_password") || why.contains("different from the old", ignoreCase = true))
                throw CommunityException("La contraseña nueva tiene que ser distinta de la de ahora.")
            if (why.contains("weak_password") || why.contains("at least", ignoreCase = true))
                throw CommunityException("La contraseña nueva es muy corta o muy fácil. Usá 6 o más letras y números.")
            throw e
        }
    }

    /** "Me olvidé la contraseña": Supabase manda un mail con un código. */
    suspend fun sendRecovery(email: String) {
        try {
            auth("recover", JSONObject().put("email", email.trim()))
        } catch (e: CommunityException) {
            val why = e.message ?: ""
            if (e.code == 429 || why.contains("rate limit", ignoreCase = true))
                throw CommunityException("Se pidieron muchos mails seguidos. Esperá una hora y probá de nuevo.")
            if (why.contains("not authorized", ignoreCase = true) || why.contains("not_authorized"))
                throw CommunityException("Supabase todavía no manda mails a cualquier dirección. Quien creó la comunidad tiene que configurar un servicio de mail (en Supabase: Authentication → Emails → SMTP Settings).")
            throw e
        }
    }

    /** Con el código del mail: entra a la cuenta y pone la contraseña nueva. */
    suspend fun recover(email: String, code: String, newPassword: String) {
        val mail = email.trim()
        val bad = "El código no es correcto o ya venció. Pedí otro mail y usá el código más nuevo."
        val r = try {
            auth("verify", JSONObject().put("type", "recovery").put("email", mail).put("token", code.trim()))
        } catch (e: CommunityException) {
            if (e.server) throw CommunityException(bad) else throw e
        }
        store(makeSession(r, mail) ?: throw CommunityException(bad))
        setPassword(newPassword)
        loadMe()
        AppFiles.scope.launch { syncAfterLogin() }
    }

    suspend fun changeUsername(username: String) {
        val s = session ?: throw notLoggedIn()
        val name = username.lowercase().trim()
        try {
            rest("PATCH", "profiles?id=eq.${s.userID}", JSONObject().put("username", name), prefer = "return=minimal")
        } catch (e: CommunityException) {
            if (e.code == 409 || (e.message ?: "").contains("23505")) throw CommunityException("Ese nombre de usuario ya lo usa otra persona. Probá con otro.")
            throw e
        }
        me?.let { saveMe(it.copy(username = name)) }
        loadMe()
    }

    /** Borra tu cuenta y todo lo tuyo de esta comunidad. No se puede deshacer. */
    suspend fun deleteAccount() {
        if (!hasV4) throw CommunityException(NEEDS_UPDATE)
        // Las imágenes de tus páginas se borran antes (Supabase no deja borrarlas desde la base de datos).
        deleteMyPageImages()
        rest("POST", "rpc/delete_me", JSONObject())
        val edit = Settings.prefs.edit()
        listOf("community.activityPosted", "community.routeProgress", "community.clubProgress", "community.repliesSeen", MUTED_KEY)
            .forEach { edit.remove(scoped(it)) }
        edit.apply()
        muted = emptyMap()
        if (isHome) AccountProgress.accountDeleted()
        signOut()
    }

    // MARK: Silenciar y bloquear (solo en este teléfono)

    fun isMuted(id: String) = muted.containsKey(id)

    private fun saveMuted() {
        Settings.prefs.edit().putString(scoped(MUTED_KEY), JSONObject(muted).toString()).apply()
    }

    /** Dejás de ver sus cosas, pero siguen siendo amigos. */
    fun mute(profile: CommunityProfile) { muted = muted + (profile.id to profile.username); saveMuted() }

    fun unmute(id: String) { muted = muted - id; saveMuted() }

    /** Bloquear: deja de ser tu amigo (no ve más lo tuyo), lo silenciás y no te aparecen sus pedidos. */
    suspend fun block(profile: CommunityProfile) {
        mute(profile)
        remove(profile)
    }

    private fun setV3(value: Boolean) {
        hasV3 = value
        checkedV3 = true
        Settings.prefs.edit().putBoolean(scoped(V3_KEY), value).apply()
    }

    private fun setV2(value: Boolean) {
        hasProfileV2 = value
        checkedV2 = true
        Settings.prefs.edit().putBoolean(scoped(V2_KEY), value).apply()
    }

    /** Cambiar tu nombre, bio, emoji o si compartís tus listas. */
    suspend fun updateProfile(displayName: String, bio: String, avatar: String, shareLists: Boolean) {
        val s = session ?: throw notLoggedIn()
        if (!hasProfileV2) throw notLoggedIn()
        val sharingChanged = (me?.shareLists ?: true) != shareLists
        rest("PATCH", "profiles?id=eq.${s.userID}", JSONObject()
            .put("display_name", displayName.trim()).put("bio", bio.trim())
            .put("avatar", ProfilePhoto.clean(avatar)).put("share_lists", shareLists), prefer = "return=minimal")
        loadMe()
        if (sharingChanged) syncAfterLogin()
    }

    /** El perfil de un amigo. */
    suspend fun profile(id: String): CommunityProfile? =
        restList("profiles?id=eq.$id&select=$profileColumns").firstOrNull()?.let { CommunityProfile.fromJson(it) }

    /** Todo lo de un amigo: comentarios, puntajes y (si las comparte) sus listas. */
    suspend fun activity(userID: String): List<RemoteReview> =
        restList("reviews?select=$reviewColumns&user_id=eq.$userID&order=updated_at.desc&limit=300").map { RemoteReview.fromJson(it) }

    private fun saveMe(profile: CommunityProfile) {
        me = profile
        Settings.prefs.edit().putString(scoped(PROFILE_KEY), profile.toJson().toString()).apply()
    }

    private fun makeSession(r: JSONObject, email: String): Session? {
        val token = r.str("access_token") ?: return null
        val refresh = r.str("refresh_token") ?: return null
        val user = r.optJSONObject("user") ?: return null
        val expires = r.optDouble("expires_in", 3600.0).toLong()
        return Session(token, refresh, System.currentTimeMillis() / 1000 + expires, user.optString("id"), user.str("email") ?: email)
    }

    private fun store(s: Session) {
        session = s
        expiredMail = null
        Settings.prefs.edit().putString(scoped(SESSION_KEY), SecretStore.encrypt(s.toJson().toString())).apply()
    }

    /** La "llave" de la sesión dura una hora: antes de que venza se pide otra. */
    private suspend fun refreshIfNeeded() = refreshLock.withLock {
        val s = session ?: throw notLoggedIn()
        if (System.currentTimeMillis() / 1000 <= s.expiresAt - 120) return@withLock
        val r = try {
            auth("token?grant_type=refresh_token", JSONObject().put("refresh_token", s.refreshToken))
        } catch (e: CommunityException) {
            // 400 o 403: la sesión ya no vale (no es un problema de internet): hay que entrar de nuevo.
            if (e.code != 400 && e.code != 403) throw e
            if (session?.refreshToken == s.refreshToken) {
                signOut()
                expiredMail = s.email
            }
            throw notLoggedIn()
        }
        // Saliste o cambiaste de servidor mientras se pedía.
        if (session?.refreshToken != s.refreshToken) throw notLoggedIn()
        val token = r.str("access_token")
        val refresh = r.str("refresh_token")
        if (token == null || refresh == null) {
            signOut()
            throw notLoggedIn()
        }
        store(s.copy(accessToken = token, refreshToken = refresh,
                     expiresAt = System.currentTimeMillis() / 1000 + r.optDouble("expires_in", 3600.0).toLong()))
    }

    // MARK: Amigos

    suspend fun loadFriends() {
        val s = session ?: return
        val mine = s.userID
        val follows = runCatching { restList("follows?select=follower,followee&or=(follower.eq.$mine,followee.eq.$mine)") }.getOrNull() ?: return
        val iFollow = follows.filter { it.optString("follower") == mine }.map { it.optString("followee") }.toSet()
        val followMe = follows.filter { it.optString("followee") == mine }.map { it.optString("follower") }.toSet()
        val ids = iFollow + followMe
        if (ids.isEmpty()) {
            friends = emptyList(); requests = emptyList(); pending = emptyList()
            return
        }
        val list = runCatching { restList("profiles?select=$profileColumns&id=in.(${ids.joinToString(",")})") }.getOrNull()
            ?.map { CommunityProfile.fromJson(it) }?.sortedBy { it.username } ?: return // sin internet se sigue viendo lo último
        friends = list.filter { it.id in iFollow && it.id in followMe }
        requests = list.filter { it.id in followMe && it.id !in iFollow && !isMuted(it.id) }
        pending = list.filter { it.id in iFollow && it.id !in followMe }
    }

    /** Agregar a alguien por su nombre de usuario. Devuelve su perfil, o null si no existe. */
    suspend fun add(username: String): CommunityProfile? {
        val name = username.lowercase().trim().trim('@')
        // Desde la 0.67 los perfiles no los ve cualquiera: se busca por el nombre exacto. Las bases de antes no
        // tienen esa función y se busca como siempre.
        val rows = try {
            JSONArray(rest("POST", "rpc/find_profile", JSONObject().put("name", name))).objectList()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            restList("profiles?select=id,username&username=eq.${enc(name)}")
        }
        val found = rows.firstOrNull()?.let { CommunityProfile.fromJson(it) }
        if (found == null || found.id == session?.userID) return null
        follow(found)
        return found
    }

    suspend fun follow(profile: CommunityProfile) {
        val s = session ?: throw notLoggedIn()
        rest("POST", "follows?on_conflict=follower,followee", JSONObject().put("follower", s.userID).put("followee", profile.id),
             prefer = "resolution=ignore-duplicates,return=minimal")
        loadFriends()
    }

    suspend fun remove(profile: CommunityProfile) {
        val s = session ?: throw notLoggedIn()
        rest("DELETE", "follows?follower=eq.${s.userID}&followee=eq.${profile.id}", prefer = "return=minimal")
        loadFriends()
    }

    // MARK: Comentarios y puntajes

    private val reviewColumns
        get() = if (hasProfileV2) "user_id,comic_key,cv_id,metron_id,kind,title,cover_url,rating,thumbs,comment,status,updated_at,profiles(username,avatar)" +
                    (if (hasV3) ",spoiler" else "") + (if (hasV4) ",pages" else "")
                else "user_id,comic_key,cv_id,metron_id,kind,title,cover_url,rating,thumbs,comment,updated_at,profiles(username)"
    /** Solo filas con comentario, páginas o puntaje (no las que son solo "está en su lista"). */
    private val ONLY_OPINIONS get() = "or=(comment.not.is.null,rating.not.is.null,thumbs.not.is.null" + (if (hasV4) ",pages.not.is.null)" else ")")

    /** Lo último que comentaron tus amigos y vos, todo junto (la base de datos solo devuelve lo de tus amigos y lo tuyo). */
    suspend fun feed(): List<RemoteReview> {
        session ?: throw notLoggedIn()
        return restList("reviews?select=$reviewColumns&$ONLY_OPINIONS&order=updated_at.desc&limit=120")
            .map { RemoteReview.fromJson(it) }.filter { !isMuted(it.userID) }
    }

    /** Lo que dijeron tus amigos de un cómic, serie o arco (por ejemplo "issue-123"). */
    suspend fun reviews(comicKey: String): List<RemoteReview> {
        val s = session ?: throw notLoggedIn()
        return restList("reviews?select=$reviewColumns&comic_key=eq.${enc(comicKey)}&user_id=neq.${s.userID}&$ONLY_OPINIONS&order=updated_at.desc")
            .map { RemoteReview.fromJson(it) }.filter { !isMuted(it.userID) }
    }

    /** Comentarios de varias personas sobre varios cómics (por ejemplo, los miembros de un club). Solo los de tus amigos. */
    suspend fun reviews(users: List<String>, keys: List<String>): List<RemoteReview> {
        val safe = keys.filter { k -> k.isNotEmpty() && k.all { it.isLetterOrDigit() || it == '-' } }.take(150)
        if (users.isEmpty() || safe.isEmpty()) return emptyList()
        return restList("reviews?select=$reviewColumns&user_id=in.(${users.joinToString(",")})&comic_key=in.(${safe.joinToString(",")})&comment=not.is.null&order=updated_at.desc&limit=100")
            .map { RemoteReview.fromJson(it) }.filter { !isMuted(it.userID) }
    }

    /** Sube (o borra) tu comentario y puntaje de un cómic. */
    suspend fun push(entry: RealEntry?, key: String) {
        pushElsewhere(entry, key)
        val s = session ?: return
        if (me == null) return
        runCatching {
            if (entry != null && shouldShare(entry)) {
                if (hasV4 && entry.pages != null) {
                    refreshIfNeeded()
                    val b = base
                    val now = session
                    if (b != null && now != null) uploadPages(entry, b, apiKey, now, activeID)
                }
                rest("POST", "reviews?on_conflict=user_id,comic_key", JSONArray().put(row(entry, s.userID)),
                     prefer = "resolution=merge-duplicates,return=minimal")
            } else {
                rest("DELETE", "reviews?user_id=eq.${s.userID}&comic_key=eq.${enc(key)}", prefer = "return=minimal")
            }
        }
    }

    /** Al entrar: sube todos tus comentarios y puntajes, y carga tus amigos. */
    suspend fun syncAfterLogin() {
        if (me == null) return
        // Primero tu progreso: en un teléfono nuevo trae lo tuyo antes de contarles a tus amigos cuánto leíste.
        AccountProgress.sync()
        val s = session ?: return
        if (AccountProgress.holdsSharing) { loadFriends(); return }
        val entries = RealLibrary.entries.values.toList()
        val shared = entries.filter { shouldShare(it) }
        if (hasV4) runCatching {
            refreshIfNeeded()
            val b = base
            val now = session
            if (b != null && now != null) shared.filter { it.pages != null }.forEach { uploadPages(it, b, apiKey, now, activeID) }
        }
        val rows = shared.map { row(it, s.userID) }
        if (rows.isNotEmpty()) runCatching {
            rest("POST", "reviews?on_conflict=user_id,comic_key", JSONArray(rows), prefer = "resolution=merge-duplicates,return=minimal")
        }
        if (hasProfileV2) {
            // Si dejaste de compartir tus listas, se borran las filas que eran solo "está en mi lista".
            if (!sharesLists) runCatching {
                rest("DELETE", "reviews?user_id=eq.${s.userID}&comment=is.null&rating=is.null&thumbs=is.null" + (if (hasV4) "&pages=is.null" else ""), prefer = "return=minimal")
            }
            // Cuántos leíste (para tu perfil).
            val read = entries.count { it.status == ReadStatus.READ && it.isIssue }
            runCatching { rest("PATCH", "profiles?id=eq.${s.userID}", JSONObject().put("read_count", read), prefer = "return=minimal") }
        }
        loadFriends()
        if (hasV3) Social.syncMyProgress()
        if (hasV5) SharedStatsStore.sync()
    }

    val sharesLists get() = hasProfileV2 && (me?.shareLists ?: true)

    /** Qué se sube: lo que tiene comentario o puntaje y, si compartís tus listas, también lo que está en una lista. */
    private fun shouldShare(e: RealEntry) =
        e.review != null || e.rating != null || e.thumbs != null || (hasV4 && e.pages != null) || (sharesLists && e.status != null)

    private fun row(e: RealEntry, user: String) = row(e, user, hasProfileV2, hasV3, hasV4, sharesLists)

    /** Lo mismo que `push`, en tus otras comunidades (en las que tenés la sesión abierta). */
    private suspend fun pushElsewhere(entry: RealEntry?, key: String) {
        val p = Settings.prefs
        for (space in spaces.filter { it.id != activeID }) {
            val profile = readProfile(space.id) ?: continue
            val b = address(space.url) ?: continue
            runCatching {
                val s = otherSession(space) ?: return@runCatching
                val v2 = p.getBoolean(scoped(V2_KEY, space.id), false)
                val v3 = p.getBoolean(scoped(V3_KEY, space.id), false)
                val v4 = p.getBoolean(scoped(V4_KEY, space.id), false)
                val shares = v2 && (profile.shareLists ?: true)
                val headers = mapOf("apikey" to space.key, "Authorization" to "Bearer ${s.accessToken}")
                val share = entry != null && (entry.review != null || entry.rating != null || entry.thumbs != null ||
                                              (v4 && entry.pages != null) || (shares && entry.status != null))
                if (entry != null && share) {
                    if (v4) uploadPages(entry, b, space.key, s, space.id)
                    send("POST", "$b/rest/v1/reviews?on_conflict=user_id,comic_key",
                         headers + ("Prefer" to "resolution=merge-duplicates,return=minimal"),
                         JSONArray().put(row(entry, s.userID, v2, v3, v4, shares)).toString())
                } else {
                    send("DELETE", "$b/rest/v1/reviews?user_id=eq.${s.userID}&comic_key=eq.${enc(key)}",
                         headers + ("Prefer" to "return=minimal"), null)
                }
            }
        }
    }

    /** La sesión de otra comunidad (renovada si está por vencer). */
    private suspend fun otherSession(space: CommunitySpace): Session? {
        val b = address(space.url) ?: return null
        var s = readSession(space.id) ?: return null
        if (System.currentTimeMillis() / 1000 > s.expiresAt - 120) {
            val r = runCatching {
                JSONObject(send("POST", "$b/auth/v1/token?grant_type=refresh_token", mapOf("apikey" to space.key),
                                JSONObject().put("refresh_token", s.refreshToken).toString()))
            }.getOrNull() ?: return null
            s = s.copy(accessToken = r.optString("access_token").ifEmpty { return null },
                       refreshToken = r.optString("refresh_token").ifEmpty { return null },
                       expiresAt = System.currentTimeMillis() / 1000 + r.optDouble("expires_in", 3600.0).toLong())
            Settings.prefs.edit().putString(scoped(SESSION_KEY, space.id), SecretStore.encrypt(s.toJson().toString())).apply()
        }
        return s
    }

    private fun row(e: RealEntry, user: String, hasProfileV2: Boolean, hasV3: Boolean, hasV4: Boolean, sharesLists: Boolean) = JSONObject().apply {
        put("user_id", user)
        put("comic_key", e.key)
        put("kind", e.kind.raw)
        put("title", e.title)
        put("updated_at", Instant.ofEpochMilli(e.reviewDate ?: e.updated).toString())
        if (e.id > 0) put("cv_id", e.id) else put("metron_id", -e.id)
        // Lo que no tiene valor va vacío (null), para que también se borre allá.
        put("cover_url", e.coverURL ?: JSONObject.NULL)
        put("rating", e.rating ?: JSONObject.NULL)
        put("thumbs", e.thumbs ?: JSONObject.NULL)
        put("comment", e.review ?: JSONObject.NULL)
        if (hasProfileV2) put("status", if (sharesLists) (e.status?.raw ?: JSONObject.NULL) else JSONObject.NULL)
        if (hasV3) put("spoiler", e.spoiler)
        // Las páginas van con el nombre de su imagen dentro de tu carpeta ("tuId/archivo.jpg").
        if (hasV4) put("pages", e.pages?.let { list ->
            JSONArray(list.map { ref -> ref.copy(image = ref.image?.let { "$user/$it" }).toJson() })
        } ?: JSONObject.NULL)
    }

    // MARK: Imágenes de las páginas comentadas (0.10)
    // Se guardan en Storage ("paginas"), en una carpeta con tu id. Las ven solo vos y tus amigos mutuos.

    private const val UPLOADED_KEY = "community.uploadedPages"
    private const val BUCKET = "paginas"

    private fun uploaded(spaceID: String): MutableSet<String> =
        Settings.prefs.getStringSet(scoped(UPLOADED_KEY, spaceID), emptySet())!!.toMutableSet()

    private fun saveUploaded(spaceID: String, set: Set<String>) {
        Settings.prefs.edit().putStringSet(scoped(UPLOADED_KEY, spaceID), set).apply()
    }

    /** Pedido a Storage con bytes. Devuelve lo que llegó si salió bien (si no, null). */
    private suspend fun storage(method: String, url: String, key: String, token: String, body: ByteArray? = null,
                                contentType: String = "application/json", upsert: Boolean = false): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.requestMethod = method
            connection.setRequestProperty("apikey", key)
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (upsert) connection.setRequestProperty("x-upsert", "true")
            try {
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", contentType)
                    connection.setFixedLengthStreamingMode(body.size)
                    connection.outputStream.use { it.write(body) }
                }
                val code = connection.responseCode
                if (code in 200..299) connection.inputStream.use { it.readBytes() } else null
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    /** Sube las imágenes de tus páginas que todavía no están en esa comunidad. */
    private suspend fun uploadPages(entry: RealEntry, base: String, key: String, s: Session, spaceID: String) {
        val names = entry.pages.orEmpty().mapNotNull { it.image }
        if (names.isEmpty()) return
        val done = uploaded(spaceID)
        var changed = false
        for (name in names) {
            if (name in done) continue
            val data = SharedPages.data(name) ?: continue
            if (storage("POST", "$base/storage/v1/object/$BUCKET/${s.userID}/$name", key, s.accessToken, data,
                        "image/jpeg", upsert = true) != null) {
                done += name
                changed = true
            }
        }
        if (changed) saveUploaded(spaceID, done)
    }

    /** La imagen de una página cambió: se vuelve a subir en todas las comunidades. */
    fun pageImageChanged(name: String) {
        for (space in spaces) {
            val done = uploaded(space.id)
            if (done.remove(name)) saveUploaded(space.id, done)
        }
    }

    /** Borra imágenes de páginas en todas tus comunidades (cuando sacás la página de tu comentario). */
    suspend fun deletePageImages(names: List<String>) {
        if (names.isEmpty()) return
        for (space in spaces) {
            val done = uploaded(space.id)
            // En tu cuenta puede haber imágenes que subió otro teléfono: esas no están anotadas acá.
            val toDelete = if (space.id == homeSpace?.id) names else names.filter { it in done }
            if (toDelete.isEmpty()) continue
            val target: Triple<String, String, Session>? = if (space.id == activeID) {
                runCatching { refreshIfNeeded() }
                val b = base
                val now = session
                if (b != null && now != null) Triple(b, apiKey, now) else null
            } else {
                otherSession(space)?.let { Triple(space.url.trim().trimEnd('/'), space.key, it) }
            }
            target ?: continue
            for (name in toDelete) {
                if (storage("DELETE", "${target.first}/storage/v1/object/$BUCKET/${target.third.userID}/$name",
                            target.second, target.third.accessToken) != null) done.remove(name)
            }
            saveUploaded(space.id, done)
        }
    }

    // MARK: Foto de perfil (0.12)
    // Va en la misma carpeta de Storage ("paginas/TUID/perfil-CODIGO.jpg"): la ven solo vos y tus amigos mutuos.

    /** Sube tu foto (cuadrada, 512 px) y devuelve lo que va en `avatar` ("p:CODIGO"). */
    suspend fun uploadProfilePhoto(bitmap: android.graphics.Bitmap): String {
        runCatching { refreshIfNeeded() }
        val b = base ?: throw notLoggedIn()
        val s = session ?: throw notLoggedIn()
        val data = ProfilePhoto.squareJpeg(bitmap) ?: throw CommunityException("No se pudo preparar la foto.")
        val code = ((System.currentTimeMillis() / 1000) % 2_176_782_336L).toString(36)
        val name = "perfil-$code.jpg"
        storage("POST", "$b/storage/v1/object/$BUCKET/${s.userID}/$name", apiKey, s.accessToken, data, "image/jpeg", upsert = true)
            ?: throw CommunityException("No se pudo subir la foto. Si la comunidad es de antes de la versión 0.10, falta actualizar la base de datos (Comunidad → aviso de arriba).")
        SharedPages.store("${s.userID}/$name", data)
        return "p:$code"
    }

    /** Borra una foto de perfil que ya no usás. */
    suspend fun deleteProfilePhoto(avatar: String?) {
        if (avatar == null || !avatar.startsWith("p:")) return
        val b = base ?: return
        val s = session ?: return
        storage("DELETE", "$b/storage/v1/object/$BUCKET/${s.userID}/perfil-${avatar.drop(2)}.jpg", apiKey, s.accessToken)
    }

    /** Al borrar tu cuenta: todas tus imágenes de esta comunidad. */
    private suspend fun deleteMyPageImages() {
        runCatching { refreshIfNeeded() }
        val b = base ?: return
        val s = session ?: return
        val list = storage("POST", "$b/storage/v1/object/list/$BUCKET", apiKey, s.accessToken,
                           JSONObject().put("prefix", s.userID).put("limit", 1000).toString().toByteArray())
        val names = list?.let { runCatching { JSONArray(String(it)).objectList() }.getOrNull() }.orEmpty()
            .mapNotNull { it.str("name") }
        for (name in names) storage("DELETE", "$b/storage/v1/object/$BUCKET/${s.userID}/$name", apiKey, s.accessToken)
        Settings.prefs.edit().remove(scoped(UPLOADED_KEY)).apply()
    }

    /** Imagen de una página de un amigo (o tuya). `path` = "idDeLaPersona/archivo.jpg". */
    suspend fun pageImage(path: String): android.graphics.Bitmap? {
        SharedPages.cached(path)?.let { return it }
        if (!isConfigured) return null
        runCatching { refreshIfNeeded() }
        val b = base ?: return null
        val s = session ?: return null
        val safe = path.split("/").joinToString("/") { enc(it).replace("+", "%20") }
        val data = storage("GET", "$b/storage/v1/object/authenticated/$BUCKET/$safe", apiKey, s.accessToken) ?: return null
        return SharedPages.store(path, data)
    }

    // MARK: Pedidos a Supabase

    private fun notLoggedIn() = CommunityException("Entrá con tu cuenta de la comunidad.")
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private suspend fun auth(path: String, body: JSONObject): JSONObject {
        val b = base
        if (b == null || !isConfigured) throw CommunityException("Falta configurar la comunidad (la dirección y la clave del proyecto).")
        val text = send("POST", "$b/auth/v1/$path", mapOf("apikey" to apiKey), body.toString())
        return runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
    }

    /** Pedido a las tablas. `path` es lo que va después de /rest/v1/. Devuelve el texto de la respuesta. */
    suspend fun rest(method: String, path: String, body: Any? = null, prefer: String? = null): String {
        val b = base
        if (b == null || !isConfigured) throw CommunityException("Falta configurar la comunidad (la dirección y la clave del proyecto).")
        refreshIfNeeded()
        val s = session ?: throw notLoggedIn()
        val headers = mutableMapOf("apikey" to apiKey, "Authorization" to "Bearer ${s.accessToken}")
        prefer?.let { headers["Prefer"] = it }
        return send(method, "$b/rest/v1/$path", headers, body?.toString())
    }

    suspend fun restList(path: String): List<JSONObject> {
        val text = rest("GET", path)
        return runCatching { JSONArray(text).objectList() }.getOrDefault(emptyList())
    }

    private suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): String = withContext(Dispatchers.IO) {
        val (code, text) = try {
            Api.send(method, url, headers, body)
        } catch (e: Exception) {
            throw CommunityException("No se pudo conectar. (${e.message ?: e.javaClass.simpleName})")
        }
        if (code == 401 && text.contains("API key", ignoreCase = true)) throw CommunityException(BAD_KEY, server = false, code = code)
        if (code !in 200..299) throw CommunityException("La base de datos respondió con un error: código $code ${text.take(300)}", server = true, code = code)
        text
    }
}

/** El texto que arma la base de datos de la comunidad en Supabase (el mismo del iPhone, CommunitySetup.swift). */
object CommunitySetup {
    val SQL = """
-- Cómic Unlimited: comunidad (pegar todo en Supabase → SQL Editor → Run)

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text unique not null check (username ~ '^[a-z0-9_]{3,24}${'$'}'),
  created_at timestamptz not null default now()
);

create table if not exists public.follows (
  follower uuid not null references public.profiles(id) on delete cascade,
  followee uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (follower, followee),
  check (follower <> followee)
);

create table if not exists public.reviews (
  user_id uuid not null references public.profiles(id) on delete cascade,
  comic_key text not null,
  cv_id integer,
  metron_id integer,
  kind text,
  title text not null,
  cover_url text,
  rating integer check (rating between 1 and 5),
  thumbs integer check (thumbs in (-1, 1, 2)),
  comment text check (char_length(comment) <= 4000),
  updated_at timestamptz not null default now(),
  primary key (user_id, comic_key)
);

create index if not exists reviews_comic_key on public.reviews (comic_key);
create index if not exists reviews_updated on public.reviews (updated_at desc);

alter table public.profiles enable row level security;
alter table public.follows enable row level security;
alter table public.reviews enable row level security;

-- ¿Son amigos? (se agregaron los dos)
create or replace function public.are_friends(a uuid, b uuid) returns boolean
language sql stable security definer set search_path = public as ${'$'}${'$'}
  select exists (select 1 from follows where follower = a and followee = b)
     and exists (select 1 from follows where follower = b and followee = a);
${'$'}${'$'};

drop policy if exists "perfiles: ver" on public.profiles;
drop policy if exists "perfiles: crear el mío" on public.profiles;
drop policy if exists "perfiles: cambiar el mío" on public.profiles;
create policy "perfiles: ver" on public.profiles for select to authenticated using (true);
create policy "perfiles: crear el mío" on public.profiles for insert to authenticated with check (id = auth.uid());
create policy "perfiles: cambiar el mío" on public.profiles for update to authenticated using (id = auth.uid());

drop policy if exists "amigos: ver los míos" on public.follows;
drop policy if exists "amigos: agregar" on public.follows;
drop policy if exists "amigos: sacar" on public.follows;
create policy "amigos: ver los míos" on public.follows for select to authenticated
  using (follower = auth.uid() or followee = auth.uid());
create policy "amigos: agregar" on public.follows for insert to authenticated with check (follower = auth.uid());
create policy "amigos: sacar" on public.follows for delete to authenticated using (follower = auth.uid());

drop policy if exists "comentarios: ver los míos y de amigos" on public.reviews;
drop policy if exists "comentarios: escribir los míos" on public.reviews;
drop policy if exists "comentarios: cambiar los míos" on public.reviews;
drop policy if exists "comentarios: borrar los míos" on public.reviews;
create policy "comentarios: ver los míos y de amigos" on public.reviews for select to authenticated
  using (user_id = auth.uid() or public.are_friends(auth.uid(), user_id));
create policy "comentarios: escribir los míos" on public.reviews for insert to authenticated with check (user_id = auth.uid());
create policy "comentarios: cambiar los míos" on public.reviews for update to authenticated using (user_id = auth.uid());
create policy "comentarios: borrar los míos" on public.reviews for delete to authenticated using (user_id = auth.uid());

$UPDATE_V2_BODY
$V3_BODY
$V4_BODY
$V5_BODY
$V6_BODY""".trimStart()

    /** Actualización de la 0.30 del iPhone, para quien ya armó la base de datos antes (no borra nada). */
    val UPDATE_V2 = "-- Cómic Unlimited 0.30: pegar en Supabase → SQL Editor → Run (no borra nada)\n\n$UPDATE_V2_BODY"

    /** Actualización de la 0.8 de Android (0.54 del iPhone), para quien ya armó la base de datos antes (no borra nada).
     *  Trae también la de la 0.30, por si faltaba. */
    val UPDATE_V3 get() = "-- Cómic Unlimited 0.67 (Android 0.21): pegar en Supabase → SQL Editor → Run (no borra nada)\n\n$UPDATE_V2_BODY\n$V3_BODY\n$V4_BODY\n$V5_BODY\n$V6_BODY"

    /** 0.67: comunidades adentro del mismo servidor, permisos explícitos y tope de imágenes (igual que en el iPhone). */
    private val V6_BODY get() = """
-- 0.67: comunidades adentro del mismo servidor (se entra solo con invitación) y permisos explícitos
create table if not exists public.communities (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(btrim(name)) between 1 and 40),
  emoji text check (char_length(emoji) <= 8),
  code text unique not null,
  created_at timestamptz not null default now()
);
create table if not exists public.community_members (
  community_id uuid not null references public.communities(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  owner boolean not null default false,
  joined_at timestamptz not null default now(),
  primary key (community_id, user_id)
);
create index if not exists community_members_user on public.community_members (user_id);
-- Comentarios que quien creó la comunidad sacó de ahí, personas que echó y denuncias
create table if not exists public.community_hidden (
  community_id uuid not null references public.communities(id) on delete cascade,
  review_user uuid not null references public.profiles(id) on delete cascade,
  comic_key text not null,
  primary key (community_id, review_user, comic_key)
);
create table if not exists public.community_bans (
  community_id uuid not null references public.communities(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  primary key (community_id, user_id)
);
create table if not exists public.community_reports (
  community_id uuid not null references public.communities(id) on delete cascade,
  review_user uuid not null references public.profiles(id) on delete cascade,
  comic_key text not null,
  reporter uuid not null references public.profiles(id) on delete cascade,
  reason text check (char_length(reason) <= 300),
  created_at timestamptz not null default now(),
  primary key (community_id, review_user, comic_key, reporter)
);
alter table public.communities enable row level security;
alter table public.community_members enable row level security;
alter table public.community_hidden enable row level security;
alter table public.community_bans enable row level security;
alter table public.community_reports enable row level security;

create or replace function public.in_community(c uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from community_members where community_id = c and user_id = auth.uid());
$$;
create or replace function public.owns_community(c uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from community_members where community_id = c and user_id = auth.uid() and owner);
$$;
-- ¿Estoy en alguna comunidad con esta persona?
create or replace function public.shares_community(u uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from community_members a join community_members b using (community_id)
                 where a.user_id = auth.uid() and b.user_id = u);
$$;
-- ¿Puedo ver este comentario? (es mío, de un amigo, o de alguien que lo muestra en una comunidad donde estoy)
create or replace function public.can_see_review(u uuid, k text) returns boolean
language sql stable security definer set search_path = public as $$
  select public.can_see(auth.uid(), u) or exists (
    select 1 from community_members a join community_members b using (community_id)
      join reviews r on r.user_id = b.user_id and r.comic_key = k
    where a.user_id = auth.uid() and b.user_id = u
      and (r.rating is not null or r.thumbs is not null or r.comment is not null)
      and not exists (select 1 from community_hidden h where h.community_id = a.community_id
                      and h.review_user = u and h.comic_key = k));
$$;

-- Los miembros ven la comunidad y quiénes están; todo lo demás se hace con las funciones de abajo
drop policy if exists "comunidades: ver" on public.communities;
create policy "comunidades: ver" on public.communities for select to authenticated using (public.in_community(id));
drop policy if exists "comunidades: ver miembros" on public.community_members;
create policy "comunidades: ver miembros" on public.community_members for select to authenticated
  using (public.in_community(community_id));
drop policy if exists "comunidades: ver sacados" on public.community_hidden;
create policy "comunidades: ver sacados" on public.community_hidden for select to authenticated
  using (public.owns_community(community_id));
drop policy if exists "comunidades: ver denuncias" on public.community_reports;
create policy "comunidades: ver denuncias" on public.community_reports for select to authenticated
  using (public.owns_community(community_id));

-- Los perfiles ya no los ve cualquiera: solo quien se agregó con vos o comparte una comunidad
drop policy if exists "perfiles: ver" on public.profiles;
create policy "perfiles: ver" on public.profiles for select to authenticated
  using (id = auth.uid() or public.shares_community(id)
         or exists (select 1 from public.follows f where (f.follower = auth.uid() and f.followee = profiles.id)
                                                      or (f.followee = auth.uid() and f.follower = profiles.id)));
-- Para agregar a alguien hay que saber su nombre de usuario exacto
create or replace function public.find_profile(name text) returns table (id uuid, username text)
language sql stable security definer set search_path = public as $$
  select p.id, p.username from profiles p where p.username = lower(btrim(name)) and auth.uid() is not null;
$$;

-- Respuestas y reacciones: también en los comentarios de tus comunidades
drop policy if exists "respuestas: ver" on public.replies;
create policy "respuestas: ver" on public.replies for select to authenticated
  using (public.can_see_review(review_user, comic_key)
         and (public.can_see(auth.uid(), author) or public.shares_community(author)));
drop policy if exists "respuestas: escribir" on public.replies;
create policy "respuestas: escribir" on public.replies for insert to authenticated
  with check (author = auth.uid() and public.can_see_review(review_user, comic_key));
drop policy if exists "reacciones: ver" on public.reactions;
create policy "reacciones: ver" on public.reactions for select to authenticated
  using (public.can_see_review(review_user, comic_key)
         and (public.can_see(auth.uid(), user_id) or public.shares_community(user_id)));
drop policy if exists "reacciones: poner" on public.reactions;
create policy "reacciones: poner" on public.reactions for insert to authenticated
  with check (user_id = auth.uid() and public.can_see_review(review_user, comic_key));
drop policy if exists "reacciones: cambiar" on public.reactions;
create policy "reacciones: cambiar" on public.reactions for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid() and public.can_see_review(review_user, comic_key));

-- Si se va quien la creó, queda a cargo quien entró primero; si no queda nadie, se borra
create or replace function public.community_member_left() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from community_members where community_id = old.community_id) then
    delete from communities where id = old.community_id;
  elsif not exists (select 1 from community_members where community_id = old.community_id and owner) then
    update community_members set owner = true
    where community_id = old.community_id and user_id = (
      select user_id from community_members where community_id = old.community_id order by joined_at, user_id limit 1);
  end if;
  return null;
end;
$$;
drop trigger if exists community_member_left on public.community_members;
create trigger community_member_left after delete on public.community_members
  for each row execute function public.community_member_left();

-- Código de invitación al azar: 10 letras y números, sin los que se confunden (0/O, 1/I/L)
create or replace function public.new_community_code() returns text
language sql volatile set search_path = public as $$
  select string_agg(substr('ABCDEFGHJKMNPQRSTUVWXYZ23456789', 1 + get_byte(b, i) % 31, 1), '')
  from (select decode(replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''), 'hex') as b) x,
       unnest(array[0, 1, 2, 3, 4, 5, 9, 10, 11, 12]) as i;
$$;
create or replace function public.create_community(name text, emoji text default null) returns uuid
language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  if not exists (select 1 from profiles p where p.id = auth.uid()) then raise exception 'cu_sin_perfil'; end if;
  if (select count(*) from community_members m where m.user_id = auth.uid() and m.owner) >= 10 then
    raise exception 'cu_muchas_comunidades';
  end if;
  insert into communities (name, emoji, code)
    values (btrim(create_community.name), create_community.emoji, new_community_code()) returning id into c;
  insert into community_members (community_id, user_id, owner) values (c, auth.uid(), true);
  return c;
end;
$$;
-- Ver a qué comunidad invita un código antes de entrar
create or replace function public.peek_community(invite text) returns table (id uuid, name text, emoji text, members bigint)
language sql stable security definer set search_path = public as $$
  select c.id, c.name, c.emoji, (select count(*) from community_members m where m.community_id = c.id)
  from communities c where c.code = upper(btrim(invite)) and auth.uid() is not null;
$$;
create or replace function public.join_community(invite text) returns uuid
language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  if not exists (select 1 from profiles p where p.id = auth.uid()) then raise exception 'cu_sin_perfil'; end if;
  select id into c from communities where code = upper(btrim(invite)) for update;
  if c is null then raise exception 'cu_codigo_invalido'; end if;
  if exists (select 1 from community_bans where community_id = c and user_id = auth.uid()) then
    raise exception 'cu_no_podes_entrar';
  end if;
  if in_community(c) then return c; end if;
  if (select count(*) from community_members where community_id = c) >= 200 then raise exception 'cu_llena'; end if;
  insert into community_members (community_id, user_id) values (c, auth.uid());
  return c;
end;
$$;
create or replace function public.leave_community(c uuid) returns void
language sql security definer set search_path = public as $$
  delete from community_members where community_id = c and user_id = auth.uid();
$$;

-- Solo quien la administra
create or replace function public.edit_community(c uuid, new_name text, new_emoji text) returns void
language sql security definer set search_path = public as $$
  update communities set name = btrim(new_name), emoji = new_emoji where id = c and owns_community(c);
$$;
create or replace function public.renew_community_code(c uuid) returns text
language sql security definer set search_path = public as $$
  update communities set code = new_community_code() where id = c and owns_community(c) returning code;
$$;
create or replace function public.delete_community(c uuid) returns void
language sql security definer set search_path = public as $$
  delete from communities where id = c and owns_community(c);
$$;
create or replace function public.kick_from_community(c uuid, u uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not owns_community(c) or u = auth.uid() then raise exception 'cu_sin_permiso'; end if;
  insert into community_bans values (c, u) on conflict do nothing;
  delete from community_members where community_id = c and user_id = u;
  delete from community_reports where community_id = c and review_user = u;
end;
$$;
create or replace function public.hide_in_community(c uuid, u uuid, k text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not owns_community(c) then raise exception 'cu_sin_permiso'; end if;
  insert into community_hidden values (c, u, k) on conflict do nothing;
  delete from community_reports where community_id = c and review_user = u and comic_key = k;
end;
$$;
create or replace function public.dismiss_report(c uuid, u uuid, k text) returns void
language sql security definer set search_path = public as $$
  delete from community_reports where community_id = c and review_user = u and comic_key = k and owns_community(c);
$$;
-- Cualquier miembro puede denunciar un comentario que ve: le llega a quien administra
create or replace function public.report_in_community(c uuid, u uuid, k text, why text default null) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not in_community(c) or not can_see_review(u, k)
     or not exists (select 1 from community_members where community_id = c and user_id = u) then
    raise exception 'cu_sin_permiso';
  end if;
  insert into community_reports (community_id, review_user, comic_key, reporter, reason)
    values (c, u, k, auth.uid(), left(why, 300)) on conflict do nothing;
end;
$$;

-- En una comunidad se ven como mucho 3 imágenes por comentario: es para comentar un momento, no para leer el cómic ahí
create or replace function public.community_pages(p jsonb) returns jsonb
language sql immutable as $$
  select jsonb_agg(case when n > 3 then item - 'image' else item end order by pos)
  from (select item, pos, count(*) filter (where item ? 'image') over (order by pos) as n
        from jsonb_array_elements(case when jsonb_typeof(p) = 'array' then p else '[]'::jsonb end)
             with ordinality as t(item, pos)) x;
$$;
-- Los comentarios de una comunidad (sin el estado de tus listas: eso lo ven solo tus amigos)
create or replace function public.community_feed(c uuid, before timestamptz default null)
returns table (user_id uuid, comic_key text, cv_id integer, metron_id integer, kind text, title text, cover_url text,
               rating integer, thumbs integer, comment text, spoiler boolean, pages jsonb, updated_at timestamptz,
               username text, avatar text)
language sql stable security definer set search_path = public as $$
  select r.user_id, r.comic_key, r.cv_id, r.metron_id, r.kind, r.title, r.cover_url, r.rating, r.thumbs, r.comment,
         r.spoiler, community_pages(r.pages), r.updated_at, p.username, p.avatar
  from community_members m join reviews r on r.user_id = m.user_id join profiles p on p.id = r.user_id
  where m.community_id = c and in_community(c)
    and (r.rating is not null or r.thumbs is not null or r.comment is not null)
    and (before is null or r.updated_at < before)
    and not exists (select 1 from community_hidden h where h.community_id = c
                    and h.review_user = r.user_id and h.comic_key = r.comic_key)
  order by r.updated_at desc limit 60;
$$;
-- Lo que dicen de un cómic en todas tus comunidades (una sola vez por persona)
create or replace function public.community_reviews(k text)
returns table (user_id uuid, comic_key text, cv_id integer, metron_id integer, kind text, title text, cover_url text,
               rating integer, thumbs integer, comment text, spoiler boolean, pages jsonb, updated_at timestamptz,
               username text, avatar text)
language sql stable security definer set search_path = public as $$
  select r.user_id, r.comic_key, r.cv_id, r.metron_id, r.kind, r.title, r.cover_url, r.rating, r.thumbs, r.comment,
         r.spoiler, community_pages(r.pages), r.updated_at, p.username, p.avatar
  from reviews r join profiles p on p.id = r.user_id
  where r.comic_key = k and r.user_id <> auth.uid()
    and (r.rating is not null or r.thumbs is not null or r.comment is not null)
    and can_see_review(r.user_id, k)
  order by r.updated_at desc limit 100;
$$;

-- Imágenes: las ven vos, tus amigos y, si están en un comentario que mostrás ahí, tu comunidad (hasta 3 por comentario).
-- La foto de perfil la ven tus amigos y tus comunidades.
create or replace function public.can_see_file(path text) returns boolean
language sql stable security definer set search_path = public as $$
  select case when split_part(path, '/', 1) !~ '^[0-9a-f-]{36}$' then false
    else public.can_see(auth.uid(), split_part(path, '/', 1)::uuid)
      or (split_part(path, '/', 2) like 'perfil-%' and public.shares_community(split_part(path, '/', 1)::uuid))
      or exists (select 1 from reviews r, jsonb_array_elements(community_pages(r.pages)) item
                 where r.user_id = split_part(path, '/', 1)::uuid and r.pages is not null
                   and item ->> 'image' = path and can_see_review(r.user_id, r.comic_key)) end;
$$;
-- Tope: 100 imágenes por persona, para que el servidor no se llene (cambiar una que ya está no cuenta)
create or replace function public.room_for_file(path text) returns boolean
language sql stable security definer set search_path = public, storage as $$
  select exists (select 1 from storage.objects o where o.bucket_id = 'paginas' and o.name = path)
      or (select count(*) from storage.objects o where o.bucket_id = 'paginas'
          and o.name like auth.uid()::text || '/%') < 100;
$$;
drop policy if exists "paginas: ver" on storage.objects;
create policy "paginas: ver" on storage.objects for select to authenticated
  using (bucket_id = 'paginas' and public.can_see_file(name));
drop policy if exists "paginas: subir las mías" on storage.objects;
create policy "paginas: subir las mías" on storage.objects for insert to authenticated
  with check (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text and public.room_for_file(name));

-- Tu progreso guardado en la cuenta (leídos, listas, rutas, historial, por dónde ibas…): lo lee y lo cambia solo
-- cada persona, con estas funciones. `rev` cuenta los cambios: cada teléfono baja solo lo nuevo desde la última vez.
create table if not exists public.progress (
  user_id uuid not null references auth.users(id) on delete cascade,
  part text not null check (char_length(part) <= 20),
  item text not null check (char_length(item) <= 160),
  data jsonb,
  rev bigint not null,
  updated_at timestamptz not null default now(),
  primary key (user_id, part, item)
);
create index if not exists progress_rev on public.progress (user_id, rev);
create table if not exists public.progress_state (
  user_id uuid primary key references auth.users(id) on delete cascade,
  rev bigint not null default 0,
  epoch uuid not null default gen_random_uuid()
);
alter table public.progress enable row level security;
alter table public.progress_state enable row level security;
revoke all on public.progress, public.progress_state from anon, authenticated;

-- Lo que cambió desde `since` (de a 1000). `epoch` cambia si borraste lo guardado: el teléfono empieza de nuevo
create or replace function public.pull_progress(since bigint default 0) returns jsonb
language plpgsql security definer set search_path = public as $$
declare s progress_state; rows jsonb; last bigint; n integer;
begin
  if auth.uid() is null then raise exception 'cu_sin_permiso'; end if;
  insert into progress_state (user_id) values (auth.uid()) on conflict do nothing;
  select * into s from progress_state where user_id = auth.uid() for share;
  select coalesce(jsonb_agg(jsonb_build_array(x.part, x.item, x.data) order by x.rev), '[]'::jsonb), max(x.rev), count(*)
    into rows, last, n
    from (select * from progress where user_id = auth.uid() and rev > since order by rev limit 1000) x;
  return jsonb_build_object('rev', case when n = 1000 then last else s.rev end, 'epoch', s.epoch,
                            'rows', rows, 'more', n = 1000);
end;
$$;
-- Guardar cambios: [[parte, clave, datos o null], …]. Devuelve la cuenta nueva, o -1 si otro teléfono guardó algo
-- en el medio (hay que bajar eso primero, para no pisarlo)
create or replace function public.push_progress(since bigint, changes jsonb) returns bigint
language plpgsql security definer set search_path = public as $$
declare s progress_state; n integer;
begin
  if auth.uid() is null or jsonb_typeof(changes) <> 'array' then raise exception 'cu_sin_permiso'; end if;
  n := jsonb_array_length(changes);
  if n > 1000 or exists (select 1 from jsonb_array_elements(changes) c where octet_length(c::text) > 600000) then
    raise exception 'cu_mucho_progreso';
  end if;
  insert into progress_state (user_id) values (auth.uid()) on conflict do nothing;
  select * into s from progress_state where user_id = auth.uid() for update;
  if s.rev <> since then return -1; end if;
  if n = 0 then return s.rev; end if;
  insert into progress (user_id, part, item, data, rev)
    select distinct on (c ->> 0, c ->> 1) auth.uid(), c ->> 0, c ->> 1, nullif(c -> 2, 'null'::jsonb), s.rev + i
    from jsonb_array_elements(changes) with ordinality as t(c, i) order by c ->> 0, c ->> 1, i desc
    on conflict (user_id, part, item) do update set data = excluded.data, rev = excluded.rev, updated_at = now();
  -- Lo borrado hace más de un año ya no hace falta recordarlo
  delete from progress where user_id = auth.uid() and data is null and updated_at < now() - interval '1 year';
  if (select count(*) > 40000 or coalesce(sum(pg_column_size(data)), 0) > 20000000
      from progress where user_id = auth.uid()) then
    raise exception 'cu_mucho_progreso';
  end if;
  update progress_state set rev = s.rev + n where user_id = auth.uid();
  return s.rev + n;
end;
$$;
create or replace function public.forget_progress() returns void
language sql security definer set search_path = public as $$
  delete from progress where user_id = auth.uid();
  delete from progress_state where user_id = auth.uid();
$$;

-- Permisos explícitos: desde 2026 Supabase no se los da solo a las tablas nuevas. Las reglas de arriba siguen mandando.
grant usage on schema public to authenticated;
grant select, insert, update, delete on public.profiles, public.follows, public.reviews, public.replies,
  public.reactions, public.recommendations, public.activity, public.clubs, public.club_members,
  public.route_progress, public.profile_stats to authenticated;
revoke all on public.communities, public.community_members, public.community_hidden, public.community_bans,
  public.community_reports from anon, authenticated;
grant select on public.communities, public.community_members, public.community_hidden,
  public.community_reports to authenticated;
do $$
declare f record;
begin
  for f in select p.oid::regprocedure as sig from pg_proc p join pg_namespace n on n.oid = p.pronamespace
    where n.nspname = 'public' and p.proname in ('are_friends', 'can_see', 'in_club', 'club_owner', 'in_community',
      'owns_community', 'shares_community', 'can_see_review', 'find_profile', 'create_community', 'peek_community',
      'join_community', 'leave_community', 'edit_community', 'renew_community_code',
      'delete_community', 'kick_from_community', 'hide_in_community', 'dismiss_report', 'report_in_community',
      'community_pages', 'community_feed', 'community_reviews', 'can_see_file', 'room_for_file',
      'pull_progress', 'push_progress', 'forget_progress')
  loop
    execute 'revoke all on function ' || f.sig || ' from public, anon';
    execute 'grant execute on function ' || f.sig || ' to authenticated';
  end loop;
end;
$$;
create or replace function public.cu_schema() returns integer
language sql stable as $$ select 6 $$;
grant execute on function public.cu_schema() to authenticated;
notify pgrst, 'reload schema';
"""

    /** Lo nuevo de la 0.60 del iPhone (Android 0.14): tus números del año, medallas y favoritos, para tus amigos mutuos. */
    private val V5_BODY get() = """

-- 0.60: estadísticas, medallas y favoritos que compartís con tus amigos (los ven solo vos y tus amigos mutuos)
create table if not exists public.profile_stats (
  user_id uuid primary key default auth.uid() references public.profiles(id) on delete cascade,
  data jsonb not null check (jsonb_typeof(data) = 'object' and octet_length(data::text) <= 8000),
  updated_at timestamptz not null default now()
);
alter table public.profile_stats enable row level security;
drop policy if exists "estadisticas: ver" on public.profile_stats;
drop policy if exists "estadisticas: escribir" on public.profile_stats;
drop policy if exists "estadisticas: cambiar" on public.profile_stats;
drop policy if exists "estadisticas: borrar" on public.profile_stats;
create policy "estadisticas: ver" on public.profile_stats for select to authenticated
  using (public.can_see(auth.uid(), user_id));
create policy "estadisticas: escribir" on public.profile_stats for insert to authenticated with check (user_id = auth.uid());
create policy "estadisticas: cambiar" on public.profile_stats for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "estadisticas: borrar" on public.profile_stats for delete to authenticated using (user_id = auth.uid());
create or replace function public.cu_schema() returns integer
language sql stable as ${'$'}${'$'} select 5 ${'$'}${'$'};
grant execute on function public.cu_schema() to authenticated;
notify pgrst, 'reload schema';
""".trimEnd() + "\n"

    /** Lo nuevo de la 0.56 del iPhone (Android 0.10): cada persona puede borrar su propia cuenta (y todo lo suyo, en cascada).
     *  `cu_schema` solo sirve para que la app sepa que este texto ya se pegó. */
    private val V4_BODY get() = """

-- 0.56: borrar tu cuenta desde la app (solo la tuya: usa auth.uid())
create or replace function public.delete_me() returns void
language sql security definer set search_path = public, auth as ${'$'}${'$'}
  delete from auth.users where id = auth.uid();
${'$'}${'$'};
revoke all on function public.delete_me() from public, anon;
grant execute on function public.delete_me() to authenticated;
-- 0.56: páginas marcadas en un comentario (número de página, tu nota y, si la compartís, el nombre de su imagen)
alter table public.reviews add column if not exists pages jsonb
  check (pages is null or (jsonb_typeof(pages) = 'array' and jsonb_array_length(pages) <= 20
                           and octet_length(pages::text) <= 12000));
-- 0.56: imagen de cada página comentada (achicada, en Storage). La ven solo vos y tus amigos mutuos;
-- cada uno sube y borra solo lo suyo (carpeta = tu id).
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('paginas', 'paginas', false, 716800, array['image/jpeg'])
on conflict (id) do update set public = false, file_size_limit = 716800, allowed_mime_types = array['image/jpeg'];
drop policy if exists "paginas: ver" on storage.objects;
create policy "paginas: ver" on storage.objects for select to authenticated
  using (bucket_id = 'paginas' and ((storage.foldername(name))[1] = auth.uid()::text
         or public.can_see(auth.uid(), ((storage.foldername(name))[1])::uuid)));
drop policy if exists "paginas: subir las mías" on storage.objects;
create policy "paginas: subir las mías" on storage.objects for insert to authenticated
  with check (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "paginas: cambiar las mías" on storage.objects;
create policy "paginas: cambiar las mías" on storage.objects for update to authenticated
  using (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "paginas: borrar las mías" on storage.objects;
create policy "paginas: borrar las mías" on storage.objects for delete to authenticated
  using (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text);
create or replace function public.cu_schema() returns integer
language sql stable as ${'$'}${'$'} select 4 ${'$'}${'$'};
grant execute on function public.cu_schema() to authenticated;
notify pgrst, 'reload schema';
""".trimEnd() + "\n"

    /** Lo nuevo: respuestas, reacciones, spoilers, recomendaciones, actividad, clubes de lectura y rutas entre amigos.
     *  Todo se ve solo entre amigos mutuos; los clubes, solo sus miembros; cada uno escribe solo lo suyo. */
    private val V3_BODY get() = """
-- 0.54: respuestas, reacciones, spoilers, recomendaciones, actividad, clubes de lectura y rutas entre amigos
alter table public.reviews add column if not exists spoiler boolean not null default false;

-- ¿Puede "a" ver lo de "b"? (es lo suyo o son amigos)
create or replace function public.can_see(a uuid, b uuid) returns boolean
language sql stable security definer set search_path = public as ${'$'}${'$'}
  select a = b or public.are_friends(a, b);
${'$'}${'$'};

create table if not exists public.replies (
  id uuid primary key default gen_random_uuid(),
  review_user uuid not null references public.profiles(id) on delete cascade,
  comic_key text not null,
  author uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  body text not null check (char_length(body) between 1 and 1000),
  spoiler boolean not null default false,
  created_at timestamptz not null default now()
);
create index if not exists replies_review on public.replies (review_user, comic_key);
alter table public.replies enable row level security;
drop policy if exists "respuestas: ver" on public.replies;
drop policy if exists "respuestas: escribir" on public.replies;
drop policy if exists "respuestas: borrar" on public.replies;
create policy "respuestas: ver" on public.replies for select to authenticated
  using (public.can_see(auth.uid(), review_user) and public.can_see(auth.uid(), author));
create policy "respuestas: escribir" on public.replies for insert to authenticated
  with check (author = auth.uid() and public.can_see(auth.uid(), review_user));
create policy "respuestas: borrar" on public.replies for delete to authenticated
  using (author = auth.uid() or review_user = auth.uid());

create table if not exists public.reactions (
  review_user uuid not null references public.profiles(id) on delete cascade,
  comic_key text not null,
  user_id uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  emoji text not null check (emoji in ('🔥', '😂', '😢', '😮', '❤️')),
  created_at timestamptz not null default now(),
  primary key (review_user, comic_key, user_id)
);
alter table public.reactions enable row level security;
drop policy if exists "reacciones: ver" on public.reactions;
drop policy if exists "reacciones: poner" on public.reactions;
drop policy if exists "reacciones: cambiar" on public.reactions;
drop policy if exists "reacciones: sacar" on public.reactions;
create policy "reacciones: ver" on public.reactions for select to authenticated
  using (public.can_see(auth.uid(), review_user) and public.can_see(auth.uid(), user_id));
create policy "reacciones: poner" on public.reactions for insert to authenticated
  with check (user_id = auth.uid() and public.can_see(auth.uid(), review_user));
create policy "reacciones: cambiar" on public.reactions for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid() and public.can_see(auth.uid(), review_user));
create policy "reacciones: sacar" on public.reactions for delete to authenticated using (user_id = auth.uid());

create table if not exists public.recommendations (
  id uuid primary key default gen_random_uuid(),
  from_user uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  to_user uuid not null references public.profiles(id) on delete cascade,
  comic_key text not null,
  cv_id integer,
  metron_id integer,
  kind text,
  title text not null check (char_length(title) <= 300),
  cover_url text,
  note text check (char_length(note) <= 300),
  seen boolean not null default false,
  created_at timestamptz not null default now()
);
create index if not exists recommendations_to on public.recommendations (to_user, created_at desc);
alter table public.recommendations enable row level security;
drop policy if exists "recomendaciones: ver" on public.recommendations;
drop policy if exists "recomendaciones: mandar" on public.recommendations;
drop policy if exists "recomendaciones: marcar vista" on public.recommendations;
drop policy if exists "recomendaciones: borrar" on public.recommendations;
create policy "recomendaciones: ver" on public.recommendations for select to authenticated
  using (from_user = auth.uid() or to_user = auth.uid());
create policy "recomendaciones: mandar" on public.recommendations for insert to authenticated
  with check (from_user = auth.uid() and public.are_friends(auth.uid(), to_user));
create policy "recomendaciones: marcar vista" on public.recommendations for update to authenticated
  using (to_user = auth.uid()) with check (to_user = auth.uid());
create policy "recomendaciones: borrar" on public.recommendations for delete to authenticated
  using (from_user = auth.uid() or to_user = auth.uid());

create table if not exists public.activity (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  verb text not null check (verb in ('empezo', 'termino', 'medalla', 'ruta')),
  comic_key text,
  cv_id integer,
  kind text,
  title text not null check (char_length(title) <= 300),
  cover_url text,
  detail text check (char_length(detail) <= 200),
  created_at timestamptz not null default now()
);
create index if not exists activity_created on public.activity (created_at desc);
alter table public.activity enable row level security;
drop policy if exists "actividad: ver" on public.activity;
drop policy if exists "actividad: escribir" on public.activity;
drop policy if exists "actividad: borrar" on public.activity;
create policy "actividad: ver" on public.activity for select to authenticated
  using (public.can_see(auth.uid(), user_id));
create policy "actividad: escribir" on public.activity for insert to authenticated with check (user_id = auth.uid());
create policy "actividad: borrar" on public.activity for delete to authenticated using (user_id = auth.uid());

create table if not exists public.clubs (
  id uuid primary key default gen_random_uuid(),
  owner uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  name text not null check (char_length(name) between 1 and 80),
  kind text not null check (kind in ('arc', 'list', 'route')),
  target text not null check (char_length(target) <= 80),
  cover_url text,
  items jsonb not null default '[]' check (jsonb_typeof(items) = 'array' and jsonb_array_length(items) <= 1000),
  created_at timestamptz not null default now()
);
create table if not exists public.club_members (
  club_id uuid not null references public.clubs(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  read_ids integer[] not null default '{}' check (cardinality(read_ids) <= 1000),
  updated_at timestamptz not null default now(),
  primary key (club_id, user_id)
);
alter table public.clubs enable row level security;
alter table public.club_members enable row level security;

create or replace function public.in_club(c uuid, u uuid) returns boolean
language sql stable security definer set search_path = public as ${'$'}${'$'}
  select exists (select 1 from club_members where club_id = c and user_id = u);
${'$'}${'$'};
create or replace function public.club_owner(c uuid) returns uuid
language sql stable security definer set search_path = public as ${'$'}${'$'}
  select owner from clubs where id = c;
${'$'}${'$'};

drop policy if exists "clubes: ver" on public.clubs;
drop policy if exists "clubes: crear" on public.clubs;
drop policy if exists "clubes: cambiar" on public.clubs;
drop policy if exists "clubes: borrar" on public.clubs;
create policy "clubes: ver" on public.clubs for select to authenticated
  using (owner = auth.uid() or public.in_club(id, auth.uid()));
create policy "clubes: crear" on public.clubs for insert to authenticated with check (owner = auth.uid());
create policy "clubes: cambiar" on public.clubs for update to authenticated
  using (owner = auth.uid()) with check (owner = auth.uid());
create policy "clubes: borrar" on public.clubs for delete to authenticated using (owner = auth.uid());

drop policy if exists "miembros: ver" on public.club_members;
drop policy if exists "miembros: sumar" on public.club_members;
drop policy if exists "miembros: avance" on public.club_members;
drop policy if exists "miembros: salir" on public.club_members;
create policy "miembros: ver" on public.club_members for select to authenticated
  using (public.in_club(club_id, auth.uid()));
create policy "miembros: sumar" on public.club_members for insert to authenticated
  with check (public.club_owner(club_id) = auth.uid()
              and (user_id = auth.uid() or public.are_friends(auth.uid(), user_id)));
create policy "miembros: avance" on public.club_members for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "miembros: salir" on public.club_members for delete to authenticated
  using (user_id = auth.uid() or public.club_owner(club_id) = auth.uid());

create table if not exists public.route_progress (
  user_id uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  route text not null check (char_length(route) <= 40),
  points integer not null default 0,
  medals integer not null default 0,
  eras integer not null default 0,
  issues integer not null default 0,
  updated_at timestamptz not null default now(),
  primary key (user_id, route)
);
alter table public.route_progress enable row level security;
drop policy if exists "rutas: ver" on public.route_progress;
drop policy if exists "rutas: escribir" on public.route_progress;
drop policy if exists "rutas: cambiar" on public.route_progress;
create policy "rutas: ver" on public.route_progress for select to authenticated
  using (public.can_see(auth.uid(), user_id));
create policy "rutas: escribir" on public.route_progress for insert to authenticated with check (user_id = auth.uid());
create policy "rutas: cambiar" on public.route_progress for update to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid());
notify pgrst, 'reload schema';
""".trimStart()

    private val UPDATE_V2_BODY get() = """
-- 0.30: perfiles (nombre, bio, emoji, compartir listas, cuántos leíste) y listas compartidas
alter table public.profiles add column if not exists display_name text check (char_length(display_name) <= 40);
alter table public.profiles add column if not exists bio text check (char_length(bio) <= 200);
alter table public.profiles add column if not exists avatar text check (char_length(avatar) <= 8);
alter table public.profiles add column if not exists share_lists boolean not null default true;
alter table public.profiles add column if not exists read_count integer not null default 0;
alter table public.reviews add column if not exists status text check (status in ('quiero', 'leyendo', 'leido'));
notify pgrst, 'reload schema';
""".trimStart()
}
