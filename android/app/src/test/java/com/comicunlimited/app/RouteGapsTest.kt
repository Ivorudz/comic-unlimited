package com.comicunlimited.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Lo que una ruta se saltea y lo que sumás vos (RouteGaps.kt). */
class RouteGapsTest {
    private val assets = File("src/main/assets")
    private fun load(id: String): RouteData {
        RouteStories.source = { File(assets, "historias.json").readText() }
        return GuideRoutesStore.parse(JSONObject(File(assets, "ruta-$id.json").readText()))
    }
    private val avengers = load("avengers")
    private val master = SeriesNumbers.index(load("marvel"))
    private fun gaps(route: RouteData, path: RoutePath = RoutePath.EVERYTHING) =
        RouteGaps.find(route, GuideRoutesStore.blocks(route, path, RoutePart.initial)) { KnownSeries(master[it.label] ?: emptyList(), false) }
    private val excalibur = RouteSeries("Excalibur", 2004)
    private fun RouteData.at(series: RouteSeries, number: String) =
        items.indexOfFirst { this.series[it.series] == series && it.number == number }
    private fun RouteData.numbers(series: RouteSeries) = items.filter { this.series[it.series] == series }.map { it.number }

    @Test fun avisoDeExcalibur() {
        val stop = avengers.items[avengers.at(excalibur, "13")]
        val gap = gaps(avengers).getValue(stop.cvID)
        assertEquals("Antes: #9–12", gap.notice(emptySet()))
        assertEquals("Antes: #10–12", gap.notice(setOf(gap.near[0].cvID)))
        assertNull(gap.notice(gap.near.map { it.cvID }.toSet()))
        assertEquals("#1–7 y #9–12", RouteGaps.text(gap.all))
        assertTrue(!gap.nearUnsure && !gap.allUnsure)
    }

    @Test fun sumarLosDelMedio() {
        val at = avengers.at(excalibur, "13")
        val stop = avengers.items[at]
        val added = RouteGaps.place(gaps(avengers).getValue(stop.cvID).near, stop, avengers, 0, emptyList())
        val merged = RouteAdditions.merge(avengers, added, 1)
        val route = merged.route
        assertEquals(avengers.items.size + 4, route.items.size)
        assertEquals(listOf("9", "10", "11", "12", "13", "14"), (at until at + 6).map { route.items[it].number })
        RoutePath.entries.forEach { path ->
            val block = GuideRoutesStore.blocks(route, path, RoutePart.initial).first { it.isAdded }
            assertEquals("#9–12", block.numbersText)
            assertTrue(GuideRoutesStore.follows(route.items[block.id], path, RoutePart.initial))
        }
        assertNull(gaps(route)[stop.cvID])
        // Las eras, las marcas y las medallas siguen en el mismo número.
        avengers.stages.zip(route.stages).forEach { (a, b) -> assertEquals(avengers.items[a.i].cvID, route.items[b.i].cvID) }
        avengers.marks.zip(route.marks).forEach { (a, b) -> assertEquals(avengers.items[a.i].cvID, route.items[b.i].cvID) }
        avengers.items.indices.forEach { assertEquals(it, merged.toBase[merged.toMerged[it]]) }
        assertEquals(GuideLayout.medals(avengers, GuideRoutesStore.blocks(avengers, RoutePath.ESSENTIAL, emptySet())).values.sumOf { it.size },
                     GuideLayout.medals(route, GuideRoutesStore.blocks(route, RoutePath.ESSENTIAL, emptySet())).values.sumOf { it.size })
        // Sumar solo cambia los puntos si leíste lo que sumaste.
        assertEquals(GuideProgress.score(avengers, emptySet()), GuideProgress.score(route, emptySet()))
        assertEquals(80, GuideProgress.score(route, added.map { it.cvID }.toSet()).points)
    }

    @Test fun sumarDesdeElPrincipio() {
        val stop = avengers.items[avengers.at(excalibur, "13")]
        val all = gaps(avengers).getValue(stop.cvID).all
        val route = RouteAdditions.merge(avengers, RouteGaps.place(all, stop, avengers, 0, emptyList()), 1).route
        assertEquals((1..14).map { "$it" }, route.numbers(excalibur))
        // Si empezás después del #8, todo va antes de la parada.
        val late = RouteAdditions.merge(avengers, RouteGaps.place(all, stop, avengers, avengers.at(excalibur, "8") + 1, emptyList()), 1).route
        assertEquals(listOf("8") + (1..7).map { "$it" } + (9..14).map { "$it" }, late.numbers(excalibur))
    }

    /** El #8 es un Red skies: "Completa" no lo muestra, así que también se puede sumar (y queda en su lugar). */
    @Test fun sumarUnoQueElCaminoNoMuestra() {
        val stop = avengers.items[avengers.at(excalibur, "13")]
        val eight = avengers.items[avengers.at(excalibur, "8")]
        val gap = gaps(avengers, RoutePath.ESSENTIAL)[stop.cvID]
        assertNull(gap) // en "La historia" no aparece la parada
        val route = RouteAdditions.merge(avengers, listOf(AddedIssue(eight.cvID, "Excalibur", 2004, "8", stop.cvID)), 1).route
        assertEquals(avengers.items.size, route.items.size)
        assertEquals("#8", GuideRoutesStore.blocks(route, RoutePath.ESSENTIAL, emptySet()).first { it.isAdded }.numbersText)
    }

    @Test fun textos() {
        fun issue(n: Int) = SeriesIssue(n, "$n", n.toDouble())
        assertEquals("#5", RouteGaps.text(listOf(issue(5))))
        assertEquals("3 números", RouteGaps.text(listOf(issue(1), issue(3), issue(5))))
        assertNull(RouteGaps.value("½"))
        assertEquals(500.1, RouteGaps.value("500.1")!!, 0.0)
    }

    /** Cuántos avisos quedan en cada ruta, para no llenar el camino. */
    @Test fun noLlenaElCamino() {
        listOf("avengers", "xmen", "spiderman", "batman", "justiceleague", "marvel").forEach { id ->
            val route = load(id)
            RoutePath.ready.forEach { path ->
                val blocks = GuideRoutesStore.blocks(route, path, RoutePart.initial)
                val found = gaps(route, path)
                val notices = found.values.mapNotNull { it.notice(emptySet()) }
                println("$id ${path.label}: ${blocks.size} paradas, ${found.size} con huecos, ${notices.size} avisos ${notices.take(4)}")
                assertTrue(notices.size <= blocks.size / 4)
            }
        }
    }
}
