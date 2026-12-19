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
    data object Appearance : Route
}

/** Hacia dónde ir: pestaña elegida, pantallas abiertas en cada pestaña, lector e importación. */
object Nav {
    var tab by mutableStateOf(Tab.INICIO)
    private val stacks = mutableStateMapOf<Tab, List<Route>>()
    var reader by mutableStateOf<String?>(null)

    fun stack(tab: Tab = this.tab) = stacks[tab].orEmpty()

    fun push(route: Route) { stacks[tab] = stack() + route }
    fun pop() { stacks[tab] = stack().dropLast(1) }
    fun popToRoot(tab: Tab = this.tab) { stacks[tab] = emptyList() }

    fun selectTab(t: Tab) {
        if (t == tab) popToRoot(t) else tab = t
    }

    fun read(comic: LocalComic) {
        Library.opened(comic.id)
        reader = comic.id
    }

    /** Tocar un cómic tuyo abre su ficha de Comic Vine si la tiene; si no, la ficha simple. */
    fun showDetail(comic: LocalComic) {
        val cv = comic.cvIssueID
        push(if (cv != null) Route.Issue(cv, comic.displayTitle) else Route.LocalDetail(comic.id))
    }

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
            Route.Accounts -> { BackBar("Cuentas") { Nav.pop() }; AccountsScreen() }
            Route.Appearance -> { BackBar("Personalizar") { Nav.pop() }; AppearanceScreen() }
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
