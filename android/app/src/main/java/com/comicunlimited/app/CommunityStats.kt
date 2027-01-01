package com.comicunlimited.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

// Estadísticas, medallas y favoritos que compartís con tus amigos (Android 0.14, como CommunityStats.swift).
// Van a la tabla `profile_stats` (la ven solo vos y tus amigos mutuos) si está prendido
// "Compartir mis estadísticas, medallas y favoritos". El historial detallado nunca se sube.

data class SharedStats(
    val year: Int, val yearReads: Int, val totalReads: Int, val yearPages: Int, val yearSeconds: Int,
    val bestStreak: Int, val goal: Int, val medals: List<String>, val favorites: List<Favorite>, val topSeries: List<Top>,
    /** La medalla que eligió mostrar en su perfil. */
    val featuredMedal: String? = null,
) {
    /** La medalla que eligió mostrar (con su dibujo), si la tiene. */
    val featured: Medal?
        get() = featuredMedal?.let { StoryMedals.shared(it) } ?: featuredMedal?.takeIf { it in medals }?.let { id ->
            Medals.all(ReadingStats(emptyList(), emptyList()), GuideProgress.Score()).firstOrNull { it.id == id }?.copy(earned = true)
        }

    data class Favorite(val kind: String, val id: Int, val name: String, val image: String?)
    data class Top(val name: String, val count: Int)

    /** Mismo JSON que el iPhone (claves en orden alfabético, para saber si cambió). */
    fun toJson(): JSONObject = JSONObject()
        .put("bestStreak", bestStreak)
        .apply { featuredMedal?.let { put("featuredMedal", it) } }
        .put("favorites", JSONArray(favorites.map { f ->
            JSONObject().put("id", f.id).apply { f.image?.let { put("image", it) } }.put("kind", f.kind).put("name", f.name)
        }))
        .put("goal", goal)
        .put("medals", JSONArray(medals))
        .put("topSeries", JSONArray(topSeries.map { JSONObject().put("count", it.count).put("name", it.name) }))
        .put("totalReads", totalReads)
        .put("year", year)
        .put("yearPages", yearPages)
        .put("yearReads", yearReads)
        .put("yearSeconds", yearSeconds)

    companion object {
        fun fromJson(o: JSONObject): SharedStats {
            fun list(name: String) = o.optJSONArray(name) ?: JSONArray()
            val favorites = list("favorites").let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
                    Favorite(it.optString("kind"), it.optInt("id"), it.optString("name"),
                             if (it.isNull("image")) null else it.optString("image").ifEmpty { null })
                }
            }
            val top = list("topSeries").let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Top(it.optString("name"), it.optInt("count")) }
            }
            val medals = list("medals").let { a -> (0 until a.length()).map { a.optString(it) } }
            return SharedStats(o.optInt("year"), o.optInt("yearReads"), o.optInt("totalReads"), o.optInt("yearPages"),
                               o.optInt("yearSeconds"), o.optInt("bestStreak"), o.optInt("goal"), medals, favorites, top,
                               if (o.isNull("featuredMedal")) null else o.optString("featuredMedal").ifEmpty { null })
        }
    }
}

object SharedStatsStore {
    private const val SENT_KEY = "community.statsSent"

    /** Tus números de ahora. */
    fun current(): SharedStats {
        val stats = ReadingStats.current()
        val year = ReadingStats.thisYear
        ProfileFavorites.load()
        val general = Medals.all(stats, GuideProgress.total(GuideProgress.readSet())).filter { it.earned }
        // Las de historias van con su nivel; como mucho 120, para no pasar el tope de la base de datos.
        val medals = (general + Medals.stories().filter { it.earned }.take(120)).map { it.sharedID }
        return SharedStats(
            year = year,
            yearReads = stats.reads(year).size,
            totalReads = stats.reads(null).size,
            yearPages = stats.pages(year),
            yearSeconds = stats.seconds(year).toInt(),
            bestStreak = stats.longestStreak(),
            goal = ReadingGoal.goal(year),
            medals = medals,
            favorites = ProfileFavorites.items.map { SharedStats.Favorite(it.kind.raw, it.cvID, it.name.take(80), it.image) },
            topSeries = stats.top(ReadingStats.TopKind.SERIES, year, 3).map { SharedStats.Top(it.name.take(80), it.count) },
            featuredMedal = FeaturedMedal.medal(general)?.sharedID,
        )
    }

    /** Sube tus números si cambiaron (o los borra si dejaste de compartirlos). */
    suspend fun sync(force: Boolean = false) {
        if (!Community.isLoggedIn || !Community.hasV5 || AccountProgress.holdsSharing) return
        val me = Community.me?.id ?: return
        val key = Community.scoped(SENT_KEY)
        val prefs = Settings.prefs
        if (!Community.sharesStats) {
            if (prefs.getString(key, null) != null || force) {
                runCatching { Community.rest("DELETE", "profile_stats?user_id=eq.$me", prefer = "return=minimal") }
                prefs.edit().remove(key).apply()
            }
            return
        }
        val data = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { current().toJson() }
        val signature = data.toString()
        if (!force && prefs.getString(key, null) == signature) return
        val row = JSONObject().put("user_id", me).put("data", data)
            .put("updated_at", java.time.Instant.now().toString())
        runCatching {
            Community.rest("POST", "profile_stats?on_conflict=user_id", JSONArray().put(row),
                           prefer = "resolution=merge-duplicates,return=minimal")
            prefs.edit().putString(key, signature).apply()
        }
    }

    /** Los números de un amigo (null si no los comparte o no son amigos). */
    suspend fun fetch(userID: String): SharedStats? {
        if (!Community.hasV5) return null
        if (userID == Community.me?.id) sync()
        return runCatching {
            Community.restList("profile_stats?user_id=eq.$userID&select=data&limit=1").firstOrNull()
                ?.optJSONObject("data")?.let { SharedStats.fromJson(it) }
        }.getOrNull()
    }
}

/** Su año en cómics, sus medallas (tocá una para ver cómo se gana) y sus favoritos. */
@Composable
fun FriendStatsSection(stats: SharedStats) {
    var selected by remember { mutableStateOf<Medal?>(null) }
    val catalog = remember { Medals.all(ReadingStats(emptyList(), emptyList()), GuideProgress.Score()) }
    val earned = stats.medals.toSet()
    val medals = catalog.filter { it.id in earned }.map { it.copy(earned = true) }
        .plus(stats.medals.mapNotNull { StoryMedals.shared(it) })
        .sortedWith(compareByDescending<Medal> { it.tier }.thenBy { it.title })

    Column(Modifier.fillMaxWidth()) {
        Text(if (stats.year == ReadingStats.thisYear) "Su año en cómics" else "Su ${stats.year} en cómics",
             color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
             modifier = Modifier.padding(top = 22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            Number(ReadingStats.number(stats.yearReads), "cómics este año", Icons.Filled.LibraryBooks, Modifier.weight(1f))
            Number(ReadingStats.number(stats.yearPages), "páginas", Icons.Filled.Description, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            Number(hours(stats.yearSeconds), "leyendo", Icons.Filled.Schedule, Modifier.weight(1f))
            Number("${stats.bestStreak} ${if (stats.bestStreak == 1) "día" else "días"}", "mejor racha",
                   Icons.Filled.LocalFireDepartment, Modifier.weight(1f))
        }
        if (stats.goal > 0) {
            Card(Modifier.padding(top = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🎯 Meta del año", color = AppColors.ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("${stats.yearReads} de ${stats.goal}", color = AppColors.ink2, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.padding(top = 6.dp))
                ProgressLine((stats.yearReads.toFloat() / stats.goal.coerceAtLeast(1)).coerceIn(0f, 1f), AppColors.accent)
            }
        }
        if (stats.topSeries.isNotEmpty()) {
            Card(Modifier.padding(top = 10.dp)) {
                Text("Lo que más lee este año", color = AppColors.ink, fontWeight = FontWeight.Bold)
                stats.topSeries.forEachIndexed { index, top ->
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}.", color = AppColors.accent, fontWeight = FontWeight.ExtraBold)
                        Text(top.name, color = AppColors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                             modifier = Modifier.weight(1f).padding(start = 6.dp))
                        Text("${top.count}", color = AppColors.ink2, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Medallas", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                 modifier = Modifier.weight(1f))
            Text("${medals.size} ganadas", color = AppColors.ink2, fontWeight = FontWeight.SemiBold)
        }
        if (medals.isEmpty()) {
            Text("Todavía no ganó ninguna.", color = AppColors.ink2, modifier = Modifier.padding(top = 6.dp))
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                medals.forEach { medal ->
                    Column(Modifier.width(84.dp).clip(RoundedCornerShape(10.dp)).clickable { selected = medal },
                           horizontalAlignment = Alignment.CenterHorizontally) {
                        MedalBadge(medal, 70.dp)
                        Text(medal.title, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
                             textAlign = TextAlign.Center, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (stats.favorites.isNotEmpty()) {
            Text("Favoritos", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                 modifier = Modifier.padding(top = 18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                for (index in 0 until ProfileFavorites.LIMIT) {
                    val item = stats.favorites.getOrNull(index)
                    if (item == null) { Spacer(Modifier.weight(1f)); continue }
                    val kind = FavoriteKind.entries.firstOrNull { it.raw == item.kind } ?: FavoriteKind.SERIES
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable {
                        when (kind) {
                            FavoriteKind.SERIES -> Nav.push(Route.Series(item.id, item.name))
                            FavoriteKind.PERSON -> Nav.push(Route.Person(item.id, item.name))
                            FavoriteKind.CHARACTER -> Nav.push(Route.Character(item.id, item.name))
                        }
                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (kind == FavoriteKind.SERIES) {
                            RemoteCover(item.image, Modifier.fillMaxWidth())
                        } else {
                            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                                RemoteCircle(item.image, item.name, 64.dp)
                            }
                        }
                        Text(item.name, color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium,
                             maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                             modifier = Modifier.padding(top = 5.dp))
                        Text(kind.label, color = AppColors.ink2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }

    selected?.let { medal ->
        AlertDialog(
            onDismissRequest = { selected = null }, containerColor = AppColors.card,
            title = { Text(medal.title, color = AppColors.ink) },
            text = { Text("Cómo se gana: ${medal.detail}", color = AppColors.ink2) },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Listo", color = AppColors.accent) } },
        )
    }
}

private fun hours(seconds: Int): String {
    val h = seconds / 3600.0
    return when {
        h < 1 -> "${seconds / 60} min"
        h < 10 -> String.format(java.util.Locale.forLanguageTag("es"), "%.1f h", h)
        else -> "${h.toInt()} h"
    }
}

@Composable
private fun Number(value: String, label: String, icon: ImageVector, modifier: Modifier) {
    Card(modifier) {
        Icon(icon, null, tint = AppColors.accent, modifier = Modifier.padding(bottom = 2.dp))
        Text(value, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(label, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
    }
}
