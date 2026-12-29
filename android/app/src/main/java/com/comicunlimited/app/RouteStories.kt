package com.comicunlimited.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Flag
import androidx.compose.ui.graphics.vector.ImageVector
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// Las historias de las rutas y qué papel cumple cada número (como RouteStories.swift en el iPhone).
// assets/historias.json es copia de ComicUnlimited/Guides/historias.json (se arma con tools/rutas/ajustar_historias.py).

enum class StoryRole(val raw: String, val label: String, val color: Color, val meaning: String) {
    PRELUDE("prelude", "Prelude", Color(0xFF2A63C4),
        "Lo que prepara la historia. Se lee antes."),
    CORE("core", "Core", Color(0xFFC24E00),
        "La historia principal. Sin esto no se entiende."),
    ESSENTIAL("essential", "Tie-in esencial", Color(0xFFC62828),
        "Un número de otra serie donde pasa algo que la historia principal necesita."),
    COMPLEMENTARY("complementary", "Tie-in complementario", Color(0xFF0A7D4F),
        "Un número de otra serie que suma otro punto de vista. Sin él se entiende igual."),
    REDSKIES("redskies", "Red skies", Color(0xFF9B3B3B),
        "Lleva el cartel de la historia, pero casi no se conecta. El nombre viene de un evento de los 80 en el que muchos cruces solo mostraban el cielo rojo."),
    EPILOGUE("epilogue", "Epilogue", Color(0xFF8E24AA),
        "El cierre y las consecuencias. Se lee después.")
}

enum class StoryKind(val raw: String, val label: String, val icon: ImageVector, val meaning: String) {
    ARC("arc", "Arco", Icons.AutoMirrored.Filled.MenuBook, "Un arco es una historia de varios números dentro de una misma serie."),
    CROSSOVER("crossover", "Crossover", Icons.AutoMirrored.Filled.CallSplit, "Un crossover es una historia que salta de una serie a otra."),
    EVENT("event", "Evento", Icons.Filled.Bolt, "Un evento es una historia grande, con miniserie propia, que afecta a otras series."),
    BANNER("banner", "Etapa", Icons.Filled.Flag, "Una etapa es un cartel que muestra cómo quedó el mundo después de un evento.")
}

class StoryGroup(val role: StoryRole, val ids: List<Int>, val why: String, val whenToRead: String, val found: List<Int>, val note: String?)

class RouteStory(val id: String, val title: String, val kind: StoryKind, val year: String, val about: String,
                 val lists: List<String>, val groups: List<StoryGroup>)

/** El lugar de un número en su historia. */
class StoryPlace(val story: RouteStory, val group: StoryGroup) {
    val role get() = group.role
    /** Los números seguidos de una serie con el mismo papel van en la misma parada. */
    val key = "${story.id}|${group.role.raw}"

    /** En cuántas de las listas comparadas figura. */
    val listsText: String? get() {
        val low = group.found.firstOrNull() ?: return null
        val high = group.found.last()
        if (story.lists.isEmpty()) return null
        if (high == 0) return "No figura en las listas de esta historia. Lo sumamos nosotros porque ayuda a entenderla."
        val count = if (low == high) "$high" else "$low a $high"
        return "Figura en $count de ${story.lists.size} listas de lectura comparadas (${story.lists.joinToString(", ")})."
    }
}

object RouteStories {
    private lateinit var appContext: Context
    private class Move(val rev: Int, val steps: List<List<Pair<Int, Int>>>)
    private class Data(val places: Map<Int, StoryPlace>, val moves: Map<String, Move>, val stories: List<RouteStory>,
                       val medals: Map<String, List<Pair<Int, RouteStory>>>)

    fun init(context: Context) { appContext = context.applicationContext }

    /** De dónde sale el archivo (las pruebas lo leen del disco). */
    internal var source: () -> String = { appContext.assets.open("historias.json").bufferedReader().use { it.readText() } }

    private val data: Data by lazy {
        runCatching { parse(source()) }
            .getOrElse { Data(emptyMap(), emptyMap(), emptyList(), emptyMap()) }
    }

    private fun JSONArray.ints() = (0 until length()).map { getInt(it) }

    private fun parse(text: String): Data {
        val o = JSONObject(text)
        val places = HashMap<Int, StoryPlace>()
        val stories = o.getJSONArray("stories").objectList().map { s ->
            val groups = s.getJSONArray("groups").objectList().map { g ->
                StoryGroup(StoryRole.entries.first { it.raw == g.getString("r") }, g.getJSONArray("ids").ints(),
                           g.getString("w"), g.getString("a"), g.optJSONArray("f")?.ints() ?: emptyList(),
                           if (g.has("n")) g.getString("n") else null)
            }
            val lists = s.getJSONArray("lists").let { a -> (0 until a.length()).map { a.getString(it) } }
            val story = RouteStory(s.getString("id"), s.getString("title"), StoryKind.entries.first { it.raw == s.getString("kind") },
                                   s.getString("year"), s.getString("about"), lists, groups)
            groups.forEach { g -> g.ids.forEach { places[it] = StoryPlace(story, g) } }
            story
        }
        // En cada ruta, detrás de qué número va la medalla de cada historia.
        val byID = stories.associateBy { it.id }
        val medals = HashMap<String, List<Pair<Int, RouteStory>>>()
        o.optJSONObject("medals")?.let { m ->
            m.keys().forEach { route ->
                val list = m.getJSONArray(route)
                medals[route] = (0 until list.length()).mapNotNull { i ->
                    val stop = list.getJSONArray(i)
                    byID[stop.getString(1)]?.let { stop.getInt(0) to it }
                }
            }
        }
        val moves = HashMap<String, Move>()
        o.getJSONObject("moves").let { m ->
            m.keys().forEach { id ->
                val v = m.getJSONObject(id)
                fun runs(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { r -> r.getInt(0) to r.getInt(1) } }
                val steps = v.getJSONArray("steps").let { a -> (0 until a.length()).map { runs(a.getJSONArray(it)) } }
                moves[id] = Move(v.getInt("rev"), steps)
            }
        }
        return Data(places, moves, stories, medals)
    }

    fun place(cvID: Int): StoryPlace? = data.places[cvID]

    private val byID: Map<String, RouteStory> by lazy { data.stories.associateBy { it.id } }
    fun story(id: String): RouteStory? = byID[id]

    /** Las medallas de una ruta, en orden: el número donde termina cada historia y la historia. */
    fun medalStops(routeID: String): List<Pair<Int, RouteStory>> = data.medals[routeID].orEmpty()

    /** Las historias que tienen medalla en alguna ruta, de la más vieja a la más nueva. */
    val withMedal: List<RouteStory> by lazy {
        val ids = data.medals.values.flatMap { list -> list.map { it.second.id } }.toSet()
        data.stories.filter { it.id in ids }
    }

    /** Las rutas a las que les cambiaron las posiciones y en qué revisión van. */
    val revisions: Map<String, Int> get() = data.moves.mapValues { it.value.rev }

    /** Dónde quedó una posición guardada con una revisión anterior de la ruta. */
    fun newPosition(old: Int, routeID: String, from: Int): Int = move(old, data.moves[routeID]?.steps.orEmpty().drop(from))

    /** Un paso por revisión publicada; cada uno, en tramos (posición vieja, posición nueva) que avanzan de a uno. */
    fun move(old: Int, steps: List<List<Pair<Int, Int>>>): Int = steps.fold(old) { position, runs ->
        val run = runs.lastOrNull { it.first <= position } ?: return@fold position
        run.second + position - run.first
    }
}

// MARK: - Piezas

/** El papel de un número, en una etiqueta de color. */
@Composable
fun StoryRoleBadge(role: StoryRole, modifier: Modifier = Modifier) {
    Text(role.label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, letterSpacing = 0.sp, maxLines = 2,
         modifier = modifier.clip(RoundedCornerShape(12.dp)).background(role.color).padding(horizontal = 7.dp, vertical = 2.dp))
}

/** "En la historia": en el detalle de una parada, qué papel cumple, por qué leerla y cuándo. */
@Composable
fun StoryPlaceCard(place: StoryPlace, onExplain: () -> Unit) {
    val small = MaterialTheme.typography.bodySmall
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StoryRoleBadge(place.role)
        Text("${place.story.title} (${place.story.year})", color = AppColors.ink, fontWeight = FontWeight.Bold,
             style = MaterialTheme.typography.titleMedium)
        Text(place.group.why, color = AppColors.ink, style = MaterialTheme.typography.bodyMedium)
        Text(place.story.about, color = AppColors.ink2, style = small)
        Text("Cuándo leerlo: ${place.group.whenToRead}", color = AppColors.ink, fontWeight = FontWeight.SemiBold,
             style = MaterialTheme.typography.bodyMedium)
        place.listsText?.let { Text(it, color = AppColors.ink2, style = small) }
        place.group.note?.let { Text(it, color = AppColors.ink2, style = small) }
        Text("${place.role.meaning} ${place.story.kind.meaning}", color = AppColors.ink2, style = small)
        Text("Ver qué quiere decir cada término", color = AppColors.accent, fontWeight = FontWeight.Bold,
             style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clickable(onClick = onExplain).padding(vertical = 12.dp))
    }
}
