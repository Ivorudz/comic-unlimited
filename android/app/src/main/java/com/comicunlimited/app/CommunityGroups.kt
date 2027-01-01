package com.comicunlimited.app

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Comunidades (0.21), como CommunityGroups.swift del iPhone: grupos adentro del servidor común. Se entra solo con una
// invitación (código, mensaje o QR) y cada miembro ve los comentarios, puntajes e imágenes de los demás, sin tener que
// agregarse como amigos. Las listas y las estadísticas siguen siendo solo para amigos.

data class GroupMember(val profile: CommunityProfile, val owner: Boolean, val shares: Boolean) {
    val id get() = profile.id
    fun toJson(): JSONObject = JSONObject().put("user_id", id).put("owner", owner).put("shares", shares).put("profiles", profile.toJson())
}

data class Group(val id: String, val name: String, val emoji: String?, val code: String, val members: List<GroupMember>) {
    private val mine get() = members.firstOrNull { it.id == Community.myID }
    /** La administrás vos. */
    val isOwner get() = mine?.owner == true
    /** Tus comentarios y puntajes se ven acá. */
    val showsMine get() = mine?.shares != false
    val icon get() = emoji?.takeIf { it.isNotBlank() } ?: "💬"
    val membersText get() = if (members.size == 1) "Solo vos, por ahora" else "${members.size} miembros"
    /** Lo que se comparte: con el prefijo, la app lo encuentra aunque se copie el mensaje entero. */
    val invite get() = Groups.PREFIX + code

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("emoji", emoji ?: JSONObject.NULL).put("code", code)
        .put("community_members", JSONArray(members.map { it.toJson() }))

    companion object {
        fun from(o: JSONObject) = Group(
            o.optString("id"), o.optString("name"), o.str("emoji"), o.optString("code"),
            o.optJSONArray("community_members")?.objectList().orEmpty().map { m ->
                val p = m.optJSONObject("profiles") ?: JSONObject()
                GroupMember(CommunityProfile.fromJson(p).copy(id = m.optString("user_id")), m.optBoolean("owner"), m.optBoolean("shares", true))
            }.sortedWith(compareBy({ !it.owner }, { it.profile.username })))
    }
}

/** Una denuncia que le llegó a quien administra. */
data class GroupReport(val reviewUser: String, val comicKey: String, val reason: String?, val reporter: String)

object Groups {
    const val PREFIX = "CUC-"
    var mine by mutableStateOf<List<Group>>(emptyList()); private set
    /** Lo último que se vio de cada comunidad. */
    val feeds = mutableStateMapOf<String, List<RemoteReview>>()
    var loaded by mutableStateOf(false); private set

    val available get() = Community.isLoggedIn && Community.me != null && Community.hasV6
    fun group(id: String) = mine.firstOrNull { it.id == id }

    fun reset() {
        mine = emptyList()
        feeds.clear()
        loaded = false
    }

    fun restore(groups: List<Group>, saved: Map<String, List<RemoteReview>>) {
        mine = groups
        feeds.clear()
        feeds.putAll(saved)
    }

    /** El código de una invitación, aunque venga adentro de un mensaje entero. */
    fun code(text: String): String? =
        Regex("CUC-([A-Z0-9]{10})\\b", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.uppercase()
            ?: text.trim().uppercase().takeIf { Regex("[A-Z0-9]{10}").matches(it) }

    suspend fun load() {
        if (!available) return
        val rows = runCatching {
            Community.restList("communities?select=id,name,emoji,code,community_members(user_id,owner,shares,profiles(username,display_name,avatar))&order=created_at")
        }.getOrNull() ?: return // sin internet se sigue viendo lo último
        mine = rows.map(Group::from)
        feeds.keys.filter { id -> mine.none { it.id == id } }.forEach(feeds::remove)
        loaded = true
    }

    private suspend fun call(name: String, vararg fields: Pair<String, Any?>): String =
        Community.rest("POST", "rpc/$name", JSONObject().apply { fields.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } })
    private fun reviews(text: String) =
        JSONArray(text).objectList().map(RemoteReview::fromJson).filter { !Community.isMuted(it.userID) }

    /** Comentarios y puntajes de la comunidad, los más nuevos primero (de a 60). Devuelve si puede haber más. */
    suspend fun loadFeed(id: String, more: Boolean = false): Boolean {
        val old = feeds[id].orEmpty()
        val before = if (more) old.lastOrNull()?.updatedAt else null
        val text = call("community_feed", "c" to id, "before" to before)
        val page = reviews(text)
        feeds[id] = if (more) (old + page).distinctBy { it.id } else page
        Social.loadReactions(page.map { it.userID to it.comicKey })
        return JSONArray(text).length() == 60
    }

    /** Lo que dicen de un cómic tus amigos y la gente de tus comunidades. */
    suspend fun reviewsOf(comicKey: String) = reviews(call("community_reviews", "k" to comicKey))

    data class Preview(val id: String, val name: String, val emoji: String?, val members: Int)

    /** A qué comunidad invita un código (null si no existe). */
    suspend fun peek(code: String): Preview? =
        JSONArray(call("peek_community", "invite" to code)).objectList().firstOrNull()
            ?.let { Preview(it.optString("id"), it.optString("name"), it.str("emoji"), it.optInt("members")) }

    private fun id(text: String) = text.trim().trim('"')

    suspend fun create(name: String, emoji: String?): String = id(call("create_community", "name" to name.trim(), "emoji" to emoji)).also { load() }
    suspend fun join(code: String, showMine: Boolean): String =
        id(call("join_community", "invite" to code, "show_mine" to showMine)).also { load() }
    suspend fun leave(id: String) { call("leave_community", "c" to id); load() }
    suspend fun showMine(id: String, on: Boolean) { call("share_in_community", "c" to id, "show_mine" to on); load() }
    suspend fun edit(id: String, name: String, emoji: String?) { call("edit_community", "c" to id, "new_name" to name.trim(), "new_emoji" to emoji); load() }
    suspend fun newCode(id: String) { call("renew_community_code", "c" to id); load() }
    suspend fun delete(id: String) { call("delete_community", "c" to id); load() }
    suspend fun kick(id: String, user: String) { call("kick_from_community", "c" to id, "u" to user); load(); loadFeed(id) }

    suspend fun hide(id: String, user: String, comicKey: String) {
        call("hide_in_community", "c" to id, "u" to user, "k" to comicKey)
        feeds[id] = feeds[id].orEmpty().filterNot { it.userID == user && it.comicKey == comicKey }
    }

    suspend fun report(id: String, user: String, comicKey: String, why: String) {
        call("report_in_community", "c" to id, "u" to user, "k" to comicKey, "why" to why)
    }
    suspend fun dismiss(id: String, r: GroupReport) { call("dismiss_report", "c" to id, "u" to r.reviewUser, "k" to r.comicKey) }

    suspend fun reports(id: String): List<GroupReport> =
        Community.restList("community_reports?select=review_user,comic_key,reason,reporter&community_id=eq.$id&order=created_at.desc&limit=100")
            .map { GroupReport(it.optString("review_user"), it.optString("comic_key"), it.str("reason"), it.optString("reporter")) }
}

// MARK: - Pestaña Comunidad: tus comunidades

@Composable
fun GroupsSection() {
    if (!Groups.available) return
    LaunchedEffect(Community.activeID, Community.me?.id) { Groups.load() }
    SectionTitle("Tus comunidades")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (Groups.mine.isEmpty()) Text("Armá una con tus amigos o entrá con una invitación. Ahí todos ven los comentarios de todos.",
                                        color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        Groups.mine.forEach { GroupRow(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
            SecondaryButton("Crear", Icons.Filled.Add, Modifier.weight(1f)) { Nav.push(Route.NewGroup) }
            SecondaryButton("Entrar", Icons.Filled.ConfirmationNumber, Modifier.weight(1f)) { Nav.push(Route.JoinGroup) }
        }
    }
}

@Composable
private fun GroupRow(group: Group) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cardColor())
            .clickable { Nav.push(Route.Group(group.id)) }.padding(12.dp)) {
        GroupIcon(group.icon)
        Column(Modifier.weight(1f)) {
            Text(group.name, color = AppColors.ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(group.membersText, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = AppColors.ink2)
    }
}

@Composable
private fun GroupIcon(emoji: String, size: Int = 44) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.3f).dp)).background(AppColors.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Text(emoji, fontSize = (size * 0.5f).sp)
    }
}

// MARK: - Una comunidad

@Composable
fun GroupScreen(id: String) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    /** Cuántas denuncias esperan (solo las ve quien administra). */
    var reports by remember { mutableStateOf(0) }
    fun refresh(next: Boolean = false) {
        if (loading) return
        scope.launch {
            loading = true
            error = null
            try {
                if (!next) Groups.load()
                more = Groups.loadFeed(id, more = next)
                if (!next && Groups.group(id)?.isOwner == true) reports = runCatching { Groups.reports(id).size }.getOrDefault(reports)
            } catch (e: Exception) {
                error = Community.explain(e)
            }
            loading = false
        }
    }
    LaunchedEffect(id) { refresh() }
    val group = Groups.group(id)
    val feed = Groups.feeds[id].orEmpty()
    Page(group?.name ?: "Comunidad") {
        if (group == null) {
            item { if (loading) LoadingRow("Cargando…") else Text("Ya no estás en esta comunidad.", color = AppColors.ink2, modifier = Modifier.padding(top = 12.dp)) }
            return@Page
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                GroupIcon(group.icon, 56)
                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { Nav.push(Route.GroupSettings(id)) }) {
                    Text(group.membersText, color = AppColors.ink, fontWeight = FontWeight.Bold)
                    Text(group.members.take(4).joinToString(", ") { "@${it.profile.username}" } + if (group.members.size > 4) "…" else "",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { refresh() }) { Icon(Icons.Filled.Refresh, "Actualizar", tint = AppColors.ink2) }
                IconButton(onClick = { Nav.push(Route.GroupSettings(id)) }) { Icon(Icons.Filled.Settings, "Miembros y ajustes", tint = AppColors.ink2) }
            }
            if (group.members.size == 1) Column(Modifier.padding(top = 14.dp)) { InviteButtons(group) }
            if (group.isOwner && reports > 0) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(AppColors.accent.copy(alpha = 0.14f))
                    .clickable { Nav.push(Route.GroupSettings(id)) }.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(if (reports == 1) "Hay una denuncia para revisar" else "Hay $reports denuncias para revisar", color = AppColors.ink, fontWeight = FontWeight.Bold,
                     modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ChevronRight, null, tint = AppColors.ink2)
            }
            SectionTitle("Comentarios")
            when {
                loading && feed.isEmpty() -> LoadingRow("Cargando…")
                error != null -> Text(error ?: "", color = AppColors.accent, style = MaterialTheme.typography.bodyMedium)
                feed.isEmpty() -> Text("Todavía no hay comentarios. Cuando alguien puntúe o comente un cómic, aparece acá.",
                                       color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
            }
        }
        feed.forEach { review -> item(key = review.id) { GroupFeedItem(group, review) } }
        if (more && feed.isNotEmpty()) item(key = "mas-${feed.size}") {
            LaunchedEffect(feed.size) { refresh(next = true) }
            LoadingRow("Cargando más…")
        }
    }
}

@Composable
private fun GroupFeedItem(group: Group, review: RemoteReview) {
    val isMine = review.userID == Community.myID
    var menu by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .clickable { Nav.push(if (isMine) Route.EditProfile else Route.FriendProfile(review.userID)) }) {
                AvatarView(CommunityProfile(review.userID, review.username, avatar = review.authorAvatar), 26.dp)
                Text("  @${review.username}", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            }
            if (!isMine || group.isOwner) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Opciones del comentario", tint = AppColors.ink2) }
                DropdownMenu(menu, { menu = false }, containerColor = AppColors.card) {
                    if (group.isOwner) DropdownMenuItem(text = { Text("Sacarlo de la comunidad", color = AppColors.danger) }, onClick = { menu = false; asking = "hide" })
                    if (!isMine) {
                        DropdownMenuItem(text = { Text("Denunciar", color = AppColors.ink) }, onClick = { menu = false; asking = "report" })
                        DropdownMenuItem(text = { Text("Silenciar a @${review.username}", color = AppColors.ink) }, onClick = {
                            menu = false
                            Community.mute(CommunityProfile(review.userID, review.username))
                            scope.launch { runCatching { Groups.loadFeed(group.id) } }
                        })
                    }
                }
            }
        }
        RemoteReviewRow(review, showsName = false)
        SocialBar(review.userID, review.comicKey, review.title, review)
        note?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
    }
    if (asking == "hide") ConfirmDialog("¿Sacar este comentario?", "Deja de verse en ${group.name}. A quien lo escribió no se le borra.", "Sacarlo", { asking = null }) {
        scope.launch { runCatching { Groups.hide(group.id, review.userID, review.comicKey) }.onFailure { note = Community.explain(it) } }
    }
    if (asking == "report") {
        var why by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { asking = null }, containerColor = AppColors.card,
            title = { Text("Denunciar el comentario", color = AppColors.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Le llega a quien administra ${group.name}, que puede sacarlo.", color = AppColors.ink2)
                    OutlinedTextField(why, { why = it.take(300) }, placeholder = { Text("¿Qué pasó? (opcional)") }, colors = fieldColors(), shape = RoundedCornerShape(12.dp))
                }
            },
            confirmButton = { TextButton(onClick = {
                asking = null
                scope.launch {
                    note = runCatching { Groups.report(group.id, review.userID, review.comicKey, why.trim()); "Denuncia enviada." }.getOrElse { Community.explain(it) }
                }
            }) { Text("Denunciar", color = AppColors.danger) } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancelar", color = AppColors.ink2) } },
        )
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, containerColor = AppColors.card,
    title = { Text(title, color = AppColors.ink) }, text = { Text(text, color = AppColors.ink2) },
    confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(action, color = AppColors.danger) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = AppColors.ink2) } },
)

// MARK: - Invitar

private fun inviteMessage(group: Group) = """
Te invito a "${group.name}" en Cómic Unlimited, para comentar los cómics que leemos.
1) Instalá la app. En Android: https://github.com/Ivorudz/comic-unlimited/releases/download/android/ComicUnlimited.apk — en iPhone: https://github.com/ivorudz/comic-unlimited/releases/latest (se abre con LiveContainer).
2) Creá tu cuenta en la pestaña Comunidad.
3) Copiá este mensaje y tocá Entrar → Pegar:
${group.invite}
""".trim()

@Composable
private fun InviteButtons(group: Group) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(group.code) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton("Invitar") {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, inviteMessage(group))
            runCatching { context.startActivity(Intent.createChooser(send, "Invitar a ${group.name}")) }
        }
        SecondaryButton(if (copied) "¡Copiado!" else "Copiar el código", Icons.Filled.ContentCopy) { clipboard.setText(AnnotatedString(group.invite)); copied = true }
    }
}

// MARK: - Miembros y ajustes

@Composable
fun GroupSettingsScreen(id: String) {
    val scope = rememberCoroutineScope()
    val group = Groups.group(id)
    var reports by remember { mutableStateOf<List<GroupReport>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<String?>(null) }
    var kicking by remember { mutableStateOf<GroupMember?>(null) }
    var editing by remember { mutableStateOf(false) }
    fun run(work: suspend () -> Unit) {
        scope.launch {
            error = null
            try { work() } catch (e: Exception) { error = Community.explain(e) }
        }
    }
    LaunchedEffect(id) {
        Groups.load()
        if (Groups.group(id)?.isOwner == true) reports = runCatching { Groups.reports(id) }.getOrDefault(emptyList())
    }
    Page(group?.name ?: "Comunidad") {
        if (group == null) return@Page
        fun name(user: String) = group.members.firstOrNull { it.id == user }?.profile?.username ?: "alguien"
        item { error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) } }
        if (group.isOwner && reports.isNotEmpty()) {
            item { SectionTitle("Denuncias") }
            reports.forEach { r ->
                item(key = "denuncia-${r.reviewUser}-${r.comicKey}-${r.reporter}") {
                    val review = Groups.feeds[id].orEmpty().firstOrNull { it.userID == r.reviewUser && it.comicKey == r.comicKey }
                    Card(Modifier.padding(bottom = 8.dp)) {
                        Text("@${name(r.reviewUser)}" + (review?.let { " · ${it.title}" } ?: ""), color = AppColors.ink, fontWeight = FontWeight.Bold)
                        review?.comment?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis) }
                        Text("Denunció @${name(r.reporter)}" + (r.reason?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "."), color = AppColors.ink2,
                             style = MaterialTheme.typography.bodySmall)
                        fun done() { reports = reports.filterNot { it.reviewUser == r.reviewUser && it.comicKey == r.comicKey } }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("Está bien", modifier = Modifier.weight(1f)) { run { Groups.dismiss(id, r); done() } }
                            SecondaryButton("Sacarlo", modifier = Modifier.weight(1f)) { run { Groups.hide(id, r.reviewUser, r.comicKey); done() } }
                        }
                    }
                }
            }
        }
        item {
            SectionTitle("Invitar")
            Card {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { QrImage(group.invite, Modifier.widthIn(max = 200.dp)) }
                Text(group.invite, color = AppColors.ink, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center,
                     modifier = Modifier.fillMaxWidth())
                InviteButtons(group)
                Text("Quien tenga el código puede entrar.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                if (group.isOwner) AccentLink("Cambiar el código") { asking = "code" }
            }
            SectionTitle("Lo mío")
            Card {
                SwitchLine("Mostrar mis comentarios acá", group.showsMine) { on -> run { Groups.showMine(id, on) } }
                Text("Los miembros ven tus comentarios, puntajes e imágenes de páginas. Tus listas y estadísticas las ven solo tus amigos.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        item { SectionTitle("Miembros (${group.members.size})") }
        group.members.forEach { m ->
            item(key = "miembro-${m.id}") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .clickable { Nav.push(if (m.id == Community.myID) Route.EditProfile else Route.FriendProfile(m.id)) }) {
                    AvatarView(m.profile, 34.dp)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(m.profile.name + if (m.id == Community.myID) " (vos)" else "", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                        if (m.owner) Text("Administra", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    }
                    if (group.isOwner && m.id != Community.myID) TextButton(onClick = { kicking = m }) { Text("Echar", color = AppColors.danger) }
                }
                Divider()
            }
        }
        item {
            Spacer(Modifier.size(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (group.isOwner) SecondaryButton("Cambiar nombre o emoji") { editing = true }
                SecondaryButton("Salir de la comunidad") { asking = "leave" }
                if (group.isOwner) TextButton(onClick = { asking = "delete" }) { Text("Borrar la comunidad", color = AppColors.danger, fontWeight = FontWeight.Bold) }
            }
        }
    }
    group ?: return
    fun goBack() { Nav.pop(); Nav.pop() }
    when (asking) {
        "code" -> ConfirmDialog("¿Cambiar el código?", "El de ahora deja de servir. Los que ya están siguen adentro.", "Cambiarlo", { asking = null }) { run { Groups.newCode(id) } }
        "leave" -> ConfirmDialog("¿Salir de ${group.name}?", "Tus comentarios dejan de verse ahí." + when {
            group.members.size == 1 -> " Como no queda nadie, la comunidad se borra."
            group.isOwner -> " La pasa a administrar quien entró primero."
            else -> ""
        }, "Salir", { asking = null }) { run { Groups.leave(id); goBack() } }
        "delete" -> ConfirmDialog("¿Borrar ${group.name}?", "Se borra para todos y no se puede deshacer. Los comentarios de cada uno no se borran.", "Borrar", { asking = null }) {
            run { Groups.delete(id); goBack() }
        }
    }
    kicking?.let { m ->
        ConfirmDialog("¿Echar a @${m.profile.username}?", "No va a poder volver a entrar, ni con el código.", "Echar", { kicking = null }) { run { Groups.kick(id, m.id) } }
    }
    if (editing) {
        var name by remember { mutableStateOf(group.name) }
        var emoji by remember { mutableStateOf(group.icon) }
        AlertDialog(
            onDismissRequest = { editing = false }, containerColor = AppColors.card,
            title = { Text("Nombre y emoji", color = AppColors.ink) },
            text = { NameAndEmoji(name, { name = it }, emoji, { emoji = it }) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { editing = false; run { Groups.edit(id, name, emoji) } }) { Text("Guardar", color = AppColors.accent) } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancelar", color = AppColors.ink2) } },
        )
    }
}

// MARK: - Crear y entrar

private val GROUP_EMOJIS = listOf("💬", "📚", "⚡", "🦸", "🔥", "🌌", "🧨", "🕵️", "🐉", "🧙", "👾", "☕", "🌙", "⭐", "🎭", "🏠")

@Composable
private fun NameAndEmoji(name: String, onName: (String) -> Unit, emoji: String, onEmoji: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(name, { onName(it.take(40)) }, placeholder = { Text("Nombre de la comunidad") }, singleLine = true, colors = fieldColors(),
                          keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                          shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GROUP_EMOJIS.forEach { e ->
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (e == emoji) AppColors.accent.copy(alpha = 0.3f) else AppColors.chip)
                    .clickable { onEmoji(e) }, contentAlignment = Alignment.Center) { Text(e, fontSize = 22.sp) }
            }
        }
    }
}

@Composable
fun NewGroupScreen() {
    var name by rememberSaveable { mutableStateOf("") }
    var emoji by rememberSaveable { mutableStateOf(GROUP_EMOJIS.first()) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Page("Crear una comunidad") {
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                NameAndEmoji(name, { name = it }, emoji, { emoji = it })
                Text("Es privada: se entra solo con tu invitación. Los miembros ven los comentarios, puntajes e imágenes de páginas de todos.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                PrimaryButton(if (working) "Creando…" else "Crear", enabled = name.isNotBlank() && !working) {
                    scope.launch {
                        working = true
                        error = null
                        try {
                            val id = Groups.create(name, emoji)
                            Nav.pop()
                            Nav.push(Route.Group(id))
                        } catch (e: Exception) {
                            error = Community.explain(e)
                        }
                        working = false
                    }
                }
                error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
fun JoinGroupScreen() {
    var text by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Groups.Preview?>(null) }
    var showMine by rememberSaveable { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun look(value: String) {
        text = value
        found = null
        error = null
        val code = Groups.code(value)
        if (code == null) {
            if (value.contains("CU1-")) error = "Esa invitación es de un servidor propio. Se carga en Tu cuenta → Usar otro servidor."
            else if (value.isNotBlank()) error = "No encontré el código. Empieza con ${Groups.PREFIX} y tiene 10 letras y números."
            return
        }
        scope.launch {
            working = true
            try {
                found = Groups.peek(code)
                if (found == null) error = "Ese código no existe o ya lo cambiaron. Pedí la invitación de nuevo."
            } catch (e: Exception) {
                error = Community.explain(e)
            }
            working = false
        }
    }
    Page("Entrar con una invitación") {
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { PasteInviteButton { look(it) } }
                    Box(Modifier.weight(1f)) { ScanInviteButton { look(it) } }
                }
                OutlinedTextField(text, { text = it; found = null; error = null }, placeholder = { Text("${Groups.PREFIX}…") }, singleLine = true, colors = fieldColors(),
                                  keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                                  shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                val group = found
                if (group == null) PrimaryButton(if (working) "Buscando…" else "Buscar", enabled = text.isNotBlank() && !working) { look(text) }
                else Card {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GroupIcon(group.emoji?.ifBlank { null } ?: "💬", 52)
                        Column {
                            Text(group.name, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
                            Text(if (group.members == 1) "1 miembro" else "${group.members} miembros", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    SwitchLine("Mostrar mis comentarios ahí", showMine) { showMine = it }
                    Text("Los miembros van a ver tus comentarios, puntajes e imágenes de páginas, también los de antes. Lo podés cambiar cuando quieras.",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    PrimaryButton(if (working) "Entrando…" else "Entrar", enabled = !working) {
                        val code = Groups.code(text) ?: return@PrimaryButton
                        scope.launch {
                            working = true
                            try {
                                val id = Groups.join(code, showMine)
                                Nav.pop()
                                Nav.push(Route.Group(id))
                            } catch (e: Exception) {
                                error = Community.explain(e)
                            }
                            working = false
                        }
                    }
                }
                error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
