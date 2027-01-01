package com.comicunlimited.app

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Agrupar lo que hace una misma persona en poco tiempo (0.21), para que no tape a los demás: si puntúa cinco cómics
// seguidos, se ve una sola tarjeta con los cinco. Solo se junta lo que no tiene comentario ni páginas.
// El mismo algoritmo está en FeedGrouping.swift (iPhone).

/** [items] va del más nuevo al más viejo, como la lista. */
class FeedBlock<T>(val id: String, val items: MutableList<T>)

object FeedGrouping {
    /** Entre una cosa y la siguiente pasan, como mucho, 3 horas. */
    const val GAP = 3 * 3_600_000L

    /** [items] viene del más nuevo al más viejo. [group] dice con cuáles se puede juntar (null: va solo). */
    fun <T> blocks(items: List<T>, id: (T) -> String, group: (T) -> String?, date: (T) -> Long?): List<FeedBlock<T>> {
        val blocks = mutableListOf<FeedBlock<T>>()
        // Por grupo: cuál es su tarjeta abierta y la fecha de lo último que entró.
        val open = mutableMapOf<String, Pair<FeedBlock<T>, Long>>()
        for (item in items) {
            val key = group(item)
            val time = date(item)
            val current = key?.let { open[it] }
            val block = if (current != null && time != null && current.second - time <= GAP) current.first.also { it.items.add(item) }
                        else FeedBlock(id(item), mutableListOf(item)).also { blocks.add(it) }
            if (key != null && time != null) open[key] = block to time
        }
        return blocks
    }

    /** "Thor #80–84, Avengers #500": los títulos en el orden en que se dan, con los números de cada serie juntos. */
    fun titles(titles: List<String>): String {
        val series = linkedMapOf<String, MutableList<String>>()
        for (title in titles) {
            val mark = title.lastIndexOf(" #")
            if (mark >= 0 && ' ' !in title.substring(mark + 2)) series.getOrPut(title.substring(0, mark)) { mutableListOf() }.add(title.substring(mark + 2))
            else series.getOrPut(title) { mutableListOf() }
        }
        return series.entries.joinToString(", ") { (name, numbers) -> if (numbers.isEmpty()) name else "$name ${ranges(numbers)}" }
    }

    /** "80, 81, 82, 85" → "#80–82, #85". */
    private fun ranges(numbers: List<String>): String {
        val whole = numbers.mapNotNull { it.toIntOrNull() }.distinct().sorted()
        val parts = mutableListOf<String>()
        var start = 0
        while (start < whole.size) {
            var end = start
            while (end + 1 < whole.size && whole[end + 1] == whole[end] + 1) end++
            if (end - start >= 2) parts.add("#${whole[start]}–${whole[end]}") else (start..end).forEach { parts.add("#${whole[it]}") }
            start = end + 1
        }
        numbers.filter { it.toIntOrNull() == null }.forEach { parts.add("#$it") }
        return parts.joinToString(", ")
    }

    /** Comentarios y puntajes: se juntan los que son solo puntaje. */
    fun reviews(list: List<RemoteReview>) = blocks(list, { it.id }, { r -> r.userID.takeIf { r.comment.isNullOrBlank() && r.pages.isNullOrEmpty() } }, { it.date })

    /** Actividad: lo empezado por un lado y lo terminado por otro; lo que ya se terminó no se repite como "empezó". */
    fun activity(list: List<ActivityItem>): List<FeedBlock<ActivityItem>> {
        val finished = mutableSetOf<String>()
        val shown = list.filter { a ->
            val comic = "${a.userID}|${a.title}"
            if (a.verb == ActivityVerb.FINISHED.raw) finished.add(comic)
            a.verb != ActivityVerb.STARTED.raw || comic !in finished
        }
        return blocks(shown, { it.id }, { a -> "${a.userID}|${a.verb}".takeIf { a.verb == ActivityVerb.STARTED.raw || a.verb == ActivityVerb.FINISHED.raw } },
                      { Community.dateMillis(it.createdAt) })
    }
}

/** Puntaje corto, para abajo de una tapa: "★4 👍". */
private fun shortScore(r: RemoteReview) = listOfNotNull(r.rating?.let { "★$it" }, r.thumbs?.let { thumbsText(it) }).joinToString(" ")

/** Hasta 6 tapas en una fila; si hay más, la última dice cuántas faltan. */
@Composable
private fun CoverStrip(covers: List<Pair<String?, String?>>) {
    val shown = if (covers.size > 6) covers.take(5) else covers
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { (url, below) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                RemoteCover(url, Modifier.fillMaxWidth())
                if (below != null) Text(below, color = AppColors.ink, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
            }
        }
        if (covers.size > 6) Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(AppColors.chip), contentAlignment = Alignment.Center) {
            Text("+${covers.size - 5}", color = AppColors.ink, fontWeight = FontWeight.Bold)
        }
        repeat(6 - minOf(covers.size, 6)) { Spacer(Modifier.weight(1f)) }
    }
}

/** Varios cómics puntuados por la misma persona en poco tiempo: una tarjeta que se abre al tocarla. */
@Composable
fun ReviewGroupCard(items: List<RemoteReview>, row: @Composable (RemoteReview) -> Unit) {
    var open by rememberSaveable(items.first().id) { mutableStateOf(false) }
    val first = items.first()
    val isMine = first.userID == Community.myID
    val same = items.all { it.rating == first.rating && it.thumbs == first.thumbs }
    // Del primero que leyó al último.
    val inOrder = items.reversed()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(8.dp))
            .clickable { Nav.push(if (isMine) Route.EditProfile else Route.FriendProfile(first.userID)) }.padding(vertical = 6.dp)) {
            AvatarView(CommunityProfile(first.userID, first.username, avatar = first.authorAvatar), 26.dp)
            Text("  @${first.username}", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(vertical = 6.dp)) {
            Text("${if (isMine) "Puntuaste" else "Puntuó"} ${items.size} cómics" + if (same) " por igual" else "", color = AppColors.ink, fontWeight = FontWeight.Bold)
            ScoreLine(first.rating.takeIf { same }, first.thumbs.takeIf { same }, first.date)
            Text(FeedGrouping.titles(inOrder.map { it.title }), color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                 maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (!open) CoverStrip(inOrder.map { it.coverURL to if (same) null else shortScore(it) })
            Text(if (open) "Ver menos" else "Ver los ${items.size}", color = AppColors.accent, fontWeight = FontWeight.Bold,
                 style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
        }
        if (open) Column(Modifier.padding(start = 12.dp)) { inOrder.forEach { row(it) } } else Divider()
    }
}

/** "@ivo terminó 5 cómics": se abre al tocarla. */
@Composable
fun ActivityGroupRow(items: List<ActivityItem>) {
    var open by rememberSaveable(items.first().id) { mutableStateOf(false) }
    val first = items.first()
    val inOrder = items.reversed()
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable { Nav.push(Route.FriendProfile(first.userID)) }) {
            AvatarView(CommunityProfile(first.userID, first.username, avatar = first.avatar), 30.dp)
        }
        Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { open = !open }) {
            ActivityTitle(first.username, first.action, "${items.size} cómics")
            Text(FeedGrouping.titles(inOrder.map { it.title }), color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                 maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            if (!open) CoverStrip(inOrder.map { it.coverURL to null })
            Row(Modifier.padding(top = 6.dp)) {
                Text(ago(Community.dateMillis(first.createdAt)), color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(if (open) "Ver menos" else "Ver los ${items.size}", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Divider()
    if (open) Column(Modifier.padding(start = 12.dp)) { inOrder.forEach { ActivityRow(it) } }
}
