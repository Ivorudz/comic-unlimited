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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Forum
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
        // Como en el iPhone: la app va derecha; solo el lector deja girar el teléfono.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        enableEdgeToEdge()
        setContent {
            AppTheme { Root() }
        }
        handleOpen(intent)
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
        Nav.libraryDetail = null
        Nav.selectTab(Tab.BIBLIOTECA)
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
    var tab by rememberSaveable { mutableStateOf(Nav.pendingTab ?: Tab.INICIO) }
    Nav.selectTab = { tab = it }

    if (!Settings.welcomeDone) {
        WelcomeScreen(onFinish = { toLibrary ->
            Settings.setWelcome(true)
            if (toLibrary) tab = Tab.BIBLIOTECA
        })
        return
    }

    Nav.reader?.let { id ->
        ReaderScreen(id, onClose = { Nav.reader = null })
        return
    }

    Scaffold(
        containerColor = AppColors.paper,
        bottomBar = {
            // Mismo tamaño de letra para todas las pestañas (que entren en un renglón con letra grande).
            val screenPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
            val itemPx = (screenPx / Tab.entries.size - with(LocalDensity.current) { 22.dp.toPx() }).toInt()
            val labelStyle = rememberTabLabelStyle(Tab.entries.map { it.label }, MaterialTheme.typography.labelMedium, itemPx)
            NavigationBar(containerColor = AppColors.card) {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(item.icon, contentDescription = null) },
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
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.INICIO -> HomeScreen()
                Tab.BIBLIOTECA -> LibraryScreen()
                Tab.RUTAS -> ComingSoon("Rutas", 4, "Las rutas de lectura (Avengers, X-Men, Spider-Man, Batman, Liga de la Justicia y Todo Marvel) con puntos y medallas.")
                Tab.COMUNIDAD -> ComingSoon("Comunidad", 5, "Comentarios y puntajes con tus amigos, y Próximos (lo que sale cada semana).")
                Tab.PERFIL -> ProfileScreen()
            }
        }
    }
}

/** Inicio: Seguir leyendo (tus archivos) y lo que viene en las próximas etapas. */
@Composable
private fun HomeScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
        BigTitle("Inicio", Modifier.padding(horizontal = 18.dp))
        val recent = Library.continueReading
        if (recent.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Seguir leyendo") }
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(recent, key = { it.id }) { comic -> ContinueCard(comic) }
            }
        } else if (Library.comics.isEmpty()) {
            Box(Modifier.padding(horizontal = 18.dp)) { SectionTitle("Seguir leyendo") }
            Card(Modifier.padding(horizontal = 18.dp)) {
                Text("Cuando empieces a leer uno de tus cómics, va a aparecer acá.", color = AppColors.ink2)
                SecondaryButton("Ir a la Biblioteca") { Nav.selectTab(Tab.BIBLIOTECA) }
            }
        }
        Column(Modifier.padding(horizontal = 18.dp)) {
            SectionTitle("Qué viene en Android")
            Card {
                Stage(1, "Base: pestañas, colores, cuentas y bienvenida", done = true)
                Stage(2, "Biblioteca y lector de tus archivos", done = true)
                Stage(3, "Fichas de Comic Vine, buscador, autores, Próximos y Descubrir")
                Stage(4, "Rutas, Mis listas y órdenes de lectura")
                Stage(5, "Comunidad, Ver en la compu y Marvel Comics")
            }
        }
    }
}

/** Tarjeta de "Seguir leyendo": tocar abre el lector; mantener apretado, el menú. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueCard(comic: LocalComic) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.width(Settings.coverSize.cardWidth.dp)
                   .combinedClickable(onClick = { Nav.read(comic) }, onLongClick = { menu = true })) {
            LocalCover(comic, Modifier.fillMaxWidth())
            Text(comic.displayTitle, color = AppColors.ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                 maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(comic.progressText(), color = AppColors.ink2, style = MaterialTheme.typography.labelSmall, maxLines = 2)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Seguir leyendo") }, onClick = { menu = false; Nav.read(comic) })
            DropdownMenuItem(text = { Text("Ver el cómic") }, onClick = { menu = false; Nav.showDetail(comic) })
            DropdownMenuItem(text = { Text("Quitar de Seguir leyendo") }, onClick = { menu = false; Library.hideFromRecent(comic.id) })
        }
    }
}

@Composable
private fun Stage(number: Int, text: String, done: Boolean = false) {
    Text(
        (if (done) "✓ " else "$number. ") + text,
        color = if (done) AppColors.accent else AppColors.ink,
        style = MaterialTheme.typography.bodyMedium,
    )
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
