package com.comicunlimited.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

// Órdenes de lectura (como ReadingOrders.swift en el iPhone): listas .cbl de la colección pública
// github.com/DieselTech/CBL-ReadingLists (órdenes de CBRO, CMRO, League of Comic Geeks…, con el código de
// Comic Vine de cada número) o listas de lectura de Metron. Solo se bajan los nombres de las listas
// (índice, una vez por semana) y la lista elegida; no se leen páginas web.

// MARK: - Listas de lectura de Metron

object MetronLists {
    data class ReadingList(val id: Int, val name: String, val slug: String?, val user: String?, val source: String?)
    data class ListItem(val order: Int?, val cvID: Int?, val series: String?, val yearBegan: Int?, val number: String?, val coverDate: String?)

    /** Listas públicas con ese nombre (como mucho 2 páginas, para cuidar el límite de Metron). */
    suspend fun search(name: String): List<ReadingList> {
        val all = ArrayList<ReadingList>()
        var page = Metron.get("reading_list/", mapOf("name" to name))
        var pages = 1
        while (true) {
            all += page.objects("results").mapNotNull { o ->
                val id = o.int("id") ?: return@mapNotNull null
                ReadingList(id, o.str("name") ?: "Lista", o.str("slug"), o.optJSONObject("user")?.str("username"), o.str("attribution_source"))
            }
            val next = page.str("next") ?: break
            if (pages >= 2) break
            page = Metron.get(next)
            pages++
        }
        return all
    }

    private fun item(o: JSONObject): ListItem {
        val issue = o.optJSONObject("issue")
        val series = issue?.optJSONObject("series")
        return ListItem(o.int("order"), issue?.int("cv_id"), series?.str("name"), series?.int("year_began"), issue?.str("number"), issue?.str("cover_date"))
    }

    /** Una página de números de una lista: (cuántos hay en total, los de esa página). */
    suspend fun itemsPage(listID: Int, page: Int): Pair<Int, List<ListItem>> {
        val o = Metron.get("reading_list/$listID/items/", mapOf("page" to page.toString()))
        val results = o.objects("results").map(::item)
        return (o.int("count") ?: results.size) to results
    }

    /** Todos los números de una lista, en orden (como mucho 15 páginas). */
    suspend fun items(listID: Int): List<ListItem> {
        val all = ArrayList<ListItem>()
        var page = Metron.get("reading_list/$listID/items/")
        var pages = 1
        while (true) {
            all += page.objects("results").map(::item)
            val next = page.str("next") ?: break
            if (pages >= 15) break
            page = Metron.get(next)
            pages++
        }
        return sortedByOrder(all)
    }

    fun sortedByOrder(list: List<ListItem>) =
        list.withIndex().sortedBy { it.value.order ?: it.index }.map { it.value }
}

object ReadingSource {
    fun name(code: String?) = when (code?.uppercase()) {
        "CBRO" -> "Comic Book Reading Orders"
        "CMRO" -> "Complete Marvel Reading Orders"
        "CBH" -> "Comic Book Herald"
        "CBT" -> "Comic Book Treasury"
        "MG" -> "Marvel Guides"
        "HTLC" -> "How To Love Comics"
        "LOCG" -> "League of Comic Geeks"
        "OTHER" -> "Otra fuente"
        "OFFICIAL" -> "Marvel (oficial)"
        "COMMUNITY" -> "Comunidad"
        else -> null
    }
}

// MARK: - Guardado en el teléfono

data class SavedReadingOrder(
    val listID: Long, val name: String, val slug: String?, val source: String?, val items: List<Item>,
    /** "metron" o "cbl". */
    val origin: String?,
) {
    data class Item(val cvID: Int?, val series: String, val number: String?, val coverDate: String?)

    fun toJson() = JSONObject().apply {
        put("listID", listID); put("name", name); slug?.let { put("slug", it) }; source?.let { put("source", it) }
        origin?.let { put("origin", it) }
        put("items", JSONArray(items.map { i ->
            JSONObject().apply { i.cvID?.let { put("cvID", it) }; put("series", i.series); i.number?.let { put("number", it) }; i.coverDate?.let { put("coverDate", it) } }
        }))
    }

    companion object {
        fun fromJson(o: JSONObject) = SavedReadingOrder(
            o.optLong("listID"), o.optString("name"), o.str("slug"), o.str("source"),
            o.optJSONArray("items")?.objectList()?.map { Item(it.int("cvID"), it.optString("series", "Serie"), it.str("number"), it.str("coverDate")) } ?: emptyList(),
            o.str("origin"),
        )
    }
}

/** Lista elegida para cada arco (por el código del arco) y los arcos que se ven por fecha (`files/ordenes-lectura.json`). */
object ReadingOrderStore {
    val orders = mutableStateMapOf<Int, SavedReadingOrder>()
    val byDate = mutableStateMapOf<Int, Boolean>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "ordenes-lectura.json")

    fun load() {
        if (loaded) return
        loaded = true
        val o = AppFiles.readJson(file) ?: return
        o.optJSONObject("orders")?.let { m -> m.keys().forEach { k -> k.toIntOrNull()?.let { id -> runCatching { orders[id] = SavedReadingOrder.fromJson(m.getJSONObject(k)) } } } }
        o.optJSONArray("byDate")?.let { a -> for (i in 0 until a.length()) byDate[a.getInt(i)] = true }
    }

    fun order(arcID: Int): SavedReadingOrder? { load(); return orders[arcID] }
    /** ¿Se ve en orden de lectura? (si tiene lista y no elegiste "Por fecha"). */
    fun usesOrder(arcID: Int) = order(arcID) != null && byDate[arcID] != true

    fun save(order: SavedReadingOrder, arcID: Int) { load(); orders[arcID] = order; byDate.remove(arcID); persist() }
    fun useReadingOrder(on: Boolean, arcID: Int) { load(); if (on) byDate.remove(arcID) else byDate[arcID] = true; persist() }

    private fun persist() {
        AppFiles.writeJson(file, JSONObject().apply {
            put("orders", JSONObject().apply { orders.forEach { (id, o) -> put(id.toString(), o.toJson()) } })
            put("byDate", JSONArray(byDate.keys.toList()))
        })
    }
}

/** Los números de cada arco por fecha (se guardan al abrir el arco, para "Siguiente número"; `files/arcos.json`). */
object ArcIssues {
    private val arcs = HashMap<Int, List<Int>>()
    private var loaded = false
    private val file get() = File(AppFiles.files, "arcos.json")

    private fun load() {
        if (loaded) return
        loaded = true
        AppFiles.readJson(file)?.let { o ->
            o.keys().forEach { k -> k.toIntOrNull()?.let { id -> o.optJSONArray(k)?.let { a -> arcs[id] = (0 until a.length()).map(a::getInt) } } }
        }
    }

    fun issues(arcID: Int): List<Int>? { load(); return arcs[arcID] }

    fun remember(arcID: Int, ids: List<Int>) {
        load()
        if (arcs[arcID] == ids) return
        arcs[arcID] = ids
        AppFiles.writeJson(file, JSONObject().apply { arcs.forEach { (id, list) -> put(id.toString(), JSONArray(list)) } })
    }
}

// MARK: - Colección pública de listas .cbl

data class CBLEntry(val path: String) {
    val title get() = path.substringAfterLast('/').removeSuffix(".cbl").removeSuffix(".CBL")
    val folder get() = path.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() }.joinToString(" › ")
    val source: String?
        get() {
            val text = path.uppercase()
            return when {
                "CBRO" in text -> "CBRO"
                "CMRO" in text -> "CMRO"
                "LOCG" in text -> "LOCG"
                "(MG)" in text || "MARVEL GUIDES" in text -> "MG"
                "CBH" in text -> "CBH"
                "CBT" in text -> "CBT"
                "HTLC" in text -> "HTLC"
                "/OFFICIAL/" in text -> "OFFICIAL"
                "COMMUNITY" in text || "REDDIT" in text -> "COMMUNITY"
                else -> null
            }
        }
}

class CBLException(message: String) : Exception(message)

object CBLCatalog {
    private val indexFile get() = File(AppFiles.files, "listas-cbl.json")

    private fun failure(code: Int) = CBLException(
        if (code == 403 || code == 429) "GitHub limitó las consultas por un rato. Probá de nuevo en unos minutos."
        else "GitHub respondió con un error (código $code).")

    private suspend fun get(url: String, accept: String): String = withContext(Dispatchers.IO) {
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000; readTimeout = 60_000
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "ComicUnlimited (app personal, uso no comercial)")
            }
        } catch (e: Exception) { throw CBLException("No se pudo conectar. (${e.message})") }
        try {
            val code = try { connection.responseCode } catch (e: Exception) { throw CBLException("No se pudo conectar. (${e.message})") }
            if (code != 200) throw failure(code)
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    /** Nombres de todas las listas (se guardan y se renuevan una vez por semana). */
    suspend fun paths(): List<String> {
        val cached = withContext(Dispatchers.IO) { AppFiles.readJson(indexFile) }
        val cachedPaths = cached?.optJSONArray("paths")?.let { a -> (0 until a.length()).map(a::getString) }
        if (cached != null && cachedPaths != null && System.currentTimeMillis() - cached.optLong("fetched") < 7L * 24 * 3600 * 1000) return cachedPaths
        return try {
            val body = get(Api.cblTree, "application/vnd.github+json")
            val paths = JSONObject(body).getJSONArray("tree").objectList()
                .filter { it.optString("type") == "blob" && it.optString("path").lowercase().endsWith(".cbl") }
                .map { it.getString("path") }
            withContext(Dispatchers.IO) { AppFiles.writeJson(indexFile, JSONObject().put("fetched", System.currentTimeMillis()).put("paths", JSONArray(paths))) }
            paths
        } catch (e: Exception) {
            // Sin conexión o con GitHub limitado: el índice viejo, si hay.
            cachedPaths ?: throw e
        }
    }

    private fun clean(s: String): String {
        val plain = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        return plain.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Listas cuyo nombre tiene todas las palabras buscadas. Primero las de CBRO y CMRO. */
    fun search(query: String, paths: List<String>): List<CBLEntry> {
        val words = clean(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val priority = listOf("CBRO", "CMRO", "LOCG", "CBH", "MG", "OFFICIAL", "CBT", "HTLC", "COMMUNITY")
        fun p(e: CBLEntry) = priority.indexOf(e.source ?: "").let { if (it < 0) priority.size else it }
        return paths.asSequence().map(::CBLEntry)
            .filter { entry ->
                val name = " " + clean(entry.title) + " "
                // Palabras cortas ("of", "m") enteras; las largas pueden ser el comienzo de una palabra.
                words.all { if (it.length <= 2) name.contains(" $it ") else name.contains(" $it") }
            }
            .sortedWith(compareBy({ p(it) }, { it.title.length }))
            .take(40).toList()
    }

    suspend fun download(entry: CBLEntry): SavedReadingOrder {
        val encoded = entry.path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return download(Api.cblRaw + encoded, entry.title, entry.source, entry.path)
    }

    /** Desde un link (acepta el link normal de GitHub). */
    suspend fun download(link: String): SavedReadingOrder {
        var text = link.trim()
        if ("github.com/" in text && "/blob/" in text) {
            text = text.replace("://github.com/", "://raw.githubusercontent.com/").replace("/blob/", "/")
        }
        if (!text.lowercase().startsWith("https://")) throw CBLException("Ese link no parece una lista de lectura .cbl.")
        val name = runCatching { URLDecoder.decode(text.substringBefore('?').substringAfterLast('/'), "UTF-8") }.getOrDefault("Lista")
            .substringBeforeLast('.')
        return download(text, name.ifBlank { "Lista" }, CBLEntry(name).source, text)
    }

    private suspend fun download(url: String, fallbackName: String, source: String?, id: String): SavedReadingOrder {
        val parsed = CBLParser.parse(get(url, "*/*"))
        if (parsed.second.isEmpty()) throw CBLException("Ese archivo no parece una lista de lectura .cbl.")
        return SavedReadingOrder(stableID(id), parsed.first ?: fallbackName, null, source, parsed.second, "cbl")
    }

    fun fromFile(text: String, fallbackName: String): SavedReadingOrder {
        val parsed = CBLParser.parse(text)
        if (parsed.second.isEmpty()) throw CBLException("Ese archivo no parece una lista de lectura .cbl.")
        return SavedReadingOrder(0, parsed.first ?: fallbackName, null, null, parsed.second, "cbl")
    }

    /** Un número fijo para cada lista (el mismo cada vez). */
    private fun stableID(text: String): Long {
        var hash = 5381L
        text.toByteArray().forEach { hash = hash * 33 + (it.toInt() and 0xFF) }
        return hash and 0x7FFF_FFFF_FFFFL
    }
}

/** Lee un archivo .cbl: <ReadingList><Name>…</Name><Books><Book Series="" Number="" Year=""><Database Name="cv" Issue="123"/></Book>… */
object CBLParser {
    fun parse(text: String): Pair<String?, List<SavedReadingOrder.Item>> {
        var name: String? = null
        val items = ArrayList<SavedReadingOrder.Item>()
        runCatching {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(text.trimStart('\uFEFF')))
            var book: Triple<String, String?, String?>? = null
            var cv: Int? = null
            val buffer = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        buffer.clear()
                        when (parser.name) {
                            "Book" -> {
                                book = Triple(parser.getAttributeValue(null, "Series") ?: "Serie", parser.getAttributeValue(null, "Number"),
                                              parser.getAttributeValue(null, "Year"))
                                cv = null
                            }
                            "Database" -> if (parser.getAttributeValue(null, "Name")?.lowercase() == "cv") {
                                parser.getAttributeValue(null, "Issue")?.toIntOrNull()?.let { cv = it }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> buffer.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "Name" -> if (name == null && book == null) buffer.toString().trim().takeIf { it.isNotEmpty() }?.let { name = it }
                        "Book" -> {
                            book?.let { items += SavedReadingOrder.Item(cv, it.first, it.second, it.third) }
                            book = null
                        }
                    }
                }
                event = parser.next()
            }
        }
        return name to items
    }
}

// MARK: - Elegir el orden de lectura de un arco

@Composable
fun ReadingOrderPickerScreen(arcID: Int, arcName: String) {
    var query by rememberSaveable { mutableStateOf(arcName) }
    var cbl by remember { mutableStateOf<List<CBLEntry>?>(null) }
    var cblError by remember { mutableStateOf<String?>(null) }
    var metron by remember { mutableStateOf<List<MetronLists.ReadingList>?>(null) }
    var metronError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var link by rememberSaveable { mutableStateOf("") }
    var searchToken by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(searchToken) {
        val q = query.trim()
        if (q.isEmpty()) return@LaunchedEffect
        loading = true; errorText = null; cblError = null; metronError = null
        try { cbl = CBLCatalog.search(q, CBLCatalog.paths()) } catch (e: Exception) { cbl = emptyList(); cblError = CVText.message(e) }
        loading = false
        // Metron va aparte (puede tardar o estar caído).
        if (Settings.hasMetron) {
            try { metron = MetronLists.search(q) } catch (e: Exception) { metron = emptyList(); metronError = CVText.message(e) }
        }
    }

    fun choose(id: String, load: suspend () -> SavedReadingOrder) {
        if (saving != null) return
        saving = id; errorText = null
        scope.launch {
            try {
                val order = load()
                if (order.items.isEmpty()) errorText = "Esa lista está vacía. Probá con otra."
                else { ReadingOrderStore.save(order, arcID); Nav.pop() }
            } catch (e: Exception) {
                errorText = CVText.message(e)
            }
            saving = null
        }
    }

    @Composable
    fun PickRow(id: String, title: String, detail: String, load: suspend () -> SavedReadingOrder) {
        Surface(color = AppColors.card, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clickable(enabled = saving == null) { choose(id, load) }) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = AppColors.ink, fontWeight = FontWeight.SemiBold)
                    if (detail.isNotBlank()) Text(detail, color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
                }
                if (saving == id) CircularProgressIndicator(Modifier.size(20.dp), color = AppColors.accent, strokeWidth = 2.dp)
            }
        }
    }

    Page("Orden de lectura") {
        item {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchField(query, "Nombre del arco o evento", { query = it }, onSearch = { searchToken++ })
                Text("Busca órdenes de lectura armados por sitios como Comic Book Reading Orders (CBRO), Complete Marvel Reading Orders (CMRO) y League of Comic Geeks.",
                     color = AppColors.ink2, style = MaterialTheme.typography.bodySmall)
            }
        }
        errorText?.let { t -> item { Text(t, color = AppColors.accent, modifier = Modifier.padding(top = 10.dp)) } }
        if (loading) item { LoadingRow("Buscando listas…") } else {
            item { SectionTitle("Listas de lectura") }
            cblError?.let { t -> item { Text(t, color = AppColors.ink2) } }
            if (cblError == null && cbl?.isEmpty() == true) item {
                Text("No encontré listas con ese nombre. Probá con menos palabras (por ejemplo, solo \"Disassembled\").", color = AppColors.ink2)
            }
            items(cbl.orEmpty(), key = { "cbl-" + it.path }) { entry ->
                PickRow(entry.path, entry.title, CVText.join(ReadingSource.name(entry.source), entry.folder)) { CBLCatalog.download(entry) }
            }
            if (Settings.hasMetron) {
                item { SectionTitle("Metron") }
                metronError?.let { t -> item { Text(t, color = AppColors.ink2) } }
                if (metronError == null && metron?.isEmpty() == true) item { Text("Sin listas con ese nombre en Metron.", color = AppColors.ink2) }
                items(metron.orEmpty(), key = { "metron-${it.id}" }) { list ->
                    PickRow("metron-${list.id}", list.name, CVText.join(ReadingSource.name(list.source), list.user?.let { "por $it" })) {
                        val items = MetronLists.items(list.id)
                        SavedReadingOrder(list.id.toLong(), list.name, list.slug, list.source,
                                          items.map { SavedReadingOrder.Item(it.cvID, it.series ?: "Serie", it.number, it.coverDate) }, "metron")
                    }
                }
            }
        }
        item { SectionTitle("¿Tenés el link de una lista .cbl?") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(link, { link = it }, singleLine = true, placeholder = { Text("https://…/lista.cbl") },
                                  shape = RoundedCornerShape(14.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                SecondaryButton("Usar este link") { if (link.isNotBlank()) { val t = link; choose("link") { CBLCatalog.download(t) } } }
            }
        }
    }
}

/** Botón de la ficha de un arco: elegir lista, o cambiar entre "Orden de lectura" y "Por fecha". */
@Composable
fun ReadingOrderControls(arcID: Int, arcName: String) {
    val saved = ReadingOrderStore.order(arcID)
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (saved == null) {
            SecondaryButton("Orden de lectura (buscar listas)", Icons.AutoMirrored.Filled.FormatListBulleted) {
                Nav.push(Route.ReadingOrderPicker(arcID, arcName))
            }
        } else {
            ChoiceChips(listOf(true, false), ReadingOrderStore.usesOrder(arcID), { if (it) "Orden de lectura" else "Por fecha" }) {
                ReadingOrderStore.useReadingOrder(it, arcID)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(CVText.join(saved.name, ReadingSource.name(saved.source)), color = AppColors.ink2,
                     style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                AccentLink("Cambiar lista") { Nav.push(Route.ReadingOrderPicker(arcID, arcName)) }
            }
        }
    }
}
