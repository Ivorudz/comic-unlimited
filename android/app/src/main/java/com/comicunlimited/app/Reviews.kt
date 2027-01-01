package com.comicunlimited.app

import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.DisposableEffect
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Comentarios y comunidad, como Reviews.swift y CommunityProfiles.swift en el iPhone.
// - Al terminar un cómic: "¿Qué te pareció?" (estrellas, manitos y comentario).
// - En cada ficha: "Tu comentario" y "Lo que dicen tus amigos". En Perfil y en Comunidad: "Mis comentarios".
// - Pestaña Comunidad: Próximos, cuenta, amigos y lo que comentaron.

private val spanish = Locale("es")

fun longDate(millis: Long): String =
    DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", spanish).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

fun shortDate(millis: Long): String =
    DateTimeFormatter.ofPattern("d MMM yyyy", spanish).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

internal fun thumbsText(t: Int) = if (t < 0) "👎" else if (t == 1) "👍" else "👍👍"

/** "★★★☆☆", manitos y fecha en una línea. */
@Composable
internal fun ScoreLine(rating: Int?, thumbs: Int?, date: Long?, user: String? = null) {
    val star = AppColors.current.star
    val line = AppColors.line
    val accent = AppColors.accent
    val ink2 = AppColors.ink2
    Text(buildAnnotatedString {
        if (user != null) { withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append("@$user") }; append("  ") }
        if (rating != null) {
            withStyle(SpanStyle(color = star)) { append("★".repeat(rating.coerceIn(0, 5))) }
            withStyle(SpanStyle(color = line)) { append("★".repeat((5 - rating).coerceAtLeast(0))) }
            append("  ")
        }
        if (thumbs != null) { append(thumbsText(thumbs)); append("  ") }
        if (date != null) withStyle(SpanStyle(color = ink2)) { append(shortDate(date)) }
    }, style = MaterialTheme.typography.bodySmall)
}

// MARK: - Tu comentario (en la ficha)

@Composable
fun ReviewSection(template: RealEntry) {
    var editing by remember { mutableStateOf(false) }
    val entry = RealLibrary.entries[template.key]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Tu comentario")
        val review = entry?.review
        if (review != null || entry?.pages != null) {
            Card {
                review?.let { SelectionContainer { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium) } }
                entry?.pages?.let { PageRefsList(it, if (template.isIssue) template.id else null, mine = true) }
                entry?.reviewDate?.let { Text(longDate(it), color = AppColors.ink2, style = MaterialTheme.typography.bodySmall) }
                AccentLink("Editar") { editing = true }
            }
        } else {
            AccentLink("Escribir un comentario", Icons.Filled.Edit) { editing = true }
        }
        RecommendButton(template)
        FriendReviewsSection(template.key)
    }
    if (editing) ReviewEditorDialog(template) { editing = false }
}

@Composable
fun ReviewEditorDialog(template: RealEntry, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(RealLibrary.entry(template.key)?.review ?: "") }
    var spoiler by rememberSaveable { mutableStateOf(RealLibrary.entry(template.key)?.spoiler ?: false) }
    var pages by remember { mutableStateOf(RealLibrary.entry(template.key)?.pages ?: emptyList()) }
    val hasReview = RealLibrary.entry(template.key)?.let { it.review != null || it.pages != null } == true
    // Tu archivo de este número (para elegir sus páginas marcadas).
    val localComic = if (template.isIssue) PageImages.ownCopy(template.id) else null
    val hasMarvelMarks = template.isIssue && MarvelBookmarks.list(template.id).isNotEmpty()
    val canSave = text.isNotBlank() || pages.isNotEmpty()
    var shareImages by remember { mutableStateOf(pages.isEmpty() || pages.any { it.image != null }) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Con "Mandar la imagen", arma las que falten (de tu archivo); sin, las saca.
    fun save() {
        saving = true
        scope.launch {
            val final = pages.map { ref ->
                when {
                    !shareImages -> ref.copy(image = null)
                    ref.image != null -> ref
                    ref.isMarvel -> ref.copy(image = MarvelBookmarks.image(template.id, ref.page - MarvelBookmarks.PAGE_BASE)
                        ?.let { SharedPages.prepare(it, ref.page, template.key) })
                    localComic != null -> ref.copy(image = SharedPages.prepare(localComic, ref.page, template.key))
                    else -> ref
                }
            }
            RealLibrary.saveComment(text, spoiler, final, template)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.card,
        title = { Text("Tu comentario", color = AppColors.ink, fontWeight = FontWeight.Black) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(template.title, color = AppColors.ink, fontWeight = FontWeight.Bold)
                OutlinedTextField(text, { text = it.take(4000) }, colors = fieldColors(), shape = RoundedCornerShape(12.dp),
                                  minLines = 4, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
                localComic?.let { MarkedPagesPicker(it, pages) { pages = it } }
                if (hasMarvelMarks) MarvelMarksPicker(template.id, pages) { pages = it }
                if ((localComic != null || hasMarvelMarks) && pages.isNotEmpty()) {
                    SwitchLine("Mandar la imagen de las páginas", shareImages) { shareImages = it }
                    Text("Va achicada y la ven solo tus amigos de la comunidad. Sin imagen, ven el número de página y tu nota.",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                SwitchLine("Tiene spoilers", spoiler) { spoiler = it }
                Text("Si cuenta algo importante de la historia: tus amigos lo ven tapado hasta que lo tocan.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                Text(if (Community.isLoggedIn) "Tu opinión sobre este cómic. La ven tus amigos de la comunidad."
                     else "Tu opinión sobre este cómic. Queda guardada en tu teléfono (si entrás a la Comunidad, también la ven tus amigos).",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                if (hasReview) {
                    Text("Borrar comentario", color = AppColors.danger, fontWeight = FontWeight.SemiBold,
                         modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                             RealLibrary.saveComment(null, false, emptyList(), template); onDismiss()
                         }
                             .padding(vertical = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }, enabled = canSave && !saving) {
                Text(if (saving) "Guardando…" else "Guardar", color = if (canSave) AppColors.accent else AppColors.ink2, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = AppColors.ink2) } },
    )
}

// MARK: - Al terminar un cómic

/** "¿Qué te pareció?": estrellas, manitos y comentario, al final del lector. `template` null = sin ficha. */
@Composable
fun RateCard(template: RealEntry?, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf(false) }
    Card(modifier) {
        Text("¿Qué te pareció?", color = AppColors.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        if (template != null) {
            Box(Modifier.padding(top = 0.dp)) { RealLibraryControls(template, showsStatus = false) }
            AccentLink(if (RealLibrary.entries[template.key]?.review == null) "Escribir un comentario" else "Editar tu comentario",
                       Icons.Filled.Edit) { editing = true }
        } else {
            Text("Para puntuarlo y comentarlo, elegile su ficha de Comic Vine (en la Biblioteca: mantené apretado el cómic → Elegir ficha).",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (editing && template != null) ReviewEditorDialog(template) { editing = false }
}

// MARK: - Mis comentarios

@Composable
fun ReviewRow(entry: RealEntry) {
    Column(Modifier.fillMaxWidth().clickable { openEntry(entry) }) {
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RemoteCover(entry.coverURL, Modifier.width(48.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.title, color = AppColors.ink, fontWeight = FontWeight.Bold)
                ScoreLine(entry.rating, entry.thumbs, entry.reviewDate)
                if (entry.spoiler && entry.review != null) Text("Tiene spoilers", color = AppColors.accent, fontWeight = FontWeight.Bold,
                                                               style = MaterialTheme.typography.bodySmall)
                entry.review?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                entry.pages?.let { PagesCountLabel(it.size) }
            }
        }
        Divider()
    }
}

/** "Mis comentarios" (en Perfil; en Comunidad van mezclados con los de tus amigos). */
@Composable
fun MyReviews(emptyText: String) {
    SectionTitle("Mis comentarios")
    val reviews = RealLibrary.reviews
    if (reviews.isEmpty()) Text(emptyText, color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
    val me = Community.myID
    reviews.forEach {
        ReviewRow(it)
        if (me != null && Community.social) SocialBar(me, it.key, it.title)
    }
}

// MARK: - Comentarios de amigos

/** Abre la ficha del cómic que comentó un amigo. */
fun openRemote(r: RemoteReview) {
    val cv = r.cvID
    when {
        cv != null && r.kind == "arc" -> Nav.push(Route.Arc(cv, r.title))
        cv != null && r.kind == "series" -> Nav.push(Route.Series(cv, r.title))
        cv != null -> Nav.push(Route.Issue(cv, r.title))
        r.metronID != null -> Nav.push(Route.MetronIssue(r.metronID))
    }
}

@Composable
fun RemoteReviewRow(review: RemoteReview, showsCover: Boolean = true, showsName: Boolean = true) {
    val hidden = Social.isHidden(review)
    // Con spoilers, tocar lo destapa (no abre el cómic).
    Column(Modifier.fillMaxWidth().clickable { if (hidden) Social.revealed.add(review.id) else openRemote(review) }) {
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showsCover) RemoteCover(review.coverURL, Modifier.width(48.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (showsCover) Text(review.title, color = AppColors.ink, fontWeight = FontWeight.Bold)
                ScoreLine(review.rating, review.thumbs, review.date, user = review.username.takeIf { showsName })
                review.comment?.takeIf { it.isNotEmpty() }?.let {
                    if (hidden) {
                        // Tapado hasta tocarlo (o "Ver spoiler", abajo en las reacciones).
                        Text("Tiene spoilers · tocá para verlo", color = AppColors.accent, fontWeight = FontWeight.Bold,
                             style = MaterialTheme.typography.bodySmall)
                    } else Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
                }
                review.pages?.let { PageRefsList(it, review.cvID, hidden = hidden, mine = review.userID == Community.myID) }
            }
        }
        Divider()
    }
}

/** "Lo que dicen tus amigos" en la ficha de un cómic, serie o arco. */
@Composable
fun FriendReviewsSection(comicKey: String) {
    var reviews by remember(comicKey) { mutableStateOf<List<RemoteReview>>(emptyList()) }
    LaunchedEffect(comicKey, Community.isLoggedIn) {
        if (!Community.isLoggedIn || Community.needsUsername) return@LaunchedEffect
        reviews = runCatching { if (Groups.available) Groups.reviewsOf(comicKey) else Community.reviews(comicKey) }.getOrDefault(emptyList())
        Social.loadReactions(reviews.map { it.userID to it.comicKey })
    }
    if (reviews.isNotEmpty()) {
        Column {
            SectionTitle(if (Groups.mine.isEmpty()) "Lo que dicen tus amigos" else "Lo que dicen los demás")
            reviews.forEach {
                RemoteReviewRow(it, showsCover = false)
                SocialBar(it.userID, it.comicKey, it.title, it)
            }
        }
    }
}

/** "Comunidad de Metron: ★ 4.2 (35 votos)" en la ficha de un número. */
@Composable
fun MetronCommunityRating(cvID: Int?, known: Pair<Double, Int>? = null) {
    var rating by remember(cvID) { mutableStateOf(known) }
    LaunchedEffect(cvID, Settings.hasMetron) {
        if (known != null || cvID == null || !Settings.hasMetron) return@LaunchedEffect
        rating = MetronSync.communityRating(cvID)
    }
    rating?.let { (average, count) ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
            Icon(Icons.Filled.Groups, contentDescription = null, tint = AppColors.ink2, modifier = Modifier.size(16.dp))
            Text(buildAnnotatedString {
                append("  Comunidad de Metron: ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("★ %.1f".format(Locale.ROOT, average)) }
                append(" ($count ${if (count == 1) "voto" else "votos"})")
            }, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// MARK: - "Foto" (emoji o inicial)

@Composable
fun AvatarView(profile: CommunityProfile?, size: Dp = 40.dp, preview: ImageBitmap? = null) {
    val isEmoji = profile?.avatar?.let { it.isNotEmpty() && !it.contains(':') } == true
    // Foto subida o héroe de Comic Vine (ProfilePhoto.kt); si no se puede ver, queda la inicial.
    var picture by remember(profile?.id, profile?.avatar) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(profile?.id, profile?.avatar) { picture = ProfilePhoto.image(profile) }
    val shown = preview ?: picture
    Box(Modifier.size(size).clip(CircleShape).background(if (isEmoji || shown != null) AppColors.chip else AppColors.accent),
        contentAlignment = Alignment.Center) {
        if (shown != null) {
            androidx.compose.foundation.Image(shown, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                              modifier = Modifier.matchParentSize())
        } else {
            Text(profile?.initial ?: "?", color = if (isEmoji) AppColors.ink else AppColors.onAccent, fontWeight = FontWeight.ExtraBold,
                 fontSize = (size.value * (if (isEmoji) 0.5f else 0.42f)).sp)
        }
    }
}

// MARK: - Pestaña Comunidad

/** Lo último que comentaron tus amigos (queda en memoria al cambiar de pestaña). */
private object CommunityFeed {
    var items by mutableStateOf<List<RemoteReview>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    /** Para qué comunidad y cuenta se cargó lo que se ve, y cuándo (al volver a la pestaña no se borra). */
    var loadedFor: String? = null
    var loadedAt = 0L

    suspend fun load() {
        if (!Community.isLoggedIn || Community.needsUsername || loading) return
        loading = true
        error = null
        Community.loadFriends()
        try {
            items = Community.feed()
            loadedAt = System.currentTimeMillis()
        } catch (e: Exception) {
            // Si ya había comentarios en pantalla, se dejan.
            if (items.isEmpty()) error = e.message
        }
        loading = false
        val space = Community.activeID
        Social.loadHome(items)
        // Se guarda para la próxima vez (si mientras tanto no cambiaste de comunidad).
        if (space == Community.activeID && error == null) Community.saveCache(items)
    }

    /** Al entrar a la pestaña: borra solo si cambiaste de comunidad o de cuenta; si no, actualiza por detrás cada 3 minutos. */
    suspend fun enter() {
        val key = "${Community.activeID}|${Community.me?.id ?: ""}"
        val sameSpace = loadedFor?.startsWith("${Community.activeID}|") == true
        val wasSignedOut = loadedFor?.endsWith("|") == true
        if (loadedFor != key && !(sameSpace && wasSignedOut)) {
            // Lo último que se vio (guardado en el teléfono) aparece enseguida; lo nuevo llega por detrás.
            items = Community.cachedFeed
            error = null
            loadedFor = key
            loadedAt = 0L
        } else if (System.currentTimeMillis() - loadedAt < 180_000) {
            return
        }
        Community.loadMe()
        RealLibrary.fillMissingCovers()
        load()
        loadedFor = "${Community.activeID}|${Community.me?.id ?: ""}"
    }
}

@Composable
fun CommunityTab() {
    BrowsingAs(null)
    val scope = rememberCoroutineScope()
    LaunchedEffect(Community.activeID, Community.me?.id, Community.isLoggedIn) { CommunityFeed.enter() }
    LaunchedEffect(Unit) { Social.markRepliesSeen() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScroll(Tab.COMUNIDAD)).imePadding().padding(horizontal = 18.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BigTitle("Comunidad", Modifier.weight(1f))
            if (Community.isLoggedIn && !Community.needsUsername) {
                IconButton(onClick = { scope.launch { CommunityFeed.load() } }) {
                    Icon(Icons.Filled.Refresh, "Actualizar", tint = AppColors.ink2)
                }
            }
        }
        Spacer(Modifier.size(12.dp))
        SettingsRow(Icons.Filled.CalendarMonth, "Próximos", "Qué cómics salen esta semana y las que vienen") { Nav.push(Route.Upcoming) }
        // Con el servidor común no hay nada para elegir, salvo que también uses uno propio.
        if (Community.isConfigured && !Community.addingSpace && (!CommonServer.isSet || Community.spaces.size > 1)) CommunitySwitcher()
        when {
            !Community.isConfigured || Community.addingSpace -> CommunitySetupCard()
            !Community.isLoggedIn -> CommunityLoginCard()
            Community.needsUsername -> UsernameCard()
            else -> {
                AccountHeader()
                if (Community.needsDatabaseUpdate) DatabaseUpdateBanner()
                GroupsSection()
                SocialTopSections()
                SectionTitle(if (Groups.available) "De tus amigos" else "Comentarios")
                val feed = CommunityFeed.items
                when {
                    CommunityFeed.loading && feed.isEmpty() -> LoadingRow("Cargando…")
                    CommunityFeed.error != null -> Text(CommunityFeed.error ?: "", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                    feed.isEmpty() -> Text(if (Community.friends.isEmpty())
                        "Todavía no tenés amigos acá. Tocá \"Amigos\" para agregar a alguien por su nombre de usuario (y que esa persona te agregue a vos)."
                        else "Todavía no hay comentarios. Al terminar un cómic, en el lector aparece \"¿Qué te pareció?\".", color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
                }
                FeedGrouping.reviews(feed).forEach { block ->
                    key(block.id) {
                        if (block.items.size == 1) FeedItem(block.items[0]) else ReviewGroupCard(block.items) { FeedItem(it, nested = true) }
                    }
                }
                SocialBottomSections()
            }
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun AccountHeader() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
            .clickable { Nav.push(Route.EditProfile) }.padding(vertical = 4.dp)) {
            AvatarView(Community.me, 34.dp)
            Text("  @${Community.me?.username ?: ""}", color = AppColors.accent, fontWeight = FontWeight.Bold,
                 maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val requests = Community.requests.size
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(CircleShape).background(AppColors.chip)
            .clickable { Nav.push(Route.Friends) }.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Icon(Icons.Filled.People, contentDescription = null, tint = AppColors.ink, modifier = Modifier.size(18.dp))
            Text(" Amigos" + if (requests > 0) " ($requests)" else "", color = AppColors.ink, fontWeight = FontWeight.Bold,
                 style = MaterialTheme.typography.bodyMedium)
        }
        Box(Modifier.size(40.dp).clip(CircleShape).background(AppColors.chip).clickable { Nav.push(Route.CommunitySettings) },
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Settings, "Configuración de la comunidad", tint = AppColors.ink, modifier = Modifier.size(20.dp))
        }
    }
}

/** Arriba quién lo escribió (toca y abre su perfil); abajo el cómic (toca y abre su ficha). */
@Composable
private fun FeedItem(review: RemoteReview, nested: Boolean = false) {
    Column {
        // Adentro de un grupo el nombre ya está arriba.
        if (!nested) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
            .clickable { Nav.push(if (review.userID == Community.myID) Route.EditProfile else Route.FriendProfile(review.userID)) }) {
            AvatarView(CommunityProfile(review.userID, review.username, avatar = review.authorAvatar), 22.dp)
            Text("  @${review.username}", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
        }
        RemoteReviewRow(review, showsName = false)
        SocialBar(review.userID, review.comicKey, review.title, review)
    }
}

// MARK: - Configurar (primera vez)

@Composable
private fun CommunitySwitcher() {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(top = 12.dp)) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(AppColors.chip).clickable { open = true }
                .heightIn(min = 40.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Groups, null, tint = AppColors.ink, modifier = Modifier.size(18.dp))
            Text(Community.activeName, color = AppColors.ink, fontWeight = FontWeight.Bold, maxLines = 1,
                 style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Filled.KeyboardArrowDown, "Cambiar de comunidad", tint = AppColors.ink, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(open, { open = false }, containerColor = AppColors.card) {
            Community.spaces.forEach { space ->
                DropdownMenuItem(
                    text = { Text(space.name, color = AppColors.ink) },
                    leadingIcon = { if (space.id == Community.activeID) Icon(Icons.Filled.Check, null, tint = AppColors.accent) },
                    onClick = { open = false; Community.switchTo(space.id) })
            }
            DropdownMenuItem(
                text = { Text("Usar otro servidor", color = AppColors.ink) },
                leadingIcon = { Icon(Icons.Filled.Add, null, tint = AppColors.ink2) },
                onClick = { open = false; Community.addingSpace = true })
        }
    }
}

/** Campo de contraseña con el ojito para verla mientras la escribís. */
@Composable
fun PasswordInput(value: String, placeholder: String, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, onChange, placeholder = { Text(placeholder) }, singleLine = true,
                      visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), colors = fieldColors(),
                      trailingIcon = {
                          IconButton(onClick = { visible = !visible }) {
                              Icon(if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                   if (visible) "Ocultar la contraseña" else "Mostrar la contraseña", tint = AppColors.ink2)
                          }
                      },
                      shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
}

@Composable
private fun CommunitySetupCard() {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    // Prueba la clave antes de guardarla: si está mal, avisa y no la guarda.
    suspend fun verifyAndAdd(chosen: String, u: String, k: String) {
        checking = true
        error = null
        val problem = Community.checkKey(u, k)
        checking = false
        if (problem != null) { error = problem; return }
        Community.addSpace(chosen, u, k)
        Community.addingSpace = false
    }
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (Community.addingSpace && Community.isConfigured) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Usar otro servidor", color = AppColors.ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                AccentLink("Cancelar") { Community.addingSpace = false }
            }
            Text("Un servidor es una base de datos de Supabase que arma alguien (no hace falta para usar comunidades). Se ve uno por vez y cambiás arriba, tocando su nombre. Tus comentarios y puntajes se suben a todos.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("Para ver lo que comentan tus amigos, la comunidad usa una base de datos gratuita (Supabase) que crea una sola persona. Los demás se suman con un código de invitación.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedTextField(name, { name = it }, placeholder = { Text("Nombre de la comunidad (opcional)") }, singleLine = true,
                          colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
        Card {
            Text("¿Te invitaron? Pegá el código", color = AppColors.ink, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { PasteInviteButton { code = it } }
                Box(Modifier.weight(1f)) {
                    ScanInviteButton { scanned ->
                        code = scanned
                        Community.parseInvite(scanned)?.let { invite ->
                            scope.launch { verifyAndAdd(name.trim().ifEmpty { invite.name }, invite.url, invite.key) }
                        }
                    }
                }
            }
            OutlinedTextField(code, { code = it }, placeholder = { Text("CU1-…") }, colors = fieldColors(), shape = RoundedCornerShape(12.dp),
                              textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                              modifier = Modifier.fillMaxWidth())
            PrimaryButton(if (checking) "Probando…" else "Unirme", enabled = code.isNotBlank() && !checking) {
                val invite = Community.parseInvite(code)
                if (invite == null) {
                    error = "Ese código no es válido. Copialo entero (empieza con CU1-)."
                } else scope.launch { verifyAndAdd(name.trim().ifEmpty { invite.name }, invite.url, invite.key) }
            }
        }
        Card {
            Text("¿La creás vos? (una sola vez)", color = AppColors.ink, fontWeight = FontWeight.Bold)
            val step: @Composable (String) -> Unit = { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodySmall) }
            step("1. En el navegador, entrá a supabase.com, creá una cuenta gratis y un proyecto nuevo (región: South America).")
            step("2. En el proyecto: SQL Editor → New query → pegá el texto de abajo → Run.")
            SecondaryButton(if (copied) "¡Copiado!" else "Copiar el texto para pegar") {
                clipboard.setText(AnnotatedString(CommunitySetup.SQL)); copied = true
            }
            step("3. Authentication → Sign In / Providers → Email: apagá \"Confirm email\" y guardá.")
            step("4. Project Settings → Data API (o API Keys): copiá la dirección (Project URL) y la clave pública (\"anon\" o \"publishable\"). Pegalas acá:")
            OutlinedTextField(url, { url = it.trim() }, placeholder = { Text("https://xxxx.supabase.co") }, singleLine = true,
                              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), colors = fieldColors(),
                              shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(key, { key = it.trim() }, placeholder = { Text("Clave pública") }, singleLine = true, colors = fieldColors(),
                              shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            PrimaryButton(if (checking) "Probando…" else "Guardar", enabled = url.isNotBlank() && key.isNotBlank() && !checking) {
                scope.launch { verifyAndAdd(name, url, key) }
            }
            Text("Nunca pegues acá la clave \"service_role\" ni la \"secret\": esas no se comparten.", color = AppColors.accent,
                 style = MaterialTheme.typography.bodySmall)
        }
        error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) }
    }
}

// MARK: - Entrar / crear cuenta

private val USERNAME = Regex("^[a-z0-9_]{3,24}$")

@Composable
fun CommunityLoginCard(welcome: Boolean = false, onDone: () -> Unit = {}) {
    val common = CommonServer.isSet && Community.isHome
    val expired = Community.expiredMail
    var creating by rememberSaveable { mutableStateOf(expired == null) }
    var email by rememberSaveable { mutableStateOf(expired ?: "") }
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (expired != null) Text("Tu sesión venció. Entrá de nuevo con tu contraseña: lo que tenés en este teléfono sigue acá.",
                                  color = AppColors.ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        else if (common && !welcome) Text("Una sola cuenta para todo: guarda tu progreso para cuando cambies de teléfono y te deja entrar a comunidades. Es gratis y opcional.",
                         color = AppColors.ink2, style = MaterialTheme.typography.bodyMedium)
        ChoiceChips(listOf(true, false), creating, { if (it) "Crear cuenta" else "Ya tengo cuenta" }) { creating = it }
        OutlinedTextField(email, { email = it.trim() }, placeholder = { Text("Mail") }, singleLine = true,
                          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), colors = fieldColors(),
                          shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
        PasswordInput(password, if (creating) "Contraseña (6 o más letras y números)" else "Contraseña") { password = it }
        if (creating) {
            // Se escribe dos veces, para no equivocarse.
            PasswordInput(repeated, "Repetí la contraseña") { repeated = it }
            if (repeated.isNotEmpty() && repeated != password) {
                Text("Las dos contraseñas no son iguales.", color = AppColors.accent, fontWeight = FontWeight.SemiBold,
                     style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(username, { username = it.lowercase().trim() }, placeholder = { Text("Nombre de usuario (minúsculas, números o _)") },
                              singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            Text("Tus amigos te encuentran por este nombre. De 3 a 24: letras minúsculas, números o _.", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall)
        }
        val ok = !working && email.isNotBlank() && password.length >= 6 && (!creating || (USERNAME.matches(username) && repeated == password))
        PrimaryButton(if (working) "Un momento…" else if (creating) "Crear cuenta" else "Entrar", enabled = ok) {
            scope.launch {
                working = true
                error = null
                try {
                    if (creating) Community.signUp(email, password, username) else Community.signIn(email, password)
                    onDone()
                } catch (e: Exception) {
                    error = e.message
                }
                working = false
            }
        }
        error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) }
        Text(if (common) "Es la contraseña de Cómic Unlimited, no la de Metron ni la de Comic Vine." else "Tu contraseña es solo para la comunidad (no es la de Metron ni la de Comic Vine).", color = AppColors.ink2,
             style = MaterialTheme.typography.bodySmall)
        if (welcome) return@Column
        if (!creating) AccentLink("Me olvidé la contraseña") { Nav.push(Route.ForgotPassword(email)) }
        if (common) AccentLink("Usar otro servidor (avanzado)") { Community.addingSpace = true }
        else AccentLink("Cambiar el código de invitación") {
            // Saca esta comunidad (todavía sin cuenta) y vuelve a la pantalla del código.
            Community.removeActiveSpace()
            Community.addingSpace = Community.isConfigured
        }
    }
}

/** Entraste pero falta elegir el nombre de usuario. */
@Composable
private fun UsernameCard() {
    var username by rememberSaveable { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Elegí tu nombre de usuario", color = AppColors.ink, fontWeight = FontWeight.Bold)
        OutlinedTextField(username, { username = it.lowercase().trim() }, placeholder = { Text("nombre_de_usuario") }, singleLine = true,
                          colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
        PrimaryButton("Guardar", enabled = !working && USERNAME.matches(username)) {
            scope.launch {
                working = true
                try {
                    Community.createProfile(username)
                    // (Este cartel desaparece apenas hay nombre: lo demás sigue por su cuenta.)
                    AppFiles.scope.launch { Community.syncAfterLogin() }
                } catch (e: Exception) {
                    error = e.message
                }
                working = false
            }
        }
        error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodyMedium) }
    }
}

// MARK: - Aviso: actualizar la base de datos

/** Si la base de datos se armó antes de la 0.30 del iPhone, hay que pegar un texto corto más en Supabase. */
@Composable
fun DatabaseUpdateBanner() {
    // El servidor común lo actualiza quien administra la app: el texto está en Tu cuenta → Avanzado.
    if (CommonServer.isSet && Community.isHome) return
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val uri = LocalUriHandler.current
    val ref = runCatching { java.net.URI(Community.projectURL).host?.substringBefore('.') }.getOrNull()
    Surface(color = AppColors.card, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, AppColors.accent.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Sync, contentDescription = null, tint = AppColors.ink, modifier = Modifier.size(18.dp))
                Text("  Falta actualizar la base de datos", color = AppColors.ink, fontWeight = FontWeight.Bold)
            }
            Text("Para respuestas, reacciones, recomendaciones, clubes de lectura, rutas entre amigos, compartir tus estadísticas, medallas y favoritos, y poder borrar tu cuenta: copiá este texto, abrí el SQL Editor de Supabase, pegalo y tocá Run (no borra nada). Lo hace una sola persona, la que creó la comunidad. Después volvé a esta pantalla.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            PrimaryButton(if (copied) "¡Copiado!" else "Copiar el texto") { clipboard.setText(AnnotatedString(CommunitySetup.UPDATE_V3)); copied = true }
            if (!ref.isNullOrEmpty()) AccentLink("Abrir SQL Editor") { runCatching { uri.openUri("https://supabase.com/dashboard/project/$ref/sql/new") } }
        }
    }
}

// MARK: - Amigos

@Composable
fun FriendsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var username by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Community.loadFriends() }
    Page("Amigos") {
        item {
            SectionTitle("Agregar")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(username, { username = it.lowercase().trim() }, placeholder = { Text("Nombre de usuario de tu amigo") },
                                  singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                TextButton(enabled = !working && username.isNotBlank(), onClick = {
                    scope.launch {
                        working = true
                        message = null
                        message = try {
                            val found = Community.add(username)
                            if (found == null) "No encontré a nadie con ese nombre."
                            else {
                                username = ""
                                if (Community.friends.any { it.id == found.id }) "¡Listo! @${found.username} ya es tu amigo."
                                else "Le mandaste el pedido a @${found.username}. Cuando te agregue, van a ser amigos."
                            }
                        } catch (e: Exception) { e.message }
                        working = false
                    }
                }) { Text("Agregar", color = AppColors.accent, fontWeight = FontWeight.Bold) }
            }
            message?.let { Text(it, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
            Text("Son amigos cuando los dos se agregan. Ahí ven sus comentarios y puntajes.", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
        if (Community.requests.isNotEmpty()) {
            item { SectionTitle("Te quieren agregar") }
            Community.requests.forEach { person ->
                item(key = "pedido-${person.id}") {
                    PersonLine(person) {
                        TextButton(onClick = { scope.launch { runCatching { Community.follow(person) } } }) {
                            Text("Aceptar", color = AppColors.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item { SectionTitle("Amigos") }
        if (Community.friends.isEmpty()) item { Text("Todavía no tenés amigos en la comunidad.", color = AppColors.ink2) }
        Community.friends.forEach { person ->
            item(key = "amigo-${person.id}") {
                PersonLine(person, onClick = { Nav.push(Route.FriendProfile(person.id)) }) {
                    TextButton(onClick = { scope.launch { runCatching { Community.remove(person) } } }) {
                        Text("Sacar", color = AppColors.ink2)
                    }
                }
            }
        }
        if (Community.pending.isNotEmpty()) {
            item { SectionTitle("Esperando que te agreguen") }
            Community.pending.forEach { person ->
                item(key = "espera-${person.id}") {
                    PersonLine(person) {
                        TextButton(onClick = { scope.launch { runCatching { Community.remove(person) } } }) {
                            Text("Cancelar", color = AppColors.ink2)
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.size(20.dp))
            SecondaryButton("Invitar a un amigo", Icons.Filled.Share) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, inviteText())
                runCatching { context.startActivity(Intent.createChooser(send, "Invitar a un amigo")) }
            }
            Spacer(Modifier.size(8.dp))
            SecondaryButton("Mostrar código QR", Icons.Filled.QrCode) { Nav.push(Route.InviteQR) }
            Text("Le manda el código para unirse a tu comunidad y cómo instalar la app. El código no incluye ninguna contraseña.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

private fun inviteText() = """
¡Sumate a mi comunidad de Cómic Unlimited! Mi usuario es @${Community.me?.username ?: ""}.
1) Instalá la app. En Android: https://github.com/Ivorudz/comic-unlimited/releases/download/android/ComicUnlimited.apk — en iPhone: https://github.com/ivorudz/comic-unlimited/releases/latest (se abre con LiveContainer).
2) Copiá este código. En la app, pestaña Comunidad, tocá "Pegar" y "Unirme":
${Community.inviteCode}
3) Creá tu cuenta y agregame.
""".trim()

@Composable
private fun PersonLine(person: CommunityProfile, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp)) {
            AvatarView(person, 34.dp)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(person.name, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                if (!person.displayName.isNullOrBlank()) Text("@${person.username}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            trailing()
            if (onClick != null) Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = AppColors.ink2)
        }
        Divider()
    }
}

@Composable
fun CommunitySettingsScreen() {
    // La cuenta de Cómic Unlimited (servidor común) es más simple: nada de códigos ni claves.
    if (CommonServer.isSet && Community.isHome) { AccountScreen(); return }
    var copied by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    // La comunidad que se está editando (si después cambiás o la quitás, el nombre no pasa a otra).
    val editingID = remember { Community.activeID }
    var name by remember { mutableStateOf(Community.activeName) }
    DisposableEffect(Unit) { onDispose { Community.rename(editingID, name) } }
    Page(Community.activeName) {
        item {
            SectionTitle("Esta comunidad")
            OutlinedTextField(name, { name = it }, label = { Text("Nombre") }, singleLine = true, colors = fieldColors(),
                              shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.size(8.dp))
            SecondaryButton(if (copied) "¡Copiado!" else "Copiar código de invitación") {
                Community.rename(editingID, name)
                clipboard.setText(AnnotatedString(Community.inviteCode)); copied = true
            }
            Text("El nombre es solo para vos (y viaja en el código de invitación). Con el código, tus amigos se suman a esta misma comunidad.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            SectionTitle("Tu cuenta")
            Card {
                Text("@${Community.me?.username ?: ""}", color = AppColors.ink, fontWeight = FontWeight.Bold)
                Text(Community.email, color = AppColors.ink2)
                AccentLink("Cambiar el nombre de usuario", Icons.Filled.Edit) { Nav.push(Route.ChangeUsername) }
                AccentLink("Cambiar la contraseña", Icons.Filled.Key) { Nav.push(Route.ChangePassword) }
                AccentLink("Silenciados" + if (Community.muted.isNotEmpty()) " (${Community.muted.size})" else "", Icons.AutoMirrored.Filled.VolumeOff) {
                    Nav.push(Route.MutedPeople)
                }
                AccentLink("Mostrar código QR para invitar", Icons.Filled.QrCode) { Nav.push(Route.InviteQR) }
                SecondaryButton("Salir de tu cuenta") { Community.signOut(); Nav.pop() }
            }
            if (Community.isHome && Community.hasV6) ProgressSection()
            SectionTitle("Tus servidores")
            Card {
                Community.spaces.forEach { space ->
                    Row(Modifier.fillMaxWidth().clickable {
                        Community.rename(editingID, name)
                        Community.switchTo(space.id)
                        Nav.pop()
                    }.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(space.name, color = AppColors.ink, modifier = Modifier.weight(1f))
                        if (space.id == Community.activeID) Icon(Icons.Filled.Check, null, tint = AppColors.accent)
                    }
                }
                AccentLink("Usar otro servidor", Icons.Filled.Add) {
                    Community.rename(editingID, name)
                    Community.addingSpace = true
                    Nav.pop()
                }
            }
            Text("Se ve una por vez; tus comentarios y puntajes se suben a todas en las que entraste.", color = AppColors.ink2,
                 style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            SectionTitle("Quitar")
            SecondaryButton("Quitar esta comunidad del teléfono") { confirmReset = true }
            Text("Cierra tu sesión y borra del teléfono la dirección y la clave de esta comunidad. No borra nada de la base de datos.",
                 color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            if (Community.isLoggedIn) {
                Spacer(Modifier.size(8.dp))
                TextButton(onClick = { Nav.push(Route.DeleteAccount) }) {
                    Text("Borrar mi cuenta", color = AppColors.danger, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, containerColor = AppColors.card,
        title = { Text("¿Quitar ${Community.activeName} del teléfono?", color = AppColors.ink) },
        confirmButton = { TextButton(onClick = {
            name = ""   // para que no se le ponga este nombre a otra comunidad al salir
            Community.removeActiveSpace(); confirmReset = false; Nav.pop()
        }) { Text("Sí, quitar", color = AppColors.danger) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancelar", color = AppColors.ink2) } },
    )
}

// MARK: - Perfil de un amigo

@Composable
fun FriendProfileScreen(userID: String) {
    var profile by remember(userID) { mutableStateOf<CommunityProfile?>(null) }
    var activity by remember(userID) { mutableStateOf<List<RemoteReview>>(emptyList()) }
    var loading by remember(userID) { mutableStateOf(true) }
    var error by remember(userID) { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var shared by remember(userID) { mutableStateOf<SharedStats?>(null) }
    LaunchedEffect(userID) {
        try {
            profile = Community.profile(userID)
            activity = Community.activity(userID)
            shared = SharedStatsStore.fetch(userID)
            if (profile != null && activity.isEmpty() && Community.friends.none { it.id == userID })
                error = "Para ver sus comentarios y listas, tienen que agregarse los dos."
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }
    val opinions = activity.filter { it.comment != null || it.rating != null || it.thumbs != null || it.pages != null }
    fun list(status: String) = activity.filter { it.status == status }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }   // "mute" o "block"
    val scope = rememberCoroutineScope()
    val isMe = userID == Community.me?.id
    Page(profile?.name ?: "Perfil") {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                AvatarView(profile, 64.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(profile?.name ?: "", color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                    if (!profile?.displayName.isNullOrBlank()) Text("@${profile?.username}", color = AppColors.ink2)
                    if (Community.isMuted(userID)) Text("🔇 Silenciado", color = AppColors.ink2, fontWeight = FontWeight.SemiBold,
                                                        style = MaterialTheme.typography.bodySmall)
                }
                shared?.featured?.let { medal ->
                    Column(Modifier.width(90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        MedalBadge(medal, 56.dp)
                        Text(medal.title, color = AppColors.ink2, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
                             maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                if (profile != null && !isMe) Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más opciones", tint = AppColors.ink2) }
                    DropdownMenu(menu, { menu = false }) {
                        if (Community.isMuted(userID)) DropdownMenuItem(text = { Text("Dejar de silenciar") }, onClick = {
                            menu = false; Community.unmute(userID)
                        }) else DropdownMenuItem(text = { Text("Silenciar") }, onClick = { menu = false; confirm = "mute" })
                        DropdownMenuItem(text = { Text("Bloquear", color = AppColors.danger) }, onClick = { menu = false; confirm = "block" })
                    }
                }
            }
            profile?.bio?.takeIf { it.isNotEmpty() }?.let { Text(it, color = AppColors.ink, modifier = Modifier.padding(top = 10.dp)) }
            // De alguien de una comunidad que no es tu amigo no se ven sus listas ni sus números.
            val friend = Community.friends.any { it.id == userID }
            if (profile != null && !isMe && !friend) Column(Modifier.padding(top = 14.dp)) {
                val asked = Community.pending.any { it.id == userID }
                PrimaryButton(if (asked) "Pedido enviado" else if (Community.requests.any { it.id == userID }) "Aceptar como amigo" else "Agregar como amigo", enabled = !asked) {
                    profile?.let { who -> scope.launch { runCatching { Community.follow(who) }.onFailure { error = it.message } } }
                }
            }
            if (isMe || friend) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 14.dp)) {
                Stat("${profile?.readCount ?: list("leido").size}", "leídos", Modifier.weight(1f))
                Stat("${opinions.count { it.comment != null }}", "comentarios", Modifier.weight(1f))
                Stat("${opinions.count { it.rating != null || it.thumbs != null }}", "puntuados", Modifier.weight(1f))
            }
            shared?.let { FriendStatsSection(it) }
            Box(Modifier.padding(top = 16.dp).horizontalScroll(rememberScrollState())) {
                ChoiceChips(listOf(0, 1, 2, 3), tab, { listOf("Comentarios", "Leyendo", "Quiere leer", "Leídos")[it] }) { tab = it }
            }
        }
        when {
            loading -> item { LoadingRow("Cargando…") }
            error != null -> item { Text(error ?: "", color = AppColors.ink2, modifier = Modifier.padding(top = 12.dp)) }
            else -> {
                val items = listOf(opinions, list("leyendo"), list("quiero"), list("leido"))[tab]
                if (items.isEmpty()) item {
                    Text(if (tab == 0) "Todavía no comentó ni puntuó nada."
                         else if (profile?.shareLists == false) "No comparte sus listas." else "No hay nada en esta lista.",
                         color = AppColors.ink2, modifier = Modifier.padding(top = 12.dp))
                }
                items.forEach { r -> item(key = r.id) { RemoteReviewRow(r) } }
            }
        }
    }
    val who = profile
    if (confirm != null && who != null) {
        val blocking = confirm == "block"
        AlertDialog(
            onDismissRequest = { confirm = null }, containerColor = AppColors.card,
            title = { Text(if (blocking) "¿Bloquear a @${who.username}?" else "¿Silenciar a @${who.username}?", color = AppColors.ink) },
            text = { Text(if (blocking) "Deja de ser tu amigo (no ve más lo tuyo), no ves sus cosas y no te aparecen sus pedidos. No se le avisa."
                          else "Dejás de ver sus comentarios, respuestas, recomendaciones y actividad. Siguen siendo amigos y no se le avisa.",
                          color = AppColors.ink2) },
            confirmButton = { TextButton(onClick = {
                confirm = null
                if (blocking) scope.launch { runCatching { Community.block(who) }; Nav.pop() } else Community.mute(who)
            }) { Text(if (blocking) "Bloquear" else "Silenciar", color = AppColors.danger) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancelar", color = AppColors.ink2) } },
        )
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(AppColors.card).border(1.dp, AppColors.line, RoundedCornerShape(12.dp))
               .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = AppColors.ink, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
        Text(label, color = AppColors.ink2, style = MaterialTheme.typography.labelMedium)
    }
}

// MARK: - Editar tu perfil

private val AVATARS = listOf("🦸", "🦹", "🕷️", "🦇", "⚡️", "🔥", "🛡️", "🤖", "👽", "🐉", "💀", "⭐️")

@Composable
fun EditProfileScreen() {
    var displayName by rememberSaveable { mutableStateOf("") }
    var bio by rememberSaveable { mutableStateOf("") }
    var avatar by rememberSaveable { mutableStateOf("") }
    var shareLists by rememberSaveable { mutableStateOf(true) }
    var shareStats by rememberSaveable { mutableStateOf(Community.sharesStats) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Foto de la galería o de la cámara elegida (se sube al tocar Guardar).
    var pendingPhoto by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var showHeroes by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { ProfilePhoto.decode(context, uri)?.let { pendingPhoto = it } }
    }
    var cameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val takePhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) scope.launch { ProfilePhoto.decode(context, uri)?.let { pendingPhoto = it } }
    }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        Community.loadMe()
        if (!loaded) {
            val me = Community.me
            displayName = me?.displayName ?: ""; bio = me?.bio ?: ""; avatar = me?.avatar ?: ""; shareLists = me?.shareLists ?: true
            loaded = true
        }
    }
    Page("Editar perfil") {
        item {
            if (Community.needsDatabaseUpdate) DatabaseUpdateBanner()
            SectionTitle("Tu foto")
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AvatarView(CommunityProfile(Community.me?.id ?: "", Community.me?.username ?: "?", displayName = displayName, avatar = avatar),
                           96.dp, preview = pendingPhoto?.asImageBitmap())
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Galería", Icons.Filled.PhotoLibrary, Modifier.weight(1f)) {
                    pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                SecondaryButton("Cámara", Icons.Filled.PhotoCamera, Modifier.weight(1f)) {
                    runCatching {
                        val uri = ProfilePhoto.cameraUri(context)
                        cameraUri = uri
                        takePhoto.launch(uri)
                    }
                }
                SecondaryButton("Héroe", Icons.Filled.Shield, Modifier.weight(1f)) { showHeroes = true }
            }
            Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Inicial", color = AppColors.ink, fontWeight = FontWeight.SemiBold,
                     modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (avatar.isEmpty()) AppColors.accent.copy(alpha = 0.25f) else AppColors.chip)
                         .clickable { avatar = ""; pendingPhoto = null }.padding(horizontal = 12.dp, vertical = 8.dp))
                AVATARS.forEach { emoji ->
                    Text(emoji, fontSize = 24.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (avatar == emoji) AppColors.accent.copy(alpha = 0.25f) else AppColors.paper)
                        .clickable { avatar = emoji; pendingPhoto = null }.padding(6.dp))
                }
            }
            Text("Una foto de tu galería o de la cámara, un héroe de Comic Vine, un emoji o tu inicial. La ven tus amigos y tus comunidades.", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
                 modifier = Modifier.padding(top = 6.dp))
            SectionTitle("Nombre y bio")
            OutlinedTextField(displayName, { displayName = it.take(40) }, placeholder = { Text("Nombre para mostrar (opcional)") }, singleLine = true,
                              colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(bio, { bio = it.take(200) }, placeholder = { Text("Una frase sobre vos (opcional)") }, minLines = 2, maxLines = 4,
                              colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.size(14.dp))
            Card {
                SwitchLine("Compartir mis listas con mis amigos", shareLists) { shareLists = it }
                Text("Tus amigos ven qué estás leyendo, qué querés leer y qué leíste, qué empezás y terminás, y tus puntos en las rutas. Tus comentarios y puntajes los ven siempre (y también tus comunidades, si elegís mostrarlos ahí).",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.size(14.dp))
            Card {
                SwitchLine("Compartir mis estadísticas, medallas y favoritos", shareStats) { shareStats = it }
                Text("Tus amigos ven en tu perfil cuántos cómics leíste este año, páginas, horas, tu mejor racha, tu meta, las series que más leés, tus medallas y tus favoritos. Tu historial (qué leíste, cuándo y cuánto tiempo) no lo ve nadie más.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.size(14.dp))
            PrimaryButton(if (saving) "Guardando…" else "Guardar", enabled = !saving && Community.hasProfileV2) {
                scope.launch {
                    saving = true
                    error = null
                    try {
                        val old = Community.me?.avatar
                        val chosen = pendingPhoto?.let { Community.uploadProfilePhoto(it) } ?: avatar
                        Community.updateProfile(displayName, bio, chosen, shareLists)
                        // La foto anterior ya no se usa: se borra.
                        if (old != null && old != chosen) Community.deleteProfilePhoto(old)
                        if (Community.sharesStats != shareStats) {
                            Community.sharesStats = shareStats
                            SharedStatsStore.sync(force = true)
                        }
                        Nav.pop()
                    } catch (e: Exception) {
                        error = e.message
                    }
                    saving = false
                }
            }
            error?.let { Text(it, color = AppColors.accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
        }
    }
    if (showHeroes) HeroPickerSheet({ id, url ->
        ProfilePhoto.heroCode(id)?.let { code ->
            HeroImages.remember(id, url)
            avatar = code
            pendingPhoto = null
        }
    }) { showHeroes = false }
}

// MARK: - Tarjeta en la pestaña Perfil

@Composable
fun ProfileCommunityCard() {
    val me = Community.me
    if (Community.isLoggedIn && me != null) {
        LaunchedEffect(me.id) { Community.loadMe(); Community.loadFriends() }
        Surface(onClick = { Nav.push(Route.EditProfile) }, color = AppColors.card, shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AppColors.line), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AvatarView(me, 52.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(me.name, color = AppColors.ink, fontWeight = FontWeight.ExtraBold)
                    val n = Community.friends.size
                    Text("@${me.username} · $n ${if (n == 1) "amigo" else "amigos"}", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                    me.bio?.takeIf { it.isNotEmpty() }?.let { Text(it, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                }
                Text("Editar perfil", color = AppColors.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
            }
        }
    } else {
        SettingsRow(Icons.Filled.People, "Creá tu cuenta o entrá", "Guarda tu progreso y te deja entrar a comunidades") { Nav.selectTab(Tab.COMUNIDAD) }
    }
}
