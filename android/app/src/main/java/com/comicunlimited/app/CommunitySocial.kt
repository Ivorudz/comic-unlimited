package com.comicunlimited.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

// Lo nuevo de la comunidad (0.8, como CommunitySocial.swift del iPhone 0.54), todo entre amigos:
// respuestas y reacciones, spoilers, recomendar un cómic, clubes de lectura, actividad y rutas entre amigos.
// Las reglas de privacidad están en la base de datos (CommunitySetup). La actividad y el avance en las rutas
// se comparten solo si "Compartir mis listas con mis amigos" está prendido.

data class ReplyItem(
    val id: String, val reviewUser: String, val comicKey: String, val author: String, val body: String,
    val spoiler: Boolean, val createdAt: String?, val name: String?, val avatar: String?,
) {
    val username get() = name ?: "alguien"
    val date get() = Community.dateMillis(createdAt)

    companion object {
        fun from(o: JSONObject): ReplyItem {
            val p = o.optJSONObject("who")
            return ReplyItem(o.optString("id"), o.optString("review_user"), o.optString("comic_key"), o.optString("author"),
                             o.optString("body"), o.optBoolean("spoiler", false), o.str("created_at"), p?.str("username"), p?.str("avatar"))
        }
    }
}

data class ReactionItem(val reviewUser: String, val comicKey: String, val userID: String, val emoji: String)

data class Recommendation(
    val id: String, val fromUser: String, val comicKey: String, val cvID: Int?, val metronID: Int?, val kind: String?,
    val title: String, val coverURL: String?, val note: String?, val seen: Boolean, val createdAt: String?,
    val name: String?, val avatar: String?,
) {
    val username get() = name ?: "alguien"

    companion object {
        fun from(o: JSONObject): Recommendation {
            val p = o.optJSONObject("sender")
            return Recommendation(o.optString("id"), o.optString("from_user"), o.optString("comic_key"), o.int("cv_id"), o.int("metron_id"),
                                  o.str("kind"), o.optString("title"), o.str("cover_url"), o.str("note"), o.optBoolean("seen", false),
                                  o.str("created_at"), p?.str("username"), p?.str("avatar"))
        }
    }
}

enum class ActivityVerb(val raw: String) { STARTED("empezo"), FINISHED("termino"), MEDAL("medalla"), ROUTE("ruta") }

data class ActivityItem(
    val id: String, val userID: String, val verb: String, val cvID: Int?, val kind: String?, val title: String,
    val coverURL: String?, val detail: String?, val createdAt: String?, val name: String?, val avatar: String?,
) {
    val username get() = name ?: "alguien"
    val action get() = when (verb) {
        "empezo" -> "empezó"
        "termino" -> "terminó"
        "medalla" -> "ganó una medalla en"
        "ruta" -> "terminó la ruta"
        else -> "leyó"
    }

    companion object {
        fun from(o: JSONObject): ActivityItem {
            val p = o.optJSONObject("who")
            return ActivityItem(o.optString("id"), o.optString("user_id"), o.optString("verb"), o.int("cv_id"), o.str("kind"),
                                o.optString("title"), o.str("cover_url"), o.str("detail"), o.str("created_at"), p?.str("username"), p?.str("avatar"))
        }
    }
}

/** Un número de un club: código de Comic Vine, título y link de la tapa. */
data class ClubItem(val id: Int, val t: String?, val c: String?) {
    fun toJson() = JSONObject().apply { put("id", id); t?.let { put("t", it.take(200)) }; c?.let { put("c", it) } }
}

data class Club(
    val id: String, val owner: String, val name: String, val kind: String, val target: String,
    val coverURL: String?, val items: List<ClubItem>,
) {
    val kindLabel get() = when (kind) { "arc" -> "Arco"; "route" -> "Ruta"; else -> "Lista" }
    val cover get() = coverURL ?: items.firstOrNull { it.c != null }?.c

    companion object {
        fun from(o: JSONObject) = Club(
            o.optString("id"), o.optString("owner"), o.optString("name"), o.optString("kind"), o.optString("target"), o.str("cover_url"),
            (o.optJSONArray("items") ?: JSONArray()).objectList().mapNotNull { i -> i.int("id")?.let { ClubItem(it, i.str("t"), i.str("c")) } },
        )
    }
}

data class ClubMember(val clubID: String, val userID: String, val readIDs: Set<Int>, val name: String?, val avatar: String?) {
    val username get() = name ?: "alguien"

    companion object {
        fun from(o: JSONObject): ClubMember {
            val p = o.optJSONObject("who")
            val ids = o.optJSONArray("read_ids") ?: JSONArray()
            return ClubMember(o.optString("club_id"), o.optString("user_id"), (0 until ids.length()).map { ids.optInt(it) }.toSet(),
                              p?.str("username"), p?.str("avatar"))
        }
    }
}

data class RouteProgressRow(val userID: String, val route: String, val points: Int, val medals: Int, val issues: Int,
                            val name: String?, val avatar: String?) {
    val username get() = name ?: "alguien"

    companion object {
        fun from(o: JSONObject): RouteProgressRow {
            val p = o.optJSONObject("who")
            return RouteProgressRow(o.optString("user_id"), o.optString("route"), o.optInt("points"), o.optInt("medals"), o.optInt("issues"),
                                    p?.str("username"), p?.str("avatar"))
        }
    }
}

/** Perfil mínimo para mostrar la "foto" de alguien. */
fun profileOf(id: String, name: String?, avatar: String?) = CommunityProfile(id, name ?: "alguien", avatar = avatar)

/** "hace 5 min", "hace 2 días"… */
fun ago(millis: Long?): String {
    if (millis == null) return ""
    val minutes = (System.currentTimeMillis() - millis) / 60_000
    return when {
        minutes < 1 -> "recién"
        minutes < 60 -> "hace $minutes min"
        minutes < 60 * 24 -> "hace ${minutes / 60} h"
        minutes < 60 * 24 * 30 -> "hace ${minutes / (60 * 24)} ${if (minutes / (60 * 24) == 1L) "día" else "días"}"
        else -> shortDate(millis)
    }
}

object Social {
    val EMOJIS = listOf("🔥", "😂", "😢", "😮", "❤️")

    /** Reacciones y cuántas respuestas tiene cada comentario ("usuario|cómic"). */
    val reactions = mutableStateMapOf<String, List<ReactionItem>>()
    val replyCounts = mutableStateMapOf<String, Int>()
    /** Comentarios con spoiler que ya destapaste. */
    val revealed = mutableStateListOf<String>()

    /** Un comentario con spoilers queda tapado hasta tocarlo (los tuyos nunca: ya sabés qué dicen). */
    fun isHidden(review: RemoteReview): Boolean =
        review.spoiler && review.id !in revealed && review.userID != Community.myID

    var recommendations by mutableStateOf<List<Recommendation>>(emptyList())
        private set
    var repliesToMe by mutableStateOf<List<ReplyItem>>(emptyList())
        private set
    var activity by mutableStateOf<List<ActivityItem>>(emptyList())
        private set
    var clubs by mutableStateOf<List<Club>>(emptyList())
        private set
    var routeRows by mutableStateOf<List<RouteProgressRow>>(emptyList())
        private set

    private val me get() = Community.myID

    // MARK: Novedades (0.10): aviso al abrir la app y número en la pestaña Comunidad

    /** Texto del aviso de arriba ("@ana te respondió · 1 recomendación nueva"), o null. */
    var newsBanner by mutableStateOf<String?>(null)
    private const val REPLIES_SEEN_KEY = "community.repliesSeen"
    /** Cambia cuando marcás las respuestas como vistas (para que se actualice el número). */
    private var repliesSeenStamp by mutableStateOf(0)

    /** Respuestas que todavía no viste en la pestaña Comunidad. */
    val newReplies: List<ReplyItem>
        get() {
            repliesSeenStamp
            val seen = Settings.prefs.getLong(Community.scoped(REPLIES_SEEN_KEY), 0L)
            return repliesToMe.filter { (it.date ?: 0L) > seen }
        }

    /** El número rojo de la pestaña Comunidad. */
    val badgeCount: Int
        get() {
            if (!Community.isLoggedIn || Community.me == null) return 0
            return Community.requests.size + if (Community.social) unseenRecommendations + newReplies.size else 0
        }

    /** Al abrir la app (o volver a ella): ¿hay algo nuevo? */
    suspend fun checkNews() {
        if (!Community.isLoggedIn || Community.me == null) return
        Community.loadFriends()
        if (Community.social) {
            loadRecommendations()
            loadRepliesToMe()
        }
        val parts = mutableListOf<String>()
        val replies = newReplies
        when {
            replies.size == 1 -> parts += "@${replies[0].username} te respondió"
            replies.size > 1 -> parts += "${replies.size} respuestas nuevas"
        }
        val recs = recommendations.filter { !it.seen }
        when {
            recs.size == 1 -> parts += "@${recs[0].username} te recomendó ${recs[0].title}"
            recs.size > 1 -> parts += "${recs.size} recomendaciones nuevas"
        }
        val requests = Community.requests
        when {
            requests.size == 1 -> parts += "@${requests[0].username} te quiere agregar"
            requests.size > 1 -> parts += "${requests.size} pedidos de amistad"
        }
        newsBanner = parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** Ya viste la pestaña Comunidad: las respuestas dejan de contar como nuevas. */
    fun markRepliesSeen() {
        Settings.prefs.edit().putLong(Community.scoped(REPLIES_SEEN_KEY), System.currentTimeMillis()).apply()
        repliesSeenStamp++
        newsBanner = null
    }

    fun reset() {
        newsBanner = null
        reactions.clear(); replyCounts.clear(); revealed.clear()
        recommendations = emptyList(); repliesToMe = emptyList(); activity = emptyList(); clubs = emptyList(); routeRows = emptyList()
    }

    // MARK: Lo último que se vio, guardado en el teléfono (CommunityCache.kt)

    fun restore(saved: CommunityCache) {
        reactions.putAll(saved.reactions)
        replyCounts.putAll(saved.replyCounts)
        recommendations = saved.recommendations.filter { !Community.isMuted(it.fromUser) }
        repliesToMe = saved.replies.filter { !Community.isMuted(it.author) }
        activity = saved.activity.filter { !Community.isMuted(it.userID) }
        clubs = saved.clubs
        routeRows = saved.routeRows
    }

    fun cache(account: String, feed: List<RemoteReview>, friends: List<CommunityProfile>, requests: List<CommunityProfile>,
              pending: List<CommunityProfile>) =
        CommunityCache(account, feed, friends, requests, pending, recommendations, repliesToMe, activity, clubs, routeRows,
                       reactions.toMap(), replyCounts.toMap(), Groups.mine, Groups.feeds.toMap())

    fun key(user: String, comicKey: String) = "$user|$comicKey"
    private fun safeKey(k: String) = k.isNotEmpty() && k.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    private fun enc(s: String) = Community.enc(s)
    private fun now() = Instant.now().toString()

    /** Todo lo de la pestaña Comunidad, de una vez. */
    suspend fun loadHome(feed: List<RemoteReview>) {
        val mine = me ?: return
        if (!Community.social) return
        loadReactions(feed.map { it.userID to it.comicKey } + RealLibrary.reviews.take(40).map { mine to it.key })
        loadRecommendations()
        loadRepliesToMe()
        loadActivity()
        loadClubs()
        syncMyProgress()
        SharedStatsStore.sync()
        loadRouteRows()
        clubs.forEach { syncProgress(it) }
    }

    // MARK: Reacciones y respuestas

    suspend fun loadReactions(pairs: List<Pair<String, String>>) {
        if (!Community.social || pairs.isEmpty()) return
        val keys = pairs.map { it.second }.filter { safeKey(it) }.distinct()
        if (keys.size > 80) return keys.chunked(80).forEach { some -> loadReactions(pairs.filter { it.second in some }) }
        if (keys.isEmpty()) return
        val filter = "comic_key=in.(${keys.joinToString(",")})"
        // Sin internet quedan las que ya se veían.
        val found = runCatching { Community.restList("reactions?select=review_user,comic_key,user_id,emoji&$filter&limit=2000") }.getOrNull() ?: return
        val refs = runCatching { Community.restList("replies?select=review_user,comic_key&$filter&limit=2000") }.getOrNull() ?: return
        val wanted = pairs.map { key(it.first, it.second) }.toSet()
        val newReactions = wanted.associateWith { mutableListOf<ReactionItem>() }
        val newCounts = wanted.associateWith { 0 }.toMutableMap()
        found.forEach { o ->
            val k = key(o.optString("review_user"), o.optString("comic_key"))
            newReactions[k]?.add(ReactionItem(o.optString("review_user"), o.optString("comic_key"), o.optString("user_id"), o.optString("emoji")))
        }
        refs.forEach { o ->
            val k = key(o.optString("review_user"), o.optString("comic_key"))
            if (k in wanted) newCounts[k] = (newCounts[k] ?: 0) + 1
        }
        reactions.putAll(newReactions)
        replyCounts.putAll(newCounts)
    }

    fun myReaction(user: String, comicKey: String): String? {
        val mine = me ?: return null
        return reactions[key(user, comicKey)]?.firstOrNull { it.userID == mine }?.emoji
    }

    /** Poner, cambiar o sacar (null) tu reacción. */
    suspend fun react(emoji: String?, user: String, comicKey: String) {
        val mine = me ?: return
        if (!Community.social) return
        val k = key(user, comicKey)
        val list = (reactions[k] ?: emptyList()).filter { it.userID != mine }.toMutableList()
        if (emoji != null) list.add(ReactionItem(user, comicKey, mine, emoji))
        reactions[k] = list
        runCatching {
            if (emoji != null) {
                Community.rest("POST", "reactions?on_conflict=review_user,comic_key,user_id",
                               JSONArray().put(JSONObject().put("review_user", user).put("comic_key", comicKey).put("user_id", mine).put("emoji", emoji)),
                               prefer = "resolution=merge-duplicates,return=minimal")
            } else {
                Community.rest("DELETE", "reactions?review_user=eq.$user&comic_key=eq.${enc(comicKey)}&user_id=eq.$mine", prefer = "return=minimal")
            }
        }
    }

    private const val REPLY_COLUMNS = "id,review_user,comic_key,author,body,spoiler,created_at,who:profiles!replies_author_fkey(username,avatar)"

    suspend fun replies(user: String, comicKey: String): List<ReplyItem> =
        Community.restList("replies?select=$REPLY_COLUMNS&review_user=eq.$user&comic_key=eq.${enc(comicKey)}&order=created_at.asc&limit=300")
            .map { ReplyItem.from(it) }.filter { !Community.isMuted(it.author) }

    suspend fun reply(text: String, spoiler: Boolean, user: String, comicKey: String) {
        val mine = me ?: throw CommunityException("Entrá con tu cuenta de la comunidad.")
        val clean = text.trim().take(1000)
        if (clean.isEmpty()) return
        Community.rest("POST", "replies", JSONObject().put("review_user", user).put("comic_key", comicKey).put("author", mine)
            .put("body", clean).put("spoiler", spoiler), prefer = "return=minimal")
        val k = key(user, comicKey)
        replyCounts[k] = (replyCounts[k] ?: 0) + 1
    }

    suspend fun deleteReply(reply: ReplyItem) {
        Community.rest("DELETE", "replies?id=eq.${reply.id}", prefer = "return=minimal")
        val k = key(reply.reviewUser, reply.comicKey)
        replyCounts[k] = ((replyCounts[k] ?: 1) - 1).coerceAtLeast(0)
        repliesToMe = repliesToMe.filter { it.id != reply.id }
    }

    /** Lo que te respondieron a tus comentarios. */
    suspend fun loadRepliesToMe() {
        val mine = me ?: return
        if (!Community.social) return
        repliesToMe = runCatching {
            Community.restList("replies?select=$REPLY_COLUMNS&review_user=eq.$mine&author=neq.$mine&order=created_at.desc&limit=20").map { ReplyItem.from(it) }
                .filter { !Community.isMuted(it.author) }
        }.getOrDefault(repliesToMe)
    }

    // MARK: Recomendaciones

    private const val REC_COLUMNS = "id,from_user,to_user,comic_key,cv_id,metron_id,kind,title,cover_url,note,seen,created_at,sender:profiles!recommendations_from_user_fkey(username,avatar)"

    val unseenRecommendations get() = recommendations.count { !it.seen }

    suspend fun loadRecommendations() {
        val mine = me ?: return
        if (!Community.social) return
        recommendations = runCatching {
            Community.restList("recommendations?select=$REC_COLUMNS&to_user=eq.$mine&order=created_at.desc&limit=30").map { Recommendation.from(it) }
                .filter { !Community.isMuted(it.fromUser) }
        }.getOrDefault(recommendations)
    }

    suspend fun recommend(entry: RealEntry, friends: List<String>, note: String) {
        val mine = me ?: throw CommunityException("Entrá con tu cuenta de la comunidad.")
        val cleanNote = note.trim().take(300)
        val rows = JSONArray()
        friends.forEach { friend ->
            rows.put(JSONObject().apply {
                put("from_user", mine); put("to_user", friend); put("comic_key", entry.key); put("kind", entry.kind.raw)
                put("title", entry.title.take(300))
                if (entry.id > 0) put("cv_id", entry.id) else put("metron_id", -entry.id)
                entry.coverURL?.let { put("cover_url", it) }
                if (cleanNote.isNotEmpty()) put("note", cleanNote)
            })
        }
        if (rows.length() == 0) return
        Community.rest("POST", "recommendations", rows, prefer = "return=minimal")
    }

    suspend fun markSeen(item: Recommendation) {
        if (item.seen) return
        recommendations = recommendations.map { if (it.id == item.id) it.copy(seen = true) else it }
        runCatching { Community.rest("PATCH", "recommendations?id=eq.${item.id}", JSONObject().put("seen", true), prefer = "return=minimal") }
    }

    suspend fun remove(item: Recommendation) {
        recommendations = recommendations.filter { it.id != item.id }
        runCatching { Community.rest("DELETE", "recommendations?id=eq.${item.id}", prefer = "return=minimal") }
    }

    // MARK: Actividad

    private const val ACTIVITY_COLUMNS = "id,user_id,verb,comic_key,cv_id,kind,title,cover_url,detail,created_at,who:profiles!activity_user_id_fkey(username,avatar)"
    private const val POSTED_KEY = "community.activityPosted"

    suspend fun loadActivity() {
        val mine = me ?: return
        if (!Community.social) return
        activity = runCatching {
            Community.restList("activity?select=$ACTIVITY_COLUMNS&user_id=neq.$mine&order=created_at.desc&limit=100").map { ActivityItem.from(it) }
                .filter { !Community.isMuted(it.userID) }
        }.getOrDefault(activity)
    }

    /** Empezaste o terminaste un número: lo ven tus amigos (si compartís tus listas). Una sola vez por número. */
    suspend fun postActivity(verb: ActivityVerb, entry: RealEntry) {
        val mine = me ?: return
        if (!Community.social || !Community.sharesLists) return
        if (!remember("${verb.raw}|${entry.key}")) return
        runCatching {
            Community.rest("POST", "activity", JSONObject().apply {
                put("user_id", mine); put("verb", verb.raw); put("comic_key", entry.key); put("kind", "issue"); put("title", entry.title.take(300))
                if (entry.id > 0) put("cv_id", entry.id)
                entry.coverURL?.let { put("cover_url", it) }
            }, prefer = "return=minimal")
        }
    }

    private suspend fun postMilestone(verb: ActivityVerb, title: String, detail: String) {
        val mine = me ?: return
        if (!Community.social || !Community.sharesLists) return
        runCatching {
            Community.rest("POST", "activity", JSONObject().put("user_id", mine).put("verb", verb.raw).put("title", title.take(300))
                .put("detail", detail.take(200)), prefer = "return=minimal")
        }
    }

    /** Anota lo que ya se publicó (para no repetirlo). Devuelve false si ya estaba. */
    private fun remember(mark: String): Boolean {
        val saved = runCatching { JSONArray(Settings.prefs.getString(Community.scoped(POSTED_KEY), "[]")) }.getOrDefault(JSONArray())
        val list = (0 until saved.length()).map { saved.optString(it) }.toMutableList()
        if (mark in list) return false
        list.add(mark)
        Settings.prefs.edit().putString(Community.scoped(POSTED_KEY), JSONArray(list.takeLast(800)).toString()).apply()
        return true
    }

    // MARK: Rutas entre amigos

    const val ROUTE_COLUMNS = "user_id,route,points,medals,eras,issues,who:profiles!route_progress_user_id_fkey(username,avatar)"
    private const val ROUTE_SENT_KEY = "community.routeProgress"

    /** Sube tus puntos de cada ruta (solo si cambiaron). Si ganaste una medalla o terminaste una ruta, lo cuenta. */
    suspend fun syncMyProgress() {
        val mine = me ?: return
        if (!Community.social || AccountProgress.holdsSharing) return
        val sent = runCatching { JSONObject(Settings.prefs.getString(Community.scoped(ROUTE_SENT_KEY), "{}") ?: "{}") }.getOrDefault(JSONObject())
        if (!Community.sharesLists) {
            // No compartís tus listas: se borra tu avance de las rutas (una vez).
            if (sent.length() > 0) {
                runCatching { Community.rest("DELETE", "route_progress?user_id=eq.$mine", prefer = "return=minimal") }
                Settings.prefs.edit().remove(Community.scoped(ROUTE_SENT_KEY)).apply()
            }
            return
        }
        val read = GuideProgress.readSet()
        val rows = JSONArray()
        val milestones = mutableListOf<Triple<ActivityVerb, String, String>>()
        RouteInfo.all.forEach { info ->
            val route = GuideRoutesStore.route(info.id) ?: return@forEach
            val s = GuideProgress.score(route, read)
            val signature = "${s.points}|${s.medals}|${s.issues}|${s.eras}|${s.routesDone}"
            val old = sent.str(info.id)
            if (old == signature || (old == null && s.issues == 0)) return@forEach
            if (old != null) {
                val parts = old.split("|").map { it.toIntOrNull() ?: 0 }
                val oldMedals = parts.getOrElse(1) { 0 }
                val oldDone = parts.getOrElse(4) { 0 }
                if (s.routesDone == 1 && oldDone == 0) milestones.add(Triple(ActivityVerb.ROUTE, route.title, "¡Leyó todo lo esencial!"))
                else if (s.medals > oldMedals) milestones.add(Triple(ActivityVerb.MEDAL, route.title, "${s.medals} de ${s.eras} medallas"))
            }
            rows.put(JSONObject().put("user_id", mine).put("route", info.id).put("points", s.points).put("medals", s.medals)
                .put("eras", s.eras).put("issues", s.issues).put("updated_at", now()))
            sent.put(info.id, signature)
        }
        if (rows.length() == 0) return
        runCatching {
            Community.rest("POST", "route_progress?on_conflict=user_id,route", rows, prefer = "resolution=merge-duplicates,return=minimal")
            Settings.prefs.edit().putString(Community.scoped(ROUTE_SENT_KEY), sent.toString()).apply()
            milestones.forEach { (verb, title, detail) -> postMilestone(verb, title, detail) }
        }
    }

    suspend fun loadRouteRows() {
        if (!Community.social) return
        routeRows = runCatching {
            Community.restList("route_progress?select=$ROUTE_COLUMNS&order=points.desc&limit=500").map { RouteProgressRow.from(it) }
        }.getOrDefault(routeRows)
    }

    /** Puntos de vos y tus amigos en una ruta. */
    suspend fun ranking(route: String): List<RouteProgressRow> {
        if (!Community.social) return emptyList()
        syncMyProgress()
        return runCatching {
            Community.restList("route_progress?select=$ROUTE_COLUMNS&route=eq.${enc(route)}&order=points.desc&limit=50").map { RouteProgressRow.from(it) }
        }.getOrDefault(emptyList())
    }

    // MARK: Clubes de lectura

    private const val CLUB_COLUMNS = "id,owner,name,kind,target,cover_url,items,created_at"
    private const val MEMBER_COLUMNS = "club_id,user_id,read_ids,updated_at,who:profiles!club_members_user_id_fkey(username,avatar)"
    private const val CLUB_SENT_KEY = "community.clubProgress"

    suspend fun loadClubs() {
        if (!Community.social) return
        clubs = runCatching { Community.restList("clubs?select=$CLUB_COLUMNS&order=created_at.desc&limit=50").map { Club.from(it) } }
            .getOrDefault(clubs)
    }

    suspend fun club(id: String): Club? = Community.restList("clubs?select=$CLUB_COLUMNS&id=eq.$id").firstOrNull()?.let { Club.from(it) }

    suspend fun members(clubID: String): List<ClubMember> =
        Community.restList("club_members?select=$MEMBER_COLUMNS&club_id=eq.$clubID").map { ClubMember.from(it) }

    /** Lo que leíste de un club: tus archivos terminados, lo marcado en las rutas y lo que está en "Leído". */
    fun myReadIDs(items: List<ClubItem>): List<Int> {
        val read = GuideProgress.readSet().toMutableSet()
        RealLibrary.entries.values.forEach { if (it.isIssue && it.status == ReadStatus.READ && it.id > 0) read.add(it.id) }
        return items.map { it.id }.filter { it in read }
    }

    /** Crea un club con vos y los amigos elegidos. */
    suspend fun createClub(name: String, kind: String, target: String, cover: String?, items: List<ClubItem>, friends: List<String>) {
        val mine = me ?: throw CommunityException("Entrá con tu cuenta de la comunidad.")
        val body = JSONObject().apply {
            put("owner", mine); put("name", name.trim().take(80).ifEmpty { "Club de lectura" }); put("kind", kind); put("target", target.take(80))
            put("items", JSONArray(items.take(1000).map { it.toJson() }))
            cover?.let { put("cover_url", it) }
        }
        val text = Community.rest("POST", "clubs", body, prefer = "return=representation")
        val id = runCatching { JSONArray(text).getJSONObject(0).getString("id") }.getOrNull()
            ?: throw CommunityException("No se pudo crear el club.")
        val myRead = myReadIDs(items)
        val rows = JSONArray()
        (listOf(mine) + friends.filter { it != mine }).forEach { user ->
            rows.put(JSONObject().put("club_id", id).put("user_id", user).put("read_ids", JSONArray(if (user == mine) myRead else emptyList<Int>())))
        }
        Community.rest("POST", "club_members", rows, prefer = "return=minimal")
        loadClubs()
    }

    suspend fun addMembers(friends: List<String>, clubID: String) {
        val rows = JSONArray()
        friends.forEach { rows.put(JSONObject().put("club_id", clubID).put("user_id", it).put("read_ids", JSONArray())) }
        if (rows.length() == 0) return
        Community.rest("POST", "club_members?on_conflict=club_id,user_id", rows, prefer = "resolution=ignore-duplicates,return=minimal")
    }

    suspend fun removeMember(userID: String, clubID: String) {
        Community.rest("DELETE", "club_members?club_id=eq.$clubID&user_id=eq.$userID", prefer = "return=minimal")
        if (userID == me) clubs = clubs.filter { it.id != clubID }
    }

    suspend fun deleteClub(clubID: String) {
        Community.rest("DELETE", "clubs?id=eq.$clubID", prefer = "return=minimal")
        clubs = clubs.filter { it.id != clubID }
    }

    /** Sube qué leíste de un club (solo si cambió). */
    suspend fun syncProgress(club: Club) {
        val mine = me ?: return
        if (!Community.social || club.items.isEmpty()) return
        val ids = myReadIDs(club.items)
        val sent = runCatching { JSONObject(Settings.prefs.getString(Community.scoped(CLUB_SENT_KEY), "{}") ?: "{}") }.getOrDefault(JSONObject())
        val signature = ids.joinToString(",")
        if (sent.str(club.id) == signature) return
        runCatching {
            Community.rest("PATCH", "club_members?club_id=eq.${club.id}&user_id=eq.$mine",
                           JSONObject().put("read_ids", JSONArray(ids)).put("updated_at", now()), prefer = "return=minimal")
            sent.put(club.id, signature)
            Settings.prefs.edit().putString(Community.scoped(CLUB_SENT_KEY), sent.toString()).apply()
        }
    }
}

// MARK: - Debajo de cada comentario: reacciones, respuestas y spoiler

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SocialBar(user: String, comicKey: String, title: String, review: RemoteReview? = null) {
    if (!Community.social) return
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var showingReplies by remember { mutableStateOf(false) }
    val k = Social.key(user, comicKey)
    val list = Social.reactions[k] ?: emptyList()
    val mine = user == Community.myID
    val myEmoji = Social.myReaction(user, comicKey)
    val replies = Social.replyCounts[k] ?: 0
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        if (review != null && Social.isHidden(review)) {
            SocialChip("Ver spoiler", Icons.Filled.Visibility, highlighted = true) { Social.revealed.add(review.id) }
        }
        Social.EMOJIS.forEach { emoji ->
            val n = list.count { it.emoji == emoji }
            if (n > 0) {
                Text("$emoji $n", color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall,
                     modifier = Modifier.clip(CircleShape).background(if (myEmoji == emoji) AppColors.accent.copy(alpha = 0.22f) else AppColors.chip)
                         .padding(horizontal = 9.dp, vertical = 6.dp))
            }
        }
        if (!mine) {
            Box {
                SocialChip(if (myEmoji == null) "Reaccionar" else "Cambiar", Icons.Filled.EmojiEmotions) { picking = true }
                DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        Social.EMOJIS.forEach { emoji ->
                            Text(emoji, style = MaterialTheme.typography.headlineSmall,
                                 modifier = Modifier.clip(CircleShape)
                                     .background(if (myEmoji == emoji) AppColors.accent.copy(alpha = 0.22f) else Color.Transparent)
                                     .clickable {
                                         picking = false
                                         scope.launch { Social.react(if (myEmoji == emoji) null else emoji, user, comicKey) }
                                     }.padding(8.dp))
                        }
                    }
                    if (myEmoji != null) DropdownMenuItem(text = { Text("Sacar mi reacción", color = AppColors.danger) },
                                                          onClick = { picking = false; scope.launch { Social.react(null, user, comicKey) } })
                }
            }
        }
        SocialChip(if (replies == 0) "Responder" else "$replies", Icons.Outlined.ChatBubbleOutline,
                   description = if (replies == 0) "Responder" else "$replies respuestas") { showingReplies = true }
    }
    if (showingReplies) ReplyThreadSheet(user, comicKey, title, review) { showingReplies = false }
}

@Composable
private fun SocialChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, highlighted: Boolean = false,
                       description: String? = null, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 34.dp).clip(CircleShape).background(if (highlighted) AppColors.accent else AppColors.chip)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics { if (description != null) contentDescription = description }) {
        Icon(icon, contentDescription = null, tint = if (highlighted) AppColors.onAccent else AppColors.ink, modifier = Modifier.size(16.dp))
        Text(" $text", color = if (highlighted) AppColors.onAccent else AppColors.ink, fontWeight = FontWeight.Bold,
             style = MaterialTheme.typography.bodySmall)
    }
}

// MARK: - Respuestas

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplyThreadSheet(user: String, comicKey: String, title: String, review: RemoteReview?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var replies by remember { mutableStateOf<List<ReplyItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var spoiler by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val shown = remember { mutableStateListOf<String>() }
    val me = Community.myID
    suspend fun load() {
        loading = true
        error = null
        try { replies = Social.replies(user, comicKey) } catch (e: Exception) { error = e.message }
        loading = false
    }
    LaunchedEffect(user, comicKey) { load() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                     containerColor = AppColors.paper) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 8.dp)) {
                item {
                    Text("Respuestas", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                    Text(title, color = AppColors.ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    val original = review?.comment ?: RealLibrary.entry(comicKey)?.review?.takeIf { user == me }
                    if (original != null) {
                        Text(if (review != null) "@${review.username}" else "Tu comentario", color = AppColors.accent,
                             fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                        Text(original, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                    }
                    Divider()
                    when {
                        loading -> LoadingRow("Cargando…")
                        error != null -> Text(error ?: "", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        replies.isEmpty() -> Text("Todavía no hay respuestas. ¡Escribí la primera!", color = AppColors.ink2,
                                                  style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
                    }
                }
                items(replies, key = { it.id }) { reply ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AvatarView(profileOf(reply.author, reply.name, reply.avatar), 30.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text((if (reply.author == me) "Vos" else "@${reply.username}") + "  " + ago(reply.date),
                                 color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            if (reply.spoiler && reply.id !in shown && reply.author != me) {
                                SocialChip("Tiene spoilers · tocá para verla", Icons.Filled.VisibilityOff) { shown.add(reply.id) }
                            } else {
                                Text(reply.body, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (reply.author == me || user == me) {
                                Text("Borrar", color = AppColors.danger, style = MaterialTheme.typography.bodySmall,
                                     modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                                         scope.launch { runCatching { Social.deleteReply(reply) }; replies = replies.filter { it.id != reply.id } }
                                     }.padding(vertical = 4.dp))
                            }
                        }
                    }
                }
                item {
                    Text("Las ven quien escribió el comentario y sus amigos que también son tus amigos.",
                         color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Column(Modifier.fillMaxWidth().background(AppColors.card).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(text, { text = it.take(1000) }, placeholder = { Text("Escribí una respuesta…") }, colors = fieldColors(),
                                      shape = RoundedCornerShape(14.dp), maxLines = 4, modifier = Modifier.weight(1f))
                    IconButton(enabled = text.isNotBlank() && !sending, onClick = {
                        scope.launch {
                            sending = true
                            try {
                                Social.reply(text, spoiler, user, comicKey)
                                text = ""; spoiler = false
                                load()
                            } catch (e: Exception) { error = e.message }
                            sending = false
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Enviar respuesta",
                             tint = if (text.isNotBlank()) AppColors.accent else AppColors.ink2)
                    }
                }
                SwitchLine("Tiene spoilers", spoiler) { spoiler = it }
            }
        }
    }
}

// MARK: - Elegir amigos

@Composable
fun FriendPicker(selected: Set<String>, exclude: Set<String> = emptySet(), onToggle: (String) -> Unit) {
    val friends = Community.friends.filter { it.id !in exclude }
    if (friends.isEmpty()) {
        Text(if (Community.friends.isEmpty()) "Todavía no tenés amigos en la comunidad (Comunidad → Amigos)." else "Ya están todos tus amigos.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
    }
    friends.forEach { friend ->
        val on = friend.id in selected
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable { onToggle(friend.id) }
                .padding(vertical = 6.dp)
                .semantics { contentDescription = friend.name + if (on) ", elegido" else "" }) {
            AvatarView(friend, 32.dp)
            Text("  ${friend.name}", color = AppColors.ink, modifier = Modifier.weight(1f))
            Icon(if (on) Icons.Filled.CheckCircle else Icons.Outlined.Circle, contentDescription = null,
                 tint = if (on) AppColors.accent else AppColors.ink2)
        }
    }
}

// MARK: - Recomendar

/** "Recomendar a un amigo", en la ficha de un cómic, una serie o un arco. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendButton(template: RealEntry) {
    if (!Community.social || Community.friends.isEmpty()) return
    var showing by remember { mutableStateOf(false) }
    AccentLink("Recomendar a un amigo", Icons.AutoMirrored.Outlined.Send) { showing = true }
    if (!showing) return
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = { showing = false }, containerColor = AppColors.paper) {
        LazyColumn(Modifier.fillMaxWidth().imePadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            item {
                Text("Recomendar", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                    RemoteCover(template.coverURL, Modifier.width(44.dp))
                    Text("  ${template.title}", color = AppColors.ink, fontWeight = FontWeight.Bold)
                }
                SectionTitle("¿A quién?")
                FriendPicker(selected) { id -> selected = if (id in selected) selected - id else selected + id }
                OutlinedTextField(note, { note = it.take(300) }, label = { Text("¿Por qué te gustó? (opcional)") }, colors = fieldColors(),
                                  shape = RoundedCornerShape(12.dp), minLines = 2, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                Text("Le aparece en Comunidad → Te recomendaron. Solo lo ve esa persona.", color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
                error?.let { Text(it, color = AppColors.danger, style = MaterialTheme.typography.bodySmall) }
                PrimaryButton(if (sending) "Mandando…" else "Mandar", enabled = selected.isNotEmpty() && !sending) {
                    scope.launch {
                        sending = true
                        try {
                            Social.recommend(template, selected.toList(), note)
                            showing = false
                        } catch (e: Exception) { error = e.message }
                        sending = false
                    }
                }
            }
        }
    }
}

/** Abre la ficha de un cómic, serie o arco guardado en la comunidad. */
fun openComicKey(cvID: Int?, metronID: Int?, kind: String?, title: String) {
    when {
        cvID != null && kind == "arc" -> Nav.push(Route.Arc(cvID, title))
        cvID != null && kind == "series" -> Nav.push(Route.Series(cvID, title))
        cvID != null -> Nav.push(Route.Issue(cvID, title))
        metronID != null -> Nav.push(Route.MetronIssue(metronID))
    }
}

// MARK: - Secciones de la pestaña Comunidad

/** Arriba de "Tus amigos comentaron": lo que te recomendaron y lo que te respondieron. */
@Composable
fun SocialTopSections() {
    if (!Community.social) return
    val scope = rememberCoroutineScope()
    var thread by remember { mutableStateOf<ReplyItem?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    if (Social.recommendations.isNotEmpty()) {
        val unseen = Social.unseenRecommendations
        SectionTitle(if (unseen > 0) "Te recomendaron ($unseen nuevas)" else "Te recomendaron")
        Social.recommendations.take(8).forEach { item ->
            Box {
                Row(Modifier.fillMaxWidth().clickable {
                    scope.launch { Social.markSeen(item) }
                    openComicKey(item.cvID, item.metronID, item.kind, item.title)
                }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RemoteCover(item.coverURL, Modifier.width(48.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title, color = AppColors.ink, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AvatarView(profileOf(item.fromUser, item.name, item.avatar), 18.dp)
                            Text("  @${item.username} te lo recomienda", color = AppColors.accent, fontWeight = FontWeight.SemiBold,
                                 style = MaterialTheme.typography.bodySmall)
                            if (!item.seen) Text("  Nueva", color = AppColors.accent, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelSmall)
                        }
                        item.note?.takeIf { it.isNotEmpty() }?.let { Text("“$it”", color = AppColors.ink, style = MaterialTheme.typography.bodyMedium) }
                    }
                    IconButton(onClick = { menuFor = item.id }) { Icon(Icons.Filled.MoreVert, "Opciones", tint = AppColors.ink2) }
                }
                DropdownMenu(expanded = menuFor == item.id, onDismissRequest = { menuFor = null }) {
                    DropdownMenuItem(text = { Text("Quitar", color = AppColors.danger) },
                                     onClick = { menuFor = null; scope.launch { Social.remove(item) } })
                }
            }
            Divider()
        }
    }
    if (Social.repliesToMe.isNotEmpty()) {
        SectionTitle("Te respondieron")
        Social.repliesToMe.take(6).forEach { reply ->
            Row(Modifier.fillMaxWidth().clickable { thread = reply }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AvatarView(profileOf(reply.author, reply.name, reply.avatar), 30.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("@${reply.username} respondió a tu comentario de ${RealLibrary.entry(reply.comicKey)?.title ?: "un cómic"}",
                         color = AppColors.ink2, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                    Text(if (reply.spoiler) "Tiene spoilers · tocá para verla" else reply.body, color = AppColors.ink,
                         style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Divider()
        }
    }
    thread?.let { reply ->
        ReplyThreadSheet(reply.reviewUser, reply.comicKey, RealLibrary.entry(reply.comicKey)?.title ?: "Tu comentario", null) { thread = null }
    }
}

/** Abajo de "Tus amigos comentaron": clubes, actividad y rutas entre amigos. */
@Composable
fun SocialBottomSections() {
    if (!Community.social) return
    var allActivity by remember { mutableStateOf(false) }
    SectionTitle("Clubes de lectura")
    if (Social.clubs.isEmpty()) {
        Text("Leé lo mismo que tus amigos y mirá cómo va cada uno. Para crear uno: en la pantalla de un arco, de una de Mis listas o de una ruta, tocá \"Crear club de lectura\".",
             color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
    }
    Social.clubs.forEach { club ->
        Card(Modifier.padding(bottom = 8.dp).clickable { Nav.push(Route.Club(club.id)) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val cover = club.cover
                if (cover != null) RemoteCover(cover, Modifier.width(44.dp)) else {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(AppColors.accent), contentAlignment = Alignment.Center) {
                        Icon(if (club.kind == "route") Icons.Filled.Map else Icons.Filled.Groups, null, tint = AppColors.onAccent)
                    }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(club.name, color = AppColors.ink, fontWeight = FontWeight.Bold)
                    Text(if (club.items.isEmpty()) club.kindLabel else "${club.kindLabel} · ${club.items.size} números",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = AppColors.ink2)
            }
        }
    }

    if (Social.activity.isNotEmpty()) {
        SectionTitle("Qué están leyendo tus amigos")
        val blocks = FeedGrouping.activity(Social.activity)
        (if (allActivity) blocks else blocks.take(8)).forEach { block ->
            key(block.id) { if (block.items.size == 1) ActivityRow(block.items[0]) else ActivityGroupRow(block.items) }
        }
        if (blocks.size > 8 && !allActivity) AccentLink("Ver más") { allActivity = true }
    }

    data class Total(val id: String, val name: String?, val avatar: String?, var points: Int = 0, var medals: Int = 0)
    val totals = Social.routeRows.groupBy { it.userID }.map { (id, rows) ->
        Total(id, rows.first().name, rows.first().avatar, rows.sumOf { it.points }, rows.sumOf { it.medals })
    }.sortedByDescending { it.points }
    if (totals.size > 1) {
        SectionTitle("Rutas entre amigos")
        Card {
            totals.forEachIndexed { index, total ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                    Text("${index + 1}", color = if (index == 0) AppColors.accent else AppColors.ink2, fontWeight = FontWeight.Black,
                         modifier = Modifier.width(24.dp))
                    AvatarView(profileOf(total.id, total.name, total.avatar), 30.dp)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(if (total.id == Community.myID) "Vos" else "@${total.name ?: "alguien"}", color = AppColors.ink, fontWeight = FontWeight.Bold)
                        Text(GuideProgress.level(total.points).name, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${total.points} pts", color = AppColors.ink, fontWeight = FontWeight.Black)
                        Text("🏅 ${total.medals}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Text("Suma los puntos de todas las rutas (pestaña Rutas). Se comparte si tenés prendido \"Compartir mis listas con mis amigos\".",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
    }
}

/** "@ivo terminó Thor #80". */
@Composable
internal fun ActivityTitle(username: String, action: String, what: String) {
    val accent = AppColors.accent
    val ink = AppColors.ink
    val ink2 = AppColors.ink2
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append("@$username ") }
        withStyle(SpanStyle(color = ink2)) { append("$action ") }
        withStyle(SpanStyle(color = ink, fontWeight = FontWeight.Bold)) { append(what) }
    }, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun ActivityRow(item: ActivityItem) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.clip(CircleShape).clickable { Nav.push(Route.FriendProfile(item.userID)) }) {
            AvatarView(profileOf(item.userID, item.name, item.avatar), 30.dp)
        }
        Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { openComicKey(item.cvID, null, item.kind, item.title) },
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val ink2 = AppColors.ink2
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                ActivityTitle(item.username, item.action, item.title)
                Text(listOfNotNull(item.detail, ago(Community.dateMillis(item.createdAt)).ifEmpty { null }).joinToString("  "),
                     color = ink2, style = MaterialTheme.typography.bodySmall)
            }
            if (item.coverURL != null) RemoteCover(item.coverURL, Modifier.width(34.dp))
            else if (item.verb == "medalla" || item.verb == "ruta") Icon(Icons.Filled.MilitaryTech, null, tint = AppColors.current.star)
        }
    }
    Divider()
}

// MARK: - Rutas: tus amigos en esta ruta

@Composable
fun FriendsRouteRanking(routeID: String, color: Color) {
    var rows by remember(routeID) { mutableStateOf<List<RouteProgressRow>>(emptyList()) }
    var loaded by remember(routeID) { mutableStateOf(false) }
    LaunchedEffect(routeID, Community.social) {
        if (!Community.social) return@LaunchedEffect
        if (Community.friends.isEmpty()) Community.loadFriends()
        rows = Social.ranking(routeID)
        loaded = true
    }
    if (!Community.social || Community.friends.isEmpty() || !loaded) return
    Card(Modifier.padding(top = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.People, null, tint = AppColors.ink, modifier = Modifier.size(20.dp))
            Text("  Tus amigos en esta ruta", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }
        if (rows.none { it.userID != Community.myID }) {
            Text("Tus amigos todavía no empezaron esta ruta (o no comparten sus listas).", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodyMedium)
        }
        rows.forEachIndexed { index, row ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Text("${index + 1}", color = if (index == 0) color else AppColors.ink2, fontWeight = FontWeight.Black, modifier = Modifier.width(22.dp))
                AvatarView(profileOf(row.userID, row.name, row.avatar), 28.dp)
                Text("  " + if (row.userID == Community.myID) "Vos" else "@${row.username}", color = AppColors.ink,
                     fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${row.issues} leídos · 🏅 ${row.medals}  ", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                Text("${row.points}", color = AppColors.ink, fontWeight = FontWeight.Black)
            }
        }
    }
}

// MARK: - Crear un club

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateClubButton(kind: String, target: String, name: String, cover: String? = null, items: () -> List<ClubItem>) {
    if (!Community.social) return
    var showing by remember { mutableStateOf(false) }
    AccentLink("Crear club de lectura", Icons.Filled.Groups) { showing = true }
    if (!showing) return
    val list = remember { items() }
    val scope = rememberCoroutineScope()
    var clubName by remember { mutableStateOf(name.take(80)) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var working by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = { showing = false }, containerColor = AppColors.paper) {
        LazyColumn(Modifier.fillMaxWidth().imePadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            item {
                Text("Club de lectura", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                if (done) {
                    Text("¡Listo! El club está en Comunidad → Clubes de lectura.", color = AppColors.ink, modifier = Modifier.padding(vertical = 14.dp))
                    PrimaryButton("Cerrar") { showing = false }
                    return@item
                }
                OutlinedTextField(clubName, { clubName = it.take(80) }, label = { Text("Nombre del club") }, colors = fieldColors(),
                                  shape = RoundedCornerShape(12.dp), singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
                Text(if (kind == "route") "Cada miembro ve los puntos y medallas de los demás en esta ruta."
                     else "${list.size} números. Cada miembro ve qué leyó cada uno y sus comentarios.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                SectionTitle("¿Con quién?")
                FriendPicker(selected) { id -> selected = if (id in selected) selected - id else selected + id }
                error?.let { Text(it, color = AppColors.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
                Spacer(Modifier.size(12.dp))
                PrimaryButton(if (working) "Creando…" else "Crear", enabled = !working && selected.isNotEmpty() && clubName.isNotBlank()) {
                    scope.launch {
                        working = true
                        try {
                            Social.createClub(clubName, kind, target, cover, list, selected.toList())
                            done = true
                        } catch (e: Exception) { error = e.message }
                        working = false
                    }
                }
            }
        }
    }
}

// MARK: - Pantalla de un club

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClubScreen(clubID: String) {
    val scope = rememberCoroutineScope()
    var club by remember(clubID) { mutableStateOf<Club?>(null) }
    var members by remember(clubID) { mutableStateOf<List<ClubMember>>(emptyList()) }
    var routeRows by remember(clubID) { mutableStateOf<List<RouteProgressRow>>(emptyList()) }
    var comments by remember(clubID) { mutableStateOf<List<RemoteReview>>(emptyList()) }
    val extra = remember(clubID) { mutableStateMapOf<Int, Pair<String?, String?>>() }
    var loading by remember(clubID) { mutableStateOf(true) }
    var error by remember(clubID) { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var memberMenu by remember { mutableStateOf<String?>(null) }
    val me = Community.myID

    LaunchedEffect(clubID, reload) {
        loading = true
        error = null
        try {
            val found = Social.club(clubID)
            if (found != null) {
                Social.syncProgress(found)
                members = Social.members(clubID)
                val ids = members.map { it.userID }
                if (found.kind == "route") {
                    routeRows = runCatching {
                        Community.restList("route_progress?select=${Social.ROUTE_COLUMNS}&route=eq.${Community.enc(found.target)}&user_id=in.(${ids.joinToString(",")})")
                            .map { RouteProgressRow.from(it) }
                    }.getOrDefault(emptyList())
                } else {
                    comments = runCatching { Community.reviews(ids, found.items.map { "issue-${it.id}" }) }.getOrDefault(emptyList())
                    Social.loadReactions(comments.map { it.userID to it.comicKey })
                    // Tapas y títulos que faltan: se piden a Comic Vine de una vez (hasta 100).
                    val missing = found.items.filter { (it.c == null || it.t == null) && it.id !in extra }.map { it.id }.take(100)
                    if (missing.isNotEmpty() && Settings.hasComicVine) runCatching { ComicVine.issues(missing) }.getOrNull()?.forEach { i ->
                        extra[i.id] = i.volume?.name?.let { CVText.issueTitle(it, i.issueNumber) } to i.image?.small
                    }
                }
            }
            club = found
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }

    Column(Modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BackBar(club?.name ?: "Club") { Nav.pop() } }
            val c = club
            if (c != null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Opciones del club", tint = AppColors.ink) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (c.owner == me) {
                        DropdownMenuItem(text = { Text("Sumar amigos") }, onClick = { menu = false; adding = true })
                        DropdownMenuItem(text = { Text("Borrar el club", color = AppColors.danger) }, onClick = { menu = false; confirmDelete = true })
                    } else {
                        DropdownMenuItem(text = { Text("Salir del club", color = AppColors.danger) }, onClick = { menu = false; confirmLeave = true })
                    }
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
            val c = club
            if (c == null) {
                item {
                    if (loading) LoadingRow("Cargando…")
                    else Text(error ?: "Este club ya no existe o no sos parte.", color = AppColors.ink2, modifier = Modifier.padding(top = 20.dp))
                }
                return@LazyColumn
            }
            item {
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
                    c.cover?.let { RemoteCover(it, Modifier.width(90.dp)); Spacer(Modifier.width(14.dp)) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(c.name, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
                        Text("Club de lectura · ${c.kindLabel} · ${members.size} ${if (members.size == 1) "miembro" else "miembros"}",
                             color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                        members.firstOrNull { it.userID == c.owner }?.let {
                            Text(if (it.userID == me) "Lo creaste vos" else "Lo creó @${it.username}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                SectionTitle("Cómo va cada uno")
            }
            val byUser = routeRows.associateBy { it.userID }
            val sorted = if (c.kind == "route") members.sortedByDescending { byUser[it.userID]?.points ?: -1 }
                         else members.sortedByDescending { it.readIDs.size }
            items(sorted, key = { "m-" + it.userID }) { member ->
                Box {
                    Card(Modifier.padding(bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(enabled = c.owner == me && member.userID != me) { memberMenu = member.userID }) {
                            AvatarView(profileOf(member.userID, member.name, member.avatar), 34.dp)
                            Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (member.userID == me) "Vos" else "@${member.username}", color = AppColors.ink, fontWeight = FontWeight.Bold)
                                if (c.kind == "route") {
                                    val row = byUser[member.userID]
                                    Text(if (row != null) "${row.points} pts · ${row.issues} leídos · ${row.medals} medallas"
                                         else if (member.userID == me || Community.friends.any { it.id == member.userID }) "Todavía no empezó (o no comparte sus listas)"
                                         else "Para ver su avance tienen que ser amigos",
                                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                                } else {
                                    Text("${member.readIDs.size} de ${c.items.size} leídos", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                                    ProgressLine(member.readIDs.size.toFloat() / c.items.size.coerceAtLeast(1), AppColors.accent, height = 6.dp)
                                }
                            }
                        }
                    }
                    DropdownMenu(expanded = memberMenu == member.userID, onDismissRequest = { memberMenu = null }) {
                        DropdownMenuItem(text = { Text("Sacar del club", color = AppColors.danger) }, onClick = {
                            memberMenu = null
                            scope.launch { runCatching { Social.removeMember(member.userID, c.id) }; reload++ }
                        })
                    }
                }
            }
            if (c.kind == "route") {
                item {
                    Spacer(Modifier.size(12.dp))
                    PrimaryButton("Abrir la ruta") { Nav.push(Route.GuideRoute(c.target)) }
                }
                return@LazyColumn
            }
            if (comments.isNotEmpty()) {
                item { SectionTitle("Comentarios del club") }
                items(comments, key = { "c-" + it.id }) { review ->
                    Column {
                        RemoteReviewRow(review)
                        SocialBar(review.userID, review.comicKey, review.title, review)
                    }
                }
            }
            item { SectionTitle("Números") }
            val owned = Library.comicsByIssue
            val myRead = Social.myReadIDs(c.items).toSet()
            itemsIndexed(c.items, key = { index, it -> "i-$index-${it.id}" }) { index, item ->
                val title = item.t ?: extra[item.id]?.first ?: "Número ${index + 1}"
                val readers = members.filter { item.id in it.readIDs }
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { Nav.push(Route.Issue(item.id, title)) }.padding(vertical = 8.dp)) {
                    // Regla de la app: a color solo los que tenés.
                    RemoteCover(item.c ?: extra[item.id]?.second, Modifier.width(40.dp), gray = owned[item.id] == null)
                    Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                        Text(listOfNotNull(if (item.id in myRead) "✓ Leído" else null, if (owned[item.id] == null) "No lo tenés" else null).joinToString(" · "),
                             color = if (item.id in myRead) AppColors.accent else AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.semantics { contentDescription = "${readers.size} lo leyeron" }) {
                        readers.take(4).forEachIndexed { i, r ->
                            Box(Modifier.offset(x = (-8 * i).dp).border(1.5.dp, AppColors.paper, CircleShape)) {
                                AvatarView(profileOf(r.userID, r.name, r.avatar), 22.dp)
                            }
                        }
                    }
                }
                Divider()
            }
            item {
                Text("Las caritas son los miembros que ya lo leyeron. Los comentarios de cada número están en su ficha (\"Lo que dicen tus amigos\").",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }

    val c = club
    if (adding && c != null) {
        var selected by remember { mutableStateOf(setOf<String>()) }
        ModalBottomSheet(onDismissRequest = { adding = false }, containerColor = AppColors.paper) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
                Text("Sumar amigos", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.size(8.dp))
                FriendPicker(selected, exclude = members.map { it.userID }.toSet()) { id -> selected = if (id in selected) selected - id else selected + id }
                Spacer(Modifier.size(12.dp))
                PrimaryButton("Sumar", enabled = selected.isNotEmpty()) {
                    scope.launch {
                        runCatching { Social.addMembers(selected.toList(), c.id) }
                        adding = false
                        reload++
                    }
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("¿Borrar el club para todos?") },
        confirmButton = { TextButton(onClick = {
            confirmDelete = false
            scope.launch { runCatching { Social.deleteClub(clubID) }; Nav.pop() }
        }) { Text("Borrar el club", color = AppColors.danger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
    )
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("¿Salir del club?") },
        confirmButton = { TextButton(onClick = {
            confirmLeave = false
            scope.launch { me?.let { runCatching { Social.removeMember(it, clubID) } }; Nav.pop() }
        }) { Text("Salir", color = AppColors.danger) } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancelar") } },
    )
}
