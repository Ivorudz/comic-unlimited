package com.comicunlimited.app

import android.content.pm.ActivityInfo
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(applicationContext)
        Library.init(applicationContext)
        PanelStore.init(applicationContext)
        AppFiles.init(applicationContext)
        AppUpdates.init(applicationContext)
        RealLibrary.init()
        // Lo que ya habías leído en Marvel Comics pasa al historial (una sola vez).
        runCatching { ReadingHistory.addOldMarvelReads() }
        MetronSync.init()
        Community.init()
        AccountProgress.init()
        WebShare.init(applicationContext)
        MarvelScripts.init(applicationContext)
        RemoteImages.init(applicationContext)
        PersonRoles.init(applicationContext)
        GuideRoutesStore.init(applicationContext)
        // Como en el iPhone: la app va derecha; solo el lector deja girar el teléfono.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        enableEdgeToEdge()
        setContent {
            AppTheme {
                Root()
                // Conseguir la clave de Comic Vine o Metron: arriba de todo, también de la bienvenida (que queda en su paso).
                AccountSignUp.open?.let { AccountSignUpScreen(it, onClose = { AccountSignUp.open = null }) }
            }
        }
        handleOpen(intent)
        // ¿Hay una versión nueva en GitHub? Siempre al abrir la app (estaba cerrada); al volver a ella,
        // como mucho una vez cada 6 horas (onResume).
        if (savedInstanceState == null) lifecycleScope.launch { AppUpdates.check(force = true) }
    }

    override fun onResume() {
        super.onResume()
        // Al volver a la app después de un rato, Recién salidos se actualiza por detrás.
        lifecycleScope.launch { DiscoverModel.refreshIfStale() }
        // Novedades de la comunidad (respuestas, recomendaciones, pedidos): aviso arriba y número en la pestaña.
        // Antes, tu progreso: lo que leíste en otro teléfono aparece al abrir.
        AppFiles.scope.launch { AccountProgress.sync() }
        lifecycleScope.launch { runCatching { Social.checkNews() } }
        // ¿Hay una versión nueva en GitHub? (como mucho una vez cada 6 horas; AppUpdates.kt)
        lifecycleScope.launch { AppUpdates.check() }
    }

    override fun onStop() {
        super.onStop()
        // Al salir de la app se guarda lo último sin esperar.
        AppFiles.scope.launch { AccountProgress.sync() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpen(intent)
    }

    /** "Abrir con" / "Compartir" desde otra app: importa los archivos y muestra la Biblioteca. */
    private fun handleOpen(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        intent?.action = null // para que no se vuelva a importar al girar
        Nav.reader = null
        Nav.marvel = null
        Nav.tab = Tab.BIBLIOTECA
        Nav.popToRoot(Tab.BIBLIOTECA)
        lifecycleScope.launch { Nav.importFiles(applicationContext, uris) }
    }
}

/** Las cinco pestañas, como en el iPhone. */
enum class Tab(val label: String, val icon: ImageVector) {
    INICIO("Inicio", Icons.Filled.Home),
    BIBLIOTECA("Biblioteca", Icons.AutoMirrored.Filled.MenuBook),
    RUTAS("Rutas", Icons.Filled.Map),
    COMUNIDAD("Comunidad", Icons.Filled.Forum),
    PERFIL("Perfil", Icons.Filled.Person),
}

@Composable
fun Root() {
    if (!Settings.welcomeDone) {
        WelcomeScreen(onFinish = { toLibrary ->
            Settings.setWelcome(true)
            if (toLibrary) Nav.tab = Tab.BIBLIOTECA
        })
        return
    }

    // Va antes del lector: así, al volver de leer, cada pantalla sigue donde la dejaste.
    val holder = rememberSaveableStateHolder()

    if (AccountProgress.askOwner) ProgressOwnerDialog()
    Nav.skipAsk?.let { ask ->
        fun choose(again: Boolean) {
            Nav.skipAsk = null
            if (again) RereadPlan.add(ask.upcoming.skipped)
            AppFiles.scope.launch { MarvelReading.queueNext(ask.entry.id, ask.entry.query, ask.entry.context) }
        }
        SkipDialog(ask.upcoming.skipped, ask.upcoming.next?.query?.title, onSkip = { choose(false) }, onAgain = { choose(true) })
    }
    Nav.marvel?.let { open ->
        key(open) { MarvelWebScreen(open, onClose = { Nav.marvel = null }) }
        return
    }

    Nav.reader?.let { id ->
        // Cada cómic es un lector nuevo (si no, quedarían las páginas y la posición del anterior).
        key(id) {
            ReaderScreen(id, onClose = { Nav.reader = null }, onOpenNext = { previous, next -> Nav.readNext(previous, next) })
        }
        return
    }

    Appearance.load()
    Scaffold(
        containerColor = AppColors.paper,
        bottomBar = {
            if (Appearance.modern) { FloatingTabBar(); return@Scaffold }
            // Mismo tamaño de letra para todas las pestañas (que entren en un renglón con letra grande).
            val screenPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
            val itemPx = (screenPx / Tab.entries.size - with(LocalDensity.current) { 22.dp.toPx() }).toInt()
            val labelStyle = rememberTabLabelStyle(Tab.entries.map { it.label }, MaterialTheme.typography.labelMedium, itemPx)
            NavigationBar(containerColor = AppColors.card) {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = Nav.tab == item,
                        // Tocar la pestaña en la que ya estás vuelve a su pantalla principal (como en el iPhone).
                        onClick = { Nav.selectTab(item) },
                        icon = { TabIcon(item) },
                        label = { Text(item.label, style = labelStyle, maxLines = 1, softWrap = false) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AppColors.onAccent,
                            selectedTextColor = AppColors.accent,
                            indicatorColor = AppColors.accent,
                            unselectedIconColor = AppColors.ink2,
                            unselectedTextColor = AppColors.ink2,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        val tab = Nav.tab
        val stack = Nav.stack(tab)
        BackHandler(enabled = stack.isNotEmpty()) { Nav.pop() }
        ModernBackground {
        Box(Modifier.fillMaxSize().padding(padding)) {
            // Cada pantalla recuerda lo suyo (lo escrito, hasta dónde bajaste) mientras siga abierta.
            val top = stack.lastOrNull()
            holder.SaveableStateProvider("$tab-${stack.size}-${top?.hashCode() ?: 0}") {
                if (top != null) RouteScreen(top) else when (tab) {
                    Tab.INICIO -> HomeScreen()
                    Tab.BIBLIOTECA -> LibraryScreen()
                    Tab.RUTAS -> RoutesTab()
                    Tab.COMUNIDAD -> CommunityTab()
                    Tab.PERFIL -> ProfileScreen()
                }
            }
            // Aviso de novedades de la comunidad (no en la pestaña Comunidad, donde ya se ven).
            val news = Social.newsBanner
            if (news != null && tab != Tab.COMUNIDAD) {
                LaunchedEffect(news) {
                    kotlinx.coroutines.delay(8000)
                    if (Social.newsBanner == news) Social.newsBanner = null
                }
                Box(Modifier.align(Alignment.TopCenter).statusBarsPadding()) {
                    CommunityNewsBanner(news, onOpen = { Social.newsBanner = null; Nav.selectTab(Tab.COMUNIDAD) },
                                        onClose = { Social.newsBanner = null })
                }
            }
        }
        }
    }
}

/** Ícono de la pestaña; en Comunidad, con el número rojo de novedades. */
@Composable
private fun TabIcon(item: Tab, tint: Color = androidx.compose.material3.LocalContentColor.current) {
    val count = if (item == Tab.COMUNIDAD) Social.badgeCount else 0
    androidx.compose.material3.BadgedBox(badge = {
        if (count > 0) androidx.compose.material3.Badge { Text(if (count > 99) "99+" else "$count") }
    }) {
        Icon(item.icon, contentDescription = if (count > 0) "${item.label}, $count novedades" else null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/** Barra de pestañas flotante de vidrio (Estilo moderno), como `FloatingTabBar` del iPhone. */
@Composable
private fun FloatingTabBar() {
    val screenPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val itemPx = ((screenPx - with(LocalDensity.current) { 40.dp.toPx() }) / Tab.entries.size - with(LocalDensity.current) { 12.dp.toPx() }).toInt()
    val labelStyle = rememberTabLabelStyle(Tab.entries.map { it.label }, MaterialTheme.typography.labelSmall, itemPx)
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Surface(shape = RoundedCornerShape(30.dp), color = AppColors.card.copy(alpha = if (AppColors.current.dark) 0.82f else 0.9f),
                border = cardBorder(), shadowElevation = 10.dp, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Tab.entries.forEach { item ->
                    val selected = Nav.tab == item
                    val bg by androidx.compose.animation.animateColorAsState(if (selected) AppColors.accent.copy(alpha = 0.16f) else Color.Transparent, label = "tab")
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                           modifier = Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(bg)
                               .clickable {
                                   if (!selected) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                   Nav.selectTab(item)
                               }.padding(vertical = 7.dp)) {
                        TabIcon(item, if (selected) AppColors.accent else AppColors.ink2)
                        Text(item.label, style = labelStyle, color = if (selected) AppColors.accent else AppColors.ink2,
                             fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** Inicio: buscador, Seguir leyendo (tus archivos) y Descubrir, en el orden de Personalizar → Inicio. */
@Composable
private fun HomeScreen() {
    BrowsingAs(null)
    val sections = Appearance.visibleHome
    val discoverParts = setOf(HomeSection.RECENT, HomeSection.MY_SERIES, HomeSection.NEW_SERIES, HomeSection.PUBLISHERS)
    // Recién salidos, De tus series, Series nuevas y Editoriales salen de la misma consulta de la semana.
    if (sections.any { it in discoverParts } && HomeSection.RECENT !in sections) {
        LaunchedEffect(Settings.accountsVersion) { DiscoverModel.load() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScroll(Tab.INICIO)).padding(vertical = 16.dp)) {
        Column(Modifier.padding(horizontal = 18.dp).appearIn(0), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BigTitle("Inicio")
            AppUpdates.available?.takeIf { AppUpdates.showBanner }?.let { UpdateBanner(it) }
            HomeSearchBar()
        }
        // "Descubrir" va antes de la primera fila que no sea Seguir leyendo.
        val firstDiscover = sections.firstOrNull { it != HomeSection.CONTINUE }
        sections.forEachIndexed { index, section ->
            Column(Modifier.appearIn(index + 1)) {
                if (section == firstDiscover) Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Descubrir") }
                when (section) {
                    HomeSection.CONTINUE -> ContinueSection()
                    HomeSection.RECENT -> RecentReleasesSection()
                    HomeSection.FOR_YOU -> ForYouSection()
                    HomeSection.MY_SERIES -> DiscoverModel.topCategories.filter { it.id == "mias" }.forEach { CategorySection(it) }
                    HomeSection.NEW_SERIES -> DiscoverModel.topCategories.filter { it.id == "nuevas" }.forEach { CategorySection(it) }
                    HomeSection.GENRES -> GenreSections()
                    HomeSection.PUBLISHERS -> DiscoverModel.publisherCategories.forEach { CategorySection(it) }
                }
            }
        }
        Text("Datos y portadas: Comic Vine y Metron. Las portadas pertenecen a sus editoriales.", color = AppColors.ink2,
             style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 24.dp))
    }
}

@Composable
private fun ContinueSection() {
    val recent = continueItems()
    if (recent.isNotEmpty()) {
        Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Seguir leyendo") }
        LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(recent, key = { it.key }) { item ->
                when (item) {
                    is RecentItem.File -> ContinueCard(item.comic)
                    is RecentItem.Marvel -> MarvelContinueCard(item.entry)
                }
            }
        }
    } else if (Library.comics.isEmpty()) {
        Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Seguir leyendo") }
        Card(Modifier.padding(horizontal = 18.dp)) {
            Text("Cuando empieces a leer uno de tus cómics, va a aparecer acá.", color = AppColors.ink2)
            SecondaryButton("Ir a la Biblioteca") { Nav.selectTab(Tab.BIBLIOTECA) }
        }
    }
}

/** Un cómic de "Seguir leyendo": un archivo tuyo o uno que estás leyendo en Marvel Comics. */
private sealed interface RecentItem {
    val key: String
    val date: Long
    val issueID: Int?

    data class File(val comic: LocalComic) : RecentItem {
        override val key get() = "f-${comic.id}"
        override val date get() = comic.lastOpened ?: comic.added
        override val issueID get() = comic.cvIssueID
    }

    data class Marvel(val entry: MarvelReading.Entry) : RecentItem {
        override val key get() = "m-${entry.id}"
        override val date get() = entry.lastOpened
        override val issueID get() = entry.id
    }
}

/** Tus archivos y lo de Marvel Comics, mezclados por fecha; un solo cómic por número (queda el más reciente). */
private fun continueItems(): List<RecentItem> {
    val files = Library.continueReading.map { RecentItem.File(it) }
    if (!Settings.marvelEnabled) return files
    // Lo de Marvel que después terminaste en tus archivos (el mismo número) ya no va.
    val finishedHere = Library.comics.filter { it.finished }
    val marvel = MarvelReading.recent.filter { entry ->
        finishedHere.none { c ->
            (c.lastOpened ?: 0) >= entry.lastOpened &&
                (c.cvIssueID == entry.id || c.contents.orEmpty().any { it.cvID == entry.id })
        }
    }
    val all = (files + marvel.map { RecentItem.Marvel(it) }).sortedByDescending { it.date }
    val seen = HashSet<Int>()
    return oneCardPerContext(all.filter { item -> item.issueID?.let { seen.add(it) } ?: true })
}

/** Una sola tarjeta por ruta, lista o arco: la del cómic que abriste último (si volvés a uno más viejo
 *  de la ruta, la tarjeta vuelve con vos). [items]: lo más reciente primero. */
private fun oneCardPerContext(items: List<RecentItem>): List<RecentItem> {
    fun contextOf(item: RecentItem) = when (item) {
        is RecentItem.File -> item.comic.lastContext
        is RecentItem.Marvel -> item.entry.context
    }
    // La que abriste último (la primera: van de la más reciente a la más vieja).
    val groups = items.indices.groupBy { i -> contextOf(items[i])?.takeIf { it.kind != ReadContext.Kind.SERIES }?.let { it.kind to it.id } }
    val hidden = groups.filterKeys { it != null }.values.flatMap { it.drop(1) }.toSet()
    return items.filterIndexed { i, _ -> i !in hidden }
}

/** Tarjeta de "Seguir leyendo": tocar abre el lector; mantener apretado, el menú. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueCard(comic: LocalComic) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.width(Settings.coverSize.cardWidth.dp).pressScale().routeTint(comic.lastContext)
                   .combinedClickable(onClick = { Nav.read(comic) }, onLongClick = { menu = true })) {
            LocalCover(comic, Modifier.fillMaxWidth())
            Text(comic.displayTitle, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                 maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            // De qué arco, serie, lista o ruta venías.
            comic.lastContext?.let { ContinueContextLabel(it) }
            Text(comic.progressText(), color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 2)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Seguir leyendo") }, onClick = { menu = false; Nav.read(comic) })
            DropdownMenuItem(text = { Text("Ver el cómic") }, onClick = { menu = false; Nav.showDetail(comic) })
            DropdownMenuItem(text = { Text("Quitar de Seguir leyendo") }, onClick = {
                menu = false
                Library.hideFromRecent(comic.id)
                // También sale la copia que estás leyendo en Marvel Comics.
                comic.cvIssueID?.let { MarvelReading.remove(it) }
            })
        }
    }
}

/** La ruta de la guía, si lo abriste desde una ruta. */
fun ReadContext.routeInfo(): RouteInfo? = if (kind == ReadContext.Kind.ROUTE) RouteInfo.all.getOrNull(id) else null

/** Color de la ruta, un poco más claro en modo oscuro (para que se lea). */
@Composable
private fun RouteInfo.readableColor(): Color =
    if (AppColors.current.dark) androidx.compose.ui.graphics.lerp(color, Color.White, 0.35f) else color

/** Las tarjetas de "Seguir leyendo" de una ruta se tiñen levemente con su color (fondo y borde). */
@Composable
fun Modifier.routeTint(context: ReadContext?): Modifier {
    val route = context?.routeInfo() ?: return this
    val shape = RoundedCornerShape(14.dp)
    return this
        .clip(shape)
        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(route.color.copy(alpha = 0.30f), route.color.copy(alpha = 0.05f))))
        .border(1.5.dp, route.color.copy(alpha = 0.7f), shape)
        .padding(6.dp)
}

/** "Ruta: Avengers" con el ícono y el color de la ruta; los demás contextos, como siempre. */
@Composable
fun ContinueContextLabel(context: ReadContext) {
    val route = context.routeInfo()
    if (route == null) {
        Text(context.label, color = AppColors.accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
             maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    val color = route.readableColor()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(route.icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(3.dp))
        Text(context.label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
             maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pestaña que todavía no está hecha en Android. */
@Composable
private fun ComingSoon(title: String, stage: Int, text: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp)) {
        BigTitle(title)
        SectionTitle("Llega en la etapa $stage")
        Card { Text(text, color = AppColors.ink2) }
    }
}
