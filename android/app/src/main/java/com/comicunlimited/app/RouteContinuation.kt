package com.comicunlimited.app

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Lo que sigue en cada ruta después de CBRO (como RouteContinuation.swift en el iPhone).
// CBRO cobra por el orden de lo más nuevo, así que se busca una lista de lectura de Metron que empiece
// donde termina la ruta. Una vez por semana (o si cambia la ruta), con 3,5 s entre consultas.
// Se guarda en files/rutas-metron.json (solo códigos, nombres y números).

object RouteContinuation {
    data class Item(val cvID: Int, val series: String, val year: Int, val number: String, val kind: Int)
    data class Entry(val checked: Long, val baseLast: Int, val listID: Int?, val listName: String?, val source: String?, val items: List<Item>)

    val saved = mutableStateMapOf<String, Entry>()
    private var running = false
    private var loaded = false

    private val searchNames = mapOf("avengers" to "Avengers", "xmen" to "X-Men", "spiderman" to "Spider-Man",
                                    "batman" to "Batman", "justiceleague" to "Justice League")
    private const val WEEK = 7L * 24 * 3600 * 1000
    private const val NEAR_END = 200
    private const val MAX_ITEMS = 600
    private val file get() = File(AppFiles.files, "rutas-metron.json")

    fun load() {
        if (loaded) return
        loaded = true
        val o = AppFiles.readJson(file) ?: return
        o.keys().forEach { key ->
            runCatching {
                val e = o.getJSONObject(key)
                saved[key] = Entry(
                    e.getLong("checked"), e.getInt("baseLast"), e.int("listID"), e.str("listName"), e.str("source"),
                    e.optJSONArray("items")?.objectList()?.map {
                        Item(it.getInt("cvID"), it.getString("series"), it.optInt("year"), it.optString("number"), it.optInt("kind"))
                    } ?: emptyList(),
                )
            }
        }
    }

    private fun save() {
        val o = JSONObject()
        saved.forEach { (key, e) ->
            o.put(key, JSONObject().apply {
                put("checked", e.checked); put("baseLast", e.baseLast)
                e.listID?.let { put("listID", it) }; e.listName?.let { put("listName", it) }; e.source?.let { put("source", it) }
                put("items", JSONArray(e.items.map { JSONObject().put("cvID", it.cvID).put("series", it.series).put("year", it.year).put("number", it.number).put("kind", it.kind) }))
            })
        }
        AppFiles.writeJson(file, o)
    }

    /** Al abrir Rutas: busca si hace falta (sin atarse a la pantalla). */
    fun start() {
        load()
        if (running || !Settings.hasMetron) return
        AppFiles.scope.launch {
            val due = withContext(Dispatchers.IO) {
                RouteInfo.all.any { info ->
                    if (info.id !in searchNames) return@any false
                    val last = GuideRoutesStore.baseRoute(info.id)?.items?.lastOrNull()?.cvID ?: return@any false
                    val entry = saved[info.id] ?: return@any true
                    entry.baseLast != last || System.currentTimeMillis() - entry.checked > WEEK
                }
            }
            if (!due || running) return@launch
            running = true
            try { refresh() } finally { running = false }
        }
    }

    private suspend fun refresh() {
        for (info in RouteInfo.all) {
            val name = searchNames[info.id] ?: continue
            val base = withContext(Dispatchers.IO) { GuideRoutesStore.baseRoute(info.id) } ?: continue
            val last = base.items.lastOrNull()?.cvID ?: continue
            val entry = saved[info.id]
            if (entry != null && entry.baseLast == last && System.currentTimeMillis() - entry.checked < WEEK) continue
            try {
                saved[info.id] = search(name, base)
                save()
            } catch (e: MetronException) {
                if (e.badLogin || e.tooMany) return
            } catch (e: Exception) {
                return
            }
        }
    }

    private suspend fun search(name: String, base: RouteData): Entry {
        val position = HashMap<Int, Int>()
        base.items.forEachIndexed { index, item -> position[item.cvID] = index }
        val nearEnd = maxOf(0, base.items.size - NEAR_END)
        val mainNames = base.items.filter { it.kind == 1 }.map { clean(base.series[it.series].name) }.toSet()
        val lists = MetronLists.search(name)
        pause()
        var best: Pair<MetronLists.ReadingList, List<Item>>? = null
        for (list in rank(lists).take(3)) {
            val tail = tailAfterEnd(list.id, position, nearEnd) ?: continue
            val seen = HashSet<Int>()
            val items = ArrayList<Item>()
            for (entry in tail) {
                val cv = entry.cvID ?: continue
                if (cv in position || !seen.add(cv)) continue
                val series = entry.series ?: "Sin nombre"
                items += Item(cv, series, entry.yearBegan ?: 0, entry.number ?: "", if (clean(series) in mainNames) 1 else 0)
                if (items.size >= MAX_ITEMS) break
            }
            if (items.size > (best?.second?.size ?: 0)) best = list to items
        }
        return Entry(System.currentTimeMillis(), base.items.lastOrNull()?.cvID ?: 0, best?.first?.id, best?.first?.name,
                     best?.first?.source, best?.second ?: emptyList())
    }

    private suspend fun tailAfterEnd(listID: Int, position: Map<Int, Int>, nearEnd: Int): List<MetronLists.ListItem>? {
        val first = MetronLists.itemsPage(listID, 1)
        pause()
        val size = maxOf(first.second.size, 1)
        val total = maxOf(first.first, first.second.size)
        val lastPage = maxOf(1, (total + size - 1) / size)
        val pages = hashMapOf(1 to first.second)
        var page = lastPage
        while (page >= 1 && lastPage - page < 4) {
            if (page !in pages) {
                pages[page] = MetronLists.itemsPage(listID, page).second
                pause()
            }
            val tail = (page..lastPage).flatMap { MetronLists.sortedByOrder(pages[it].orEmpty()) }
            val anchor = tail.indexOfLast { (it.cvID?.let(position::get) ?: -1) >= nearEnd }
            if (anchor >= 0) return tail.drop(anchor + 1)
            if (tail.any { it.cvID?.let(position::get) != null }) return null
            page--
        }
        return null
    }

    private suspend fun pause() = delay(3500)

    private fun rank(lists: List<MetronLists.ReadingList>): List<MetronLists.ReadingList> {
        val priority = listOf("CBRO", "CMRO", "MG", "CBH", "LOCG", "OFFICIAL", "CBT", "HTLC", "COMMUNITY")
        fun p(l: MetronLists.ReadingList) = priority.indexOf((l.source ?: "").uppercase()).let { if (it < 0) priority.size else it }
        return lists.sortedWith(compareBy({ p(it) }, { it.name.contains(":") }, { it.name.length }))
    }

    private fun clean(name: String): String {
        var s = name.lowercase().trim()
        if (s.startsWith("the ")) s = s.drop(4)
        return s
    }

    fun merge(base: RouteData, extra: Entry): RouteData {
        val series = base.series.toMutableList()
        val seriesIndex = HashMap<String, Int>()
        series.forEachIndexed { i, s -> seriesIndex["${clean(s.name)}|${s.volume}"] = i }
        val known = base.items.map { it.cvID }.toHashSet()
        val items = base.items.toMutableList()
        for (item in extra.items) {
            if (item.cvID in known) continue
            val key = "${clean(item.series)}|${item.year}"
            val index = seriesIndex[key] ?: run {
                series += RouteSeries(item.series, item.year)
                (series.size - 1).also { seriesIndex[key] = it }
            }
            items += RouteItem(item.cvID, index, item.number, item.kind)
        }
        if (items.size <= base.items.size) return base
        val listName = extra.listName?.let { " (\"$it\")" } ?: ""
        return RouteData(base.id, base.title, base.source + "; lo más nuevo: lista de Metron$listName", series, items,
                         base.stages + RouteEra("Lo más nuevo", "Orden de Metron", base.items.size), base.marks)
    }
}
