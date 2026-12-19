package com.comicunlimited.app

import android.os.Bundle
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            AppTheme { Root() }
        }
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
    var tab by rememberSaveable { mutableStateOf(Tab.INICIO) }

    if (!Settings.welcomeDone) {
        WelcomeScreen(onFinish = { toLibrary ->
            Settings.setWelcome(true)
            if (toLibrary) tab = Tab.BIBLIOTECA
        })
        return
    }

    Scaffold(
        containerColor = AppColors.paper,
        bottomBar = {
            NavigationBar(containerColor = AppColors.card) {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(item.label) },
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
                Tab.BIBLIOTECA -> ComingSoon("Biblioteca", 2, "Importar tus archivos (.cbz, .cbr, .cb7, PDF) y leerlos con zoom a la viñeta.")
                Tab.RUTAS -> ComingSoon("Rutas", 4, "Las rutas de lectura (Avengers, X-Men, Spider-Man, Batman, Liga de la Justicia y Todo Marvel) con puntos y medallas.")
                Tab.COMUNIDAD -> ComingSoon("Comunidad", 5, "Comentarios y puntajes con tus amigos, y Próximos (lo que sale cada semana).")
                Tab.PERFIL -> ProfileScreen()
            }
        }
    }
}

/** Inicio, por ahora: qué hay en esta versión y qué viene. */
@Composable
private fun HomeScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp)) {
        BigTitle("Inicio")
        SectionTitle("La versión de Android")
        Card {
            Text("Esta es la primera etapa: la bienvenida, las cuentas (Comic Vine, Metron, Marvel) y Personalizar (color y modo claro u oscuro). Lo demás va llegando por etapas.",
                 color = AppColors.ink)
        }
        SectionTitle("Qué viene")
        Card {
            Stage(1, "Base: pestañas, colores, cuentas y bienvenida", done = true)
            Stage(2, "Biblioteca y lector de tus archivos")
            Stage(3, "Fichas de Comic Vine, buscador, autores, Próximos y Descubrir")
            Stage(4, "Rutas, Mis listas y órdenes de lectura")
            Stage(5, "Comunidad, Ver en la compu y Marvel Comics")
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
