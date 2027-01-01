package com.comicunlimited.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException

/** Pantallas a las que se puede ir desde cualquier pestaña (como `CVRoute` y `LibraryRoute` del iPhone). */
sealed interface Route {
    data object Search : Route
    data class Series(val id: Int, val name: String) : Route
    data class Issue(val id: Int, val title: String) : Route
    data class Arc(val id: Int, val name: String) : Route
    data class Person(val id: Int, val name: String) : Route
    data class Character(val id: Int, val name: String) : Route
    data class PersonWork(val personID: Int, val personName: String, val volumeID: Int, val volumeName: String) : Route
    data class MetronIssue(val id: Int) : Route
    data class LocalDetail(val comicID: String) : Route
    data class LinkPicker(val comicID: String) : Route
    data class SeriesFolder(val seriesID: Int?) : Route
    data object ReviewLinks : Route
    data object Upcoming : Route
    /** "Ver todo" de una fila de Inicio. */
    data class HomeGrid(val id: String) : Route
    data object Accounts : Route
    data object CustomLists : Route
    data class CustomList(val id: Int) : Route
    data class ReadingOrderPicker(val arcID: Int, val arcName: String) : Route
    data class GuideRoute(val routeID: String) : Route
    /** `issueID`: su primer número (si sumás o sacás números, la posición cambia y esto no). */
    data class GuideBlock(val routeID: String, val issueID: Int, val path: String) : Route
    data class GuideEra(val routeID: String, val era: Int) : Route
    data class GuideSeries(val query: String, val year: Int, val title: String) : Route
    data object Appearance : Route
    data object Friends : Route
    data object CommunitySettings : Route
    data object EditProfile : Route
    data class ForgotPassword(val email: String) : Route
    data object ChangePassword : Route
    data object ChangeUsername : Route
    data object DeleteAccount : Route
    data object MutedPeople : Route
    data object InviteQR : Route
    /** Comunidades (0.21, CommunityGroups.kt). */
    data class Group(val id: String) : Route
    data class GroupSettings(val id: String) : Route
    data object NewGroup : Route
    data object JoinGroup : Route
    data object WebShare : Route
    data object Sources : Route
    data class Source(val url: String) : Route
    /** "Descargar" de una ficha: busca serie y número en tus fuentes. */
    data class FindInSources(val series: String, val number: String?) : Route
    /** "Descargar los que faltan" de un arco o una lista (BulkDownload.kt). */
    data class MissingDownload(val name: String, val wanted: List<WantedIssue>) : Route
    data object WordPress : Route
    data class WordPressPost(val post: WPPost) : Route
    data class FriendProfile(val userID: String) : Route
    /** Un club de lectura (por su código en la comunidad). */
    data class Club(val id: String) : Route
    data class TPBEditor(val comicID: String) : Route
    data class PublisherFolder(val name: String) : Route
    data object ReadingHistory : Route
    data object ReadingProfiles : Route
    data object Diagnostics : Route
    data object HomeOrder : Route
    data object AppUpdate : Route
    // Perfil (0.11)
    data object Configuration : Route
    data object ReaderOptions : Route
    data object StorageSpace : Route
    data object Stats : Route
    /** Estadísticas → "Ver todos" (year null = de siempre). */
    data class StatsTop(val kind: ReadingStats.TopKind, val year: Int?) : Route
    data object RouteReads : Route
    data object MedalList : Route
    data object MyReviews : Route
    data object YearReview : Route
    data class ProfileList(val status: ReadStatus) : Route
}

/** Hacia dónde ir: pestaña elegida, pantallas abiertas en cada pestaña, lector e importación. */
object Nav {
    var tab by mutableStateOf(Tab.INICIO)
    private val stacks = mutableStateMapOf<Tab, List<Route>>()
    var reader by mutableStateOf<String?>(null)
    /** La pantalla de Marvel Comics (MarvelScreen.kt), a pantalla completa como el lector. */
    var marvel by mutableStateOf<MarvelOpen?>(null)

    fun stack(tab: Tab = this.tab) = stacks[tab].orEmpty()

    fun push(route: Route) { stacks[tab] = stack() + route }
    fun pop() { stacks[tab] = stack().dropLast(1) }
    fun popToRoot(tab: Tab = this.tab) { stacks[tab] = emptyList() }

    /** Cuántas veces se tocó la pestaña estando ya en su comienzo (para subir hasta arriba). */
    private val scrollTops = mutableStateMapOf<Tab, Int>()
    fun scrollTopTaps(t: Tab) = scrollTops[t] ?: 0

    /** Tocar la pestaña en la que estás: si hay pantallas abiertas, vuelve a su comienzo; si ya estás ahí, sube hasta arriba. */
    fun selectTab(t: Tab) {
        when {
            t != tab -> tab = t
            stack(t).isNotEmpty() -> popToRoot(t)
            else -> scrollTops[t] = scrollTopTaps(t) + 1
        }
    }

    /**
     * Abre el lector. Si lo abriste desde un arco, serie, lista o ruta a la que pertenece, se guarda
     * (para "Siguiente número"). `context` = el del anterior, cuando viene de "Siguiente número".
     */
    fun read(comic: LocalComic, context: ReadContext? = null) {
        val ctx = context ?: BrowsingContext.current
        if (ctx != null && NextIssue.belongs(comic, ctx)) {
            Library.setContext(comic.id, ctx)
            // Empezar a leer desde un arco pasa el arco a "Leyendo" (en Perfil).
            if (ctx.kind == ReadContext.Kind.ARC) RealLibrary.startedArc(ctx.id, ctx.name)
        }
        Library.opened(comic.id)
        reader = comic.id
    }

    /** "Siguiente número": abre el otro en el mismo arco, serie, lista o ruta. El terminado sale de Seguir leyendo. */
    fun readNext(previous: LocalComic, next: LocalComic) {
        val context = Library.comic(previous.id)?.lastContext
        if (Library.comic(previous.id)?.finished == true) Library.hideFromRecent(previous.id)
        read(next, context)
    }

    /** Tocar un cómic tuyo abre su ficha de Comic Vine si la tiene; si no, la ficha simple. */
    fun showDetail(comic: LocalComic) {
        val cv = comic.cvIssueID
        push(if (cv != null) Route.Issue(cv, comic.displayTitle) else Route.LocalDetail(comic.id))
    }

    /** Los que siguen ya los leíste: saltearlos o volver a leerlos (al tocar "Ya lo terminé"). */
    var skipAsk by mutableStateOf<SkipAsk?>(null)

    /** Importar (desde el botón ＋ o desde "Abrir con" de otra app). */
    var importing by mutableStateOf(false)
    var importMessage by mutableStateOf<String?>(null)
    var importStep by mutableStateOf("Importando…")

    suspend fun importFiles(context: android.content.Context, uris: List<android.net.Uri>) {
        if (uris.isEmpty() || importing) return
        importing = true
        importStep = "Importando…"
        importMessage = null
        var result = Library.import(context, uris)
        if (Settings.autoLink && Settings.hasComicVine && result.addedIDs.isNotEmpty()) {
            importStep = "Buscando las fichas de Comic Vine…"
            result = ComicVineMatcher.linkImported(result)
        }
        importMessage = result.message
        importing = false
    }
}

/** La pantalla de cada ruta, con su barra de arriba. */
@Composable
fun RouteScreen(route: Route) {
    Column(Modifier.fillMaxSize()) {
        when (route) {
            Route.Search -> SearchScreen()
            is Route.Series -> SeriesScreen(route.id, route.name)
            is Route.Issue -> IssueScreen(route.id, route.title)
            is Route.Arc -> ArcScreen(route.id, route.name)
            is Route.Person -> PersonScreen(route.id, route.name)
            is Route.Character -> CharacterScreen(route.id, route.name)
            is Route.PersonWork -> PersonWorkScreen(route.personID, route.personName, route.volumeID, route.volumeName)
            is Route.MetronIssue -> MetronIssueScreen(route.id)
            is Route.LocalDetail -> {
                val comic = Library.comic(route.comicID)
                if (comic == null) { BackBar("Cómic") { Nav.pop() } } else LocalComicDetailScreen(comic, onBack = { Nav.pop() })
            }
            is Route.LinkPicker -> LinkPickerScreen(route.comicID)
            is Route.SeriesFolder -> SeriesFolderScreen(route.seriesID)
            Route.ReviewLinks -> ReviewLinksScreen()
            Route.Upcoming -> UpcomingScreen()
            is Route.HomeGrid -> HomeGridScreen(route.id)
            Route.CustomLists -> CustomListsScreen()
            is Route.CustomList -> CustomListScreen(route.id)
            is Route.ReadingOrderPicker -> ReadingOrderPickerScreen(route.arcID, route.arcName)
            is Route.GuideRoute -> GuideRouteScreen(route.routeID)
            is Route.GuideBlock -> GuideBlockScreen(route.routeID, route.issueID, route.path)
            is Route.GuideEra -> GuideEraScreen(route.routeID, route.era)
            is Route.GuideSeries -> GuideSeriesScreen(route.query, route.year, route.title)
            Route.Accounts -> { BackBar("Cuentas") { Nav.pop() }; AccountsScreen() }
            Route.Appearance -> { BackBar("Personalizar") { Nav.pop() }; AppearanceScreen() }
            Route.Friends -> FriendsScreen()
            Route.WebShare -> WebShareScreen()
            Route.Sources -> SourcesScreen()
            is Route.Source -> SourceDetailScreen(route.url)
            is Route.FindInSources -> FindInSourcesScreen(route.series, route.number)
            is Route.MissingDownload -> MissingDownloadScreen(route.name, route.wanted)
            Route.WordPress -> WordPressScreen()
            is Route.WordPressPost -> WordPressPostScreen(route.post)
            Route.CommunitySettings -> CommunitySettingsScreen()
            Route.EditProfile -> EditProfileScreen()
            is Route.ForgotPassword -> ForgotPasswordScreen(route.email)
            Route.ChangePassword -> ChangePasswordScreen()
            Route.ChangeUsername -> ChangeUsernameScreen()
            Route.DeleteAccount -> DeleteAccountScreen()
            Route.MutedPeople -> MutedPeopleScreen()
            Route.InviteQR -> InviteQRScreen()
            is Route.Group -> GroupScreen(route.id)
            is Route.GroupSettings -> GroupSettingsScreen(route.id)
            Route.NewGroup -> NewGroupScreen()
            Route.JoinGroup -> JoinGroupScreen()
            is Route.FriendProfile -> FriendProfileScreen(route.userID)
            is Route.Club -> ClubScreen(route.id)
            is Route.TPBEditor -> TPBEditorScreen(route.comicID)
            is Route.PublisherFolder -> PublisherFolderScreen(route.name)
            Route.ReadingHistory -> ReadingHistoryScreen()
            Route.ReadingProfiles -> ReadingProfilesScreen()
            Route.Diagnostics -> DiagnosticsScreen()
            Route.HomeOrder -> HomeOrderScreen()
            Route.AppUpdate -> AppUpdateScreen()
            Route.Configuration -> SettingsScreen()
            Route.ReaderOptions -> ReaderOptionsScreen()
            Route.StorageSpace -> StorageScreen()
            Route.Stats -> ProfileStatsScreen()
            is Route.StatsTop -> StatsTopScreen(route.kind, route.year)
            Route.RouteReads -> RouteReadsScreen()
            Route.MedalList -> MedalsScreen()
            Route.MyReviews -> MyReviewsScreen()
            Route.YearReview -> YearReviewScreen()
            is Route.ProfileList -> ProfileListScreen(route.status)
        }
    }
}

// MARK: Cargar datos en una pantalla

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** Lo ya cargado en cada pantalla, para que al volver atrás aparezca enseguida (solo en memoria). */
object ScreenMemory {
    private val values = HashMap<String, Any?>()
    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String): T? = values[key] as T?
    fun put(key: String, value: Any?) { if (values.size > 200) values.clear(); values[key] = value }
}

/**
 * Carga algo (por ejemplo una ficha de Comic Vine) al abrir la pantalla. Devuelve el estado y una función
 * para "Probar de nuevo". Lo cargado queda en memoria con `memoryKey` para volver atrás sin esperar.
 */
@Composable
fun <T> rememberLoad(memoryKey: String, block: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember(memoryKey) { mutableIntStateOf(0) }
    val initial: Load<T> = ScreenMemory.get<T>(memoryKey)?.let { Load.Done(it) } ?: Load.Loading
    val state by produceState(initial, memoryKey, attempt, Settings.accountsVersion) {
        if (value is Load.Done && attempt == 0) return@produceState
        value = Load.Loading
        value = try {
            val result = block()
            ScreenMemory.put(memoryKey, result)
            Load.Done(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(CVText.message(e))
        }
    }
    return state to { attempt++ }
}

/** Lo que se abra desde esta pantalla recuerda que viene de acá (null = pantalla principal de una pestaña). */
@Composable
fun BrowsingAs(context: ReadContext?) {
    androidx.compose.runtime.DisposableEffect(context) {
        BrowsingContext.current = context
        onDispose {}
    }
}

/** El desplazamiento de la pantalla principal de una pestaña: tocar otra vez la pestaña la sube hasta arriba. */
@Composable
fun rememberTabScroll(tab: Tab): androidx.compose.foundation.ScrollState {
    val state = androidx.compose.foundation.rememberScrollState()
    val taps = Nav.scrollTopTaps(tab)
    var seen by remember { mutableStateOf(taps) }
    androidx.compose.runtime.LaunchedEffect(taps) {
        if (taps != seen) { seen = taps; state.animateScrollTo(0) }
    }
    return state
}
