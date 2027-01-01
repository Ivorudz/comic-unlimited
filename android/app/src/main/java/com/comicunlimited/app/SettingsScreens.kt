package com.comicunlimited.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Configuración (0.11): pantalla propia, que se abre con el engranaje de arriba en Perfil (como SettingsView.swift).

@Composable
private fun Hint(text: String) {
    Text(text, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    BackBar("Configuración") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
           verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Cuentas")
        SettingsRow(Icons.Filled.Key, "Cuentas", "Comic Vine, Metron y Marvel Comics") { Nav.push(Route.Accounts) }
        if (Community.isLoggedIn || CommonServer.isSet) {
            SettingsRow(Icons.Filled.Group, "Tu cuenta", if (Community.isLoggedIn) "Progreso guardado, contraseña y silenciados" else "Guarda tu progreso y te deja entrar a comunidades") {
                Nav.push(Route.CommunitySettings)
            }
        }

        SectionTitle("Apariencia")
        SettingsRow(Icons.Filled.Palette, "Personalizar", "Color, estilo, letra, portadas y filas de Inicio") { Nav.push(Route.Appearance) }

        SectionTitle("Lector")
        SettingsRow(Icons.Filled.MenuBook, "Opciones del lector", "Dirección, tamaño de página, viñetas y modo nocturno") { Nav.push(Route.ReaderOptions) }
        SettingsRow(Icons.Filled.Tune, "Ajustes por serie", ReadingProfilesRowSubtitle()) { Nav.push(Route.ReadingProfiles) }

        SectionTitle("Rutas")
        if (Settings.marvelEnabled) Card {
            Text("Botón Leer", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
            ChoiceChips(listOf(false, true), Settings.routesReadMarvel, { if (it) "Marvel Comics" else "Mi Biblioteca" }) { Settings.changeRoutesReadMarvel(it) }
            Hint("Con qué se abre cada número en las rutas de Marvel (en las de DC, siempre tu archivo). Mantené apretado Leer para usar la otra opción.")
        }
        SettingsRow(Icons.Filled.Map, "Leídos en las rutas", "Desmarcá un número que no tendría que contar") { Nav.push(Route.RouteReads) }

        SectionTitle("Biblioteca")
        Card {
            SwitchLine("Buscar la ficha de Comic Vine al importar", Settings.autoLink) { Settings.changeAutoLink(it) }
            Hint("Si lo apagás, tus archivos se agregan sin ficha (la podés elegir después).")
            SwitchLine("Mostrar en gris los números que te faltan", Settings.showMissing) { Settings.changeShowMissing(it) }
            Hint("En las carpetas de cada serie y en los arcos.")
        }
        SettingsRow(Icons.Filled.Computer, "Ver en la compu", "Leé tus cómics en el navegador, por tu Wi-Fi") { Nav.push(Route.WebShare) }

        SectionTitle("Buscador y textos")
        Card {
            SwitchLine("Resultados por páginas", Settings.searchPaged) { Settings.changeSearchPaged(it) }
            Hint("Prendido: de a una página, con botones. Apagado: todos seguidos (se cargan más al bajar).")
            TranslationSettings.load()
            SwitchLine("Traducir los textos de Comic Vine", TranslationSettings.enabled) { TranslationSettings.changeEnabled(it) }
            Hint("\"De qué se trata\" se traduce en el teléfono (traductor de Google). La primera vez baja el idioma: unos 30 MB.")
            if (TranslationSettings.enabled) {
                Text("Idioma", color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                ChoiceChips(TranslationSettings.languages, TranslationSettings.languages.firstOrNull { it.first == TranslationSettings.language }
                                ?: TranslationSettings.languages.first(), { it.second }) { TranslationSettings.changeLanguage(it.first) }
            }
        }

        SectionTitle("Metron")
        Card {
            SwitchLine("Mandar a Metron lo que leo", MetronSync.enabled) { MetronSync.changeEnabled(it) }
            Hint("Al terminar un cómic con ficha, se marca como leído en tu colección de Metron, con tus estrellas (necesita tu usuario de Metron).")
        }

        SectionTitle("Espacio")
        SettingsRow(Icons.Filled.Storage, "Espacio en el teléfono", "Cuánto ocupan tus cómics y las copias guardadas") { Nav.push(Route.StorageSpace) }

        SectionTitle("Ayuda")
        AppUpdateRow()
        SettingsRow(Icons.Filled.NetworkCheck, "Revisar conexión", "Prueba si Metron y Comic Vine responden") { Nav.push(Route.Diagnostics) }
        SettingsRow(Icons.Filled.WavingHand, "Ver la bienvenida otra vez", "La guía del principio, para cargar las cuentas") { Settings.setWelcome(false) }
        Text((if (AccountProgress.isOn) "Tus listas, puntajes y lo que leíste se guardan en tu cuenta; los archivos de los cómics y las claves, solo en este teléfono." else "Tus listas, puntajes, estadísticas y cuentas quedan guardados solo en este teléfono.") + " Datos y portadas: Comic Vine y Metron. Las portadas pertenecen a sus editoriales.",
             color = AppColors.ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 14.dp))
        Text("Cómic Unlimited para Android · versión $version", color = AppColors.ink2, style = MaterialTheme.typography.bodySmall,
             modifier = Modifier.padding(bottom = 28.dp))
    }
}

/** Opciones del lector de siempre (las mismas del engranaje del lector, sin las de cada cómic). */
@Composable
fun ReaderOptionsScreen() {
    ReaderPrefs.load()
    ReadingProfiles.load()
    BackBar("Opciones del lector") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
           verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Dirección de lectura")
        Card {
            ChoiceChips(ReadDirection.entries, ReaderPrefs.direction, { it.label }) { ReaderPrefs.changeDirection(it) }
            SwitchLine("Manga de derecha a izquierda", ReadingProfiles.autoManga) { ReadingProfiles.changeAutoManga(it) }
            Hint("Los cómics de editoriales de manga (Viz, Kodansha…) se abren de derecha a izquierda solos. Cada serie puede recordar lo suyo desde el engranaje del lector.")
        }
        SectionTitle("Tamaño de la página")
        Card {
            ChoiceChips(PageFit.entries, ReaderPrefs.fit, { it.label }) { ReaderPrefs.changeFit(it) }
            SwitchLine("Recortar bordes blancos", ReaderPrefs.cropBorders) { ReaderPrefs.changeCropBorders(it) }
            SwitchLine("Dos páginas con el teléfono de costado", ReaderPrefs.twoPages) { ReaderPrefs.changeTwoPages(it) }
        }
        SectionTitle("Al tocar")
        Card {
            SwitchLine("Tocar los bordes pasa de página", ReaderPrefs.tapEdges) { ReaderPrefs.changeTapEdges(it) }
            SwitchLine("Miniaturas abajo", ReaderPrefs.thumbnails) { ReaderPrefs.changeThumbnails(it) }
        }
        SectionTitle("Viñetas")
        Card {
            SwitchLine("Doble toque: zoom a la viñeta", ReaderPrefs.smartZoom) { ReaderPrefs.changeSmartZoom(it) }
            SwitchLine("Viñeta por viñeta (tocá los bordes)", ReaderPrefs.panelMode) { ReaderPrefs.changePanelMode(it) }
            SwitchLine("Mostrar las viñetas encontradas", ReaderPrefs.showPanels) { ReaderPrefs.changeShowPanels(it) }
            Hint("En páginas de un solo dibujo, o si no encuentra los recuadros, funciona como siempre. No anda en vertical ni con dos páginas juntas.")
        }
        SectionTitle("Pantalla")
        Card {
            SwitchLine("Hora y batería", ReaderPrefs.clock) { ReaderPrefs.changeClock(it) }
            SwitchLine("Pantalla siempre encendida", ReaderPrefs.keepScreenOn) { ReaderPrefs.changeKeepScreenOn(it) }
            SwitchLine("Brillo propio del lector", ReaderPrefs.brightnessOn) { ReaderPrefs.setBrightness(it) }
            SwitchLine("Modo nocturno", ReaderPrefs.night) { ReaderPrefs.changeNight(it) }
            if (ReaderPrefs.night) {
                Hint("Calidez")
                OptionSlider(ReaderPrefs.warmth) { ReaderPrefs.changeWarmth(it) }
                Hint("Oscuridad")
                OptionSlider(ReaderPrefs.darkness) { ReaderPrefs.changeDarkness(it) }
            }
            Hint("El brillo también se cambia deslizando arriba o abajo en el rincón de abajo a la izquierda del lector.")
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun OptionSlider(value: Float, onChange: (Float) -> Unit) {
    Slider(value, onChange, colors = SliderDefaults.colors(thumbColor = AppColors.accent, activeTrackColor = AppColors.accent))
}

// MARK: - Espacio

private object StorageFolders {
    val library get() = File(AppFiles.files, "biblioteca")
    val covers get() = File(AppFiles.cache, "portadas")
    val panels get() = File(AppFiles.cache, "vinetas")
    val friendPages get() = File(AppFiles.cache, "paginas-amigos")
    val myPages get() = File(AppFiles.files, "paginas-compartidas")

    fun size(folder: File): Long = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    fun empty(folder: File) { folder.listFiles()?.forEach { it.deleteRecursively() } }

    fun text(bytes: Long): String = when {
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        else -> "%.2f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
    }
}

@Composable
fun StorageScreen() {
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var clearing by remember { mutableStateOf<String?>(null) }
    val sizes by produceState<List<Long>?>(null, version) {
        value = withContext(Dispatchers.IO) {
            listOf(StorageFolders.library, StorageFolders.covers, StorageFolders.panels, StorageFolders.friendPages, StorageFolders.myPages)
                .map { StorageFolders.size(it) }
        }
    }
    fun size(i: Int) = sizes?.getOrNull(i)?.let { StorageFolders.text(it) } ?: "…"

    BackBar("Espacio en el teléfono") { Nav.pop() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
           verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Biblioteca")
        Card {
            SizeLine("Tus cómics (${Library.comics.size})", size(0))
            Hint("Para liberar espacio, borrá cómics desde la Biblioteca (mantené apretado uno → Borrar).")
        }
        SectionTitle("Copias guardadas")
        Card {
            SizeLine("Portadas", size(1))
            TextButton(onClick = { clearing = "portadas" }) { Text("Borrar portadas guardadas", color = Color(0xFFE53935)) }
            SizeLine("Viñetas detectadas", size(2))
            TextButton(onClick = { clearing = "vinetas" }) { Text("Borrar viñetas", color = Color(0xFFE53935)) }
            SizeLine("Páginas de tus amigos", size(3))
            TextButton(onClick = { clearing = "amigos" }) { Text("Borrar páginas de amigos", color = Color(0xFFE53935)) }
            Hint("Son copias para que todo se vea al instante. Se pueden borrar sin perder nada: se vuelven a bajar o a calcular cuando hagan falta.")
        }
        Card {
            SizeLine("Tus páginas compartidas", size(4))
            Hint("Las imágenes de páginas que mandaste en tus comentarios. Se borran al sacar la página del comentario.")
        }
        Spacer(Modifier.size(24.dp))
    }

    clearing?.let { what ->
        AlertDialog(
            onDismissRequest = { clearing = null },
            containerColor = AppColors.card,
            text = {
                Text(when (what) {
                    "portadas" -> "¿Borrar las portadas guardadas? Se vuelven a bajar cuando las veas."
                    "vinetas" -> "¿Borrar las viñetas detectadas? Se vuelven a buscar al leer."
                    else -> "¿Borrar las páginas de tus amigos guardadas? Se vuelven a bajar al abrir sus comentarios."
                }, color = AppColors.ink)
            },
            confirmButton = {
                TextButton(onClick = {
                    clearing = null
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            when (what) {
                                "portadas" -> RemoteImages.clear()
                                "vinetas" -> StorageFolders.empty(StorageFolders.panels)
                                else -> StorageFolders.empty(StorageFolders.friendPages)
                            }
                        }
                        version++
                    }
                }) { Text("Borrar", color = Color(0xFFE53935)) }
            },
            dismissButton = { TextButton(onClick = { clearing = null }) { Text("Cancelar", color = AppColors.ink2) } },
        )
    }
}

@Composable
private fun SizeLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = AppColors.ink, modifier = Modifier.weight(1f))
        Text(value, color = AppColors.ink2)
    }
}

/** Leídos en las rutas (0.12): lo único donde se desmarca un número (en las rutas se marcan solos). */
@Composable
fun RouteReadsScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    val read = GuideProgress.readSet()
    val unmarked = GuideProgress.unmarkedIDs
    val q = query.trim()
    val sections = RouteInfo.all.mapNotNull { info ->
        val route = GuideRoutesStore.route(info.id) ?: return@mapNotNull null
        val seen = HashSet<Int>()
        val rows = route.items.mapNotNull { item ->
            if (item.cvID !in read || !seen.add(item.cvID)) return@mapNotNull null
            val title = "${route.series[item.series].label} #${item.number}"
            if (q.isNotEmpty() && !title.contains(q, ignoreCase = true)) null else item.cvID to title
        }
        if (rows.isEmpty()) null else route.title to rows
    }
    val undone = unmarked.sorted().map { id -> id to (routeIssueTitle(id) ?: "Número $id") }
    Page("Leídos en las rutas") {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                Hint("Los números se marcan solos en las rutas. Si uno no tendría que contar, desmarcalo acá: en tu Biblioteca y en Perfil sigue como Leído. Si lo volvés a terminar o a poner como Leído, vuelve a contar.")
                SearchField(query, "Buscar serie o número", { query = it })
            }
        }
        if (undone.isNotEmpty() && q.isEmpty()) {
            item { SectionTitle("Desmarcados") }
            items(undone, key = { "u${it.first}" }) { (id, title) ->
                RouteReadRow(title, done = false, action = "Volver a marcar") { GuideProgress.remark(id) }
            }
        }
        if (sections.isEmpty()) {
            item { Notice(if (q.isEmpty()) "Todavía no hay números leídos en las rutas." else "Ningún número leído se llama así.") }
        }
        sections.forEach { (title, rows) ->
            item(key = "t$title") { SectionTitle("$title · ${rows.size}") }
            items(rows, key = { "$title-${it.first}" }) { (id, name) ->
                RouteReadRow(name, done = true, action = "Desmarcar") { GuideProgress.unmark(id) }
            }
        }
    }
}

@Composable
private fun RouteReadRow(title: String, done: Boolean, action: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        if (done) Icon(Icons.Filled.CheckCircle, null, tint = AppColors.accent, modifier = Modifier.size(22.dp))
        Text(title, color = if (done) AppColors.ink else AppColors.ink2, modifier = Modifier.weight(1f).padding(start = if (done) 10.dp else 0.dp))
        TextButton(onClick = onClick) { Text(action, color = AppColors.accent, fontWeight = FontWeight.SemiBold) }
    }
}

/** "Iron Man (1998) #84" para un código de Comic Vine (lo busca en las rutas). */
private fun routeIssueTitle(cvID: Int): String? {
    for (info in RouteInfo.all) {
        val route = GuideRoutesStore.route(info.id) ?: continue
        val item = route.items.firstOrNull { it.cvID == cvID } ?: continue
        return "${route.series[item.series].label} #${item.number}"
    }
    return null
}
