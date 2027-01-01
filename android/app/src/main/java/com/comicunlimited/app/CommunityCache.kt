package com.comicunlimited.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Lo último que se vio en Comunidad, guardado en el teléfono (como CommunityCache.swift del iPhone): al abrir la app
// aparece enseguida y se actualiza por detrás. Un archivo por comunidad, atado a tu cuenta; no lleva contraseñas ni la
// sesión y se borra al cerrar sesión, sacar la comunidad o borrar la cuenta. (La app no va a las copias de seguridad.)

class CommunityCache(
    /** De qué cuenta es (no se muestra con otra). */
    val account: String,
    val feed: List<RemoteReview>, val friends: List<CommunityProfile>, val requests: List<CommunityProfile>, val pending: List<CommunityProfile>,
    val recommendations: List<Recommendation>, val replies: List<ReplyItem>, val activity: List<ActivityItem>,
    val clubs: List<Club>, val routeRows: List<RouteProgressRow>,
    val reactions: Map<String, List<ReactionItem>>, val replyCounts: Map<String, Int>,
    val groups: List<Group> = emptyList(), val groupFeeds: Map<String, List<RemoteReview>> = emptyMap(),
) {
    /** Con la misma forma que manda la base de datos, así se lee con lo mismo. */
    fun toJson(): JSONObject {
        fun who(name: String?, avatar: String?) = JSONObject().put("username", name).put("avatar", avatar)
        fun review(r: RemoteReview) = JSONObject().put("user_id", r.userID).put("comic_key", r.comicKey).put("cv_id", r.cvID).put("metron_id", r.metronID)
            .put("kind", r.kind).put("title", r.title).put("cover_url", r.coverURL).put("rating", r.rating).put("thumbs", r.thumbs)
            .put("comment", r.comment).put("status", r.status).put("updated_at", r.updatedAt).put("spoiler", r.spoiler)
            .put("profiles", who(r.authorName, r.authorAvatar)).put("pages", r.pages?.let { p -> array(p) { it.toJson() } })
        return JSONObject().put("account", account)
            .put("feed", array(feed, ::review))
            .put("groups", array(groups) { it.toJson() })
            .put("groupFeeds", JSONObject().apply { groupFeeds.forEach { (id, list) -> put(id, array(list.take(40), ::review)) } })
            .put("friends", array(friends) { it.toJson() })
            .put("requests", array(requests) { it.toJson() })
            .put("pending", array(pending) { it.toJson() })
            .put("recommendations", array(recommendations) { r ->
                JSONObject().put("id", r.id).put("from_user", r.fromUser).put("comic_key", r.comicKey).put("cv_id", r.cvID).put("metron_id", r.metronID)
                    .put("kind", r.kind).put("title", r.title).put("cover_url", r.coverURL).put("note", r.note).put("seen", r.seen)
                    .put("created_at", r.createdAt).put("sender", who(r.name, r.avatar))
            })
            .put("replies", array(replies) { r ->
                JSONObject().put("id", r.id).put("review_user", r.reviewUser).put("comic_key", r.comicKey).put("author", r.author)
                    .put("body", r.body).put("spoiler", r.spoiler).put("created_at", r.createdAt).put("who", who(r.name, r.avatar))
            })
            .put("activity", array(activity) { a ->
                JSONObject().put("id", a.id).put("user_id", a.userID).put("verb", a.verb).put("cv_id", a.cvID).put("kind", a.kind)
                    .put("title", a.title).put("cover_url", a.coverURL).put("detail", a.detail).put("created_at", a.createdAt)
                    .put("who", who(a.name, a.avatar))
            })
            .put("clubs", array(clubs) { c ->
                JSONObject().put("id", c.id).put("owner", c.owner).put("name", c.name).put("kind", c.kind).put("target", c.target)
                    .put("cover_url", c.coverURL).put("items", array(c.items) { it.toJson() })
            })
            .put("routeRows", array(routeRows) { r ->
                JSONObject().put("user_id", r.userID).put("route", r.route).put("points", r.points).put("medals", r.medals)
                    .put("issues", r.issues).put("who", who(r.name, r.avatar))
            })
            .put("reactions", JSONObject().apply {
                reactions.forEach { (key, list) ->
                    put(key, array(list) {
                        JSONObject().put("review_user", it.reviewUser).put("comic_key", it.comicKey).put("user_id", it.userID).put("emoji", it.emoji)
                    })
                }
            })
            .put("replyCounts", JSONObject().apply { replyCounts.forEach { (key, n) -> put(key, n) } })
    }

    suspend fun save(space: String) {
        val text = toJson()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            file(space).parentFile?.mkdirs()
            AppFiles.writeJson(file(space), text)
        }
    }

    companion object {
        private fun <T> array(list: List<T>, json: (T) -> JSONObject) = JSONArray(list.map(json))
        private fun file(space: String) = File(AppFiles.files, "comunidad/ultimo-${space.filter { it.isLetterOrDigit() || it == '-' }}.json")

        fun fromJson(o: JSONObject): CommunityCache {
            fun <T> list(key: String, read: (JSONObject) -> T) = o.optJSONArray(key)?.objectList()?.map(read) ?: emptyList()
            val reactions = HashMap<String, List<ReactionItem>>()
            o.optJSONObject("reactions")?.let { m ->
                m.keys().forEach { key ->
                    reactions[key] = m.getJSONArray(key).objectList().map {
                        ReactionItem(it.optString("review_user"), it.optString("comic_key"), it.optString("user_id"), it.optString("emoji"))
                    }
                }
            }
            val counts = HashMap<String, Int>()
            o.optJSONObject("replyCounts")?.let { m -> m.keys().forEach { counts[it] = m.optInt(it) } }
            return CommunityCache(
                o.optString("account"), list("feed", RemoteReview::fromJson), list("friends", CommunityProfile::fromJson),
                list("requests", CommunityProfile::fromJson), list("pending", CommunityProfile::fromJson),
                list("recommendations", Recommendation::from), list("replies", ReplyItem::from), list("activity", ActivityItem::from),
                list("clubs", Club::from), list("routeRows", RouteProgressRow::from), reactions, counts,
                list("groups", Group::from), HashMap<String, List<RemoteReview>>().apply {
                    o.optJSONObject("groupFeeds")?.let { m -> m.keys().forEach { put(it, m.getJSONArray(it).objectList().map(RemoteReview::fromJson)) } }
                },
            )
        }

        fun load(space: String, account: String): CommunityCache? =
            AppFiles.readJson(file(space))?.let { o -> runCatching { fromJson(o) }.getOrNull() }?.takeIf { it.account == account }

        fun remove(space: String) { file(space).delete() }
    }
}
