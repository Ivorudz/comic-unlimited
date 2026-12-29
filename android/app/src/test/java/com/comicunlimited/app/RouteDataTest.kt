package com.comicunlimited.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Que los datos de las rutas estén sanos y sean iguales en los dos teléfonos. */
class RouteDataTest {
    private val assets = File("src/main/assets")
    private val guides = File("../../ComicUnlimited/Guides")

    @Test fun losMismosDatosEnLosDosTelefonos() {
        val files = guides.listFiles()!!.filter { it.extension == "json" }
        assertTrue(files.size >= 7)
        files.forEach { assertEquals(it.name, it.readText(), File(assets, it.name).readText()) }
    }

    /** El punto de partida guardado pasa por los pasos que le faltan, según con qué versión se guardó. */
    @Test fun elPuntoDePartidaSigueEnElMismoNumero() {
        val steps = listOf(listOf(0 to 0, 10 to 15), listOf(0 to 0, 15 to 20, 18 to 15))
        assertEquals(5, RouteStories.move(5, steps))
        assertEquals(21, RouteStories.move(11, steps))
        assertEquals(15, RouteStories.move(13, steps))
        assertEquals(21, RouteStories.move(16, steps.drop(1)))
        assertEquals(16, RouteStories.move(16, steps.drop(2)))
    }

    @Test fun papelesConocidos() {
        val text = File(assets, "historias.json").readText()
        val roles = Regex("\"r\":\\s*\"(\\w+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertTrue(roles.isNotEmpty() && roles.all { r -> StoryRole.entries.any { it.raw == r } })
        val kinds = Regex("\"kind\":\\s*\"(\\w+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertTrue(kinds.isNotEmpty() && kinds.all { r -> StoryKind.entries.any { it.raw == r } })
    }

    // MARK: Personalizado y medallas de historias (0.19)

    private val routes by lazy {
        RouteStories.source = { File(assets, "historias.json").readText() }
        RouteInfo.all.map { GuideRoutesStore.parse(JSONObject(File(assets, "ruta-${it.id}.json").readText())) }
    }

    @Test fun medallasEnElCamino() {
        assertTrue(routes.isNotEmpty())
        assertTrue(RouteStories.withMedal.size > 100)
        routes.forEach { route ->
            val stops = RouteStories.medalStops(route.id)
            assertTrue(route.id, stops.isNotEmpty())
            assertEquals(route.id, stops.size, stops.map { it.second.id }.toSet().size)
            // Van en orden y todas entran en el camino, después del número donde termina la historia.
            val positions = GuideRoutesStore.positions(route)
            val order = stops.map { positions.getValue(it.first) }
            assertEquals(route.id, order.sorted(), order)
            listOf(RoutePath.ESSENTIAL, RoutePath.EVERYTHING).forEach { path ->
                val blocks = GuideRoutesStore.blocks(route, path, emptySet())
                val medals = GuideLayout.medals(route, blocks)
                assertEquals(route.id, stops.size, medals.values.sumOf { it.size })
                assertTrue(medals.keys.all { id -> blocks.any { it.id == id } })
            }
            // Lo que pide el primer nivel está entero en la ruta (si no, la medalla no se podría ganar ahí).
            stops.forEach { (_, story) -> assertTrue("${route.id} ${story.id}", StoryProgress(story, emptySet()).needs[0].all { it in positions }) }
        }
    }

    /** Avengers #72–76 son un Prelude que ninguna lista pone en Disassembled: la medalla no los pide. */
    @Test fun preludeSinListasNoCuenta() {
        routes
        val story = RouteStories.story("disassembled")!!
        val own = setOf(114422, 114477, 114478, 114479, 114480)
        val all = story.groups.flatMap { it.ids }
        assertTrue(all.containsAll(own))
        val progress = StoryProgress(story, all.toSet() - own)
        assertEquals(listOf(5, 19, 34), progress.needs.map { it.size })
        assertEquals(3, progress.level)
        assertEquals(null, progress.nextText)
    }

    @Test fun nivelesDeLaMedalla() {
        routes
        val story = RouteStories.story("civilwar")!!
        val none = StoryProgress(story, emptySet())
        assertEquals(0, none.level)
        assertEquals(1, StoryProgress(story, none.needs[0].toSet()).level)
        assertEquals(0, StoryProgress(story, none.needs[0].drop(1).toSet()).level)
        assertEquals(2, StoryProgress(story, none.needs[1].toSet()).level)
        assertEquals(3, StoryProgress(story, none.needs[2].toSet()).level)
        assertEquals("historia-civilwar-2", StoryMedals.medal(story, 2).sharedID)
        assertEquals(2, StoryMedals.shared("historia-civilwar-2")?.level)
        assertEquals(null, StoryMedals.shared("historia-civilwar-7"))
        assertEquals(null, StoryMedals.shared("leidos-10"))
        assertEquals("80–82, 85, 1/2", StoryMedals.ranges(listOf("80", "81", "82", "85", "1/2")))
    }

    @Test fun caminoPersonalizado() {
        val route = routes.first { it.id == "avengers" }
        fun ids(path: RoutePath, parts: Set<RoutePart>) = GuideRoutesStore.blocks(route, path, parts).flatMap { it.indices }
        assertEquals(route.items.indices.toList(), ids(RoutePath.CUSTOM, RoutePart.entries.toSet()))
        val core = ids(RoutePath.CUSTOM, setOf(RoutePart.CORE))
        assertTrue(core.isNotEmpty() && core.all { RouteStories.place(route.items[it].cvID)?.role == StoryRole.CORE })
        val noRed = ids(RoutePath.CUSTOM, RoutePart.entries.toSet() - RoutePart.REDSKIES)
        assertEquals(ids(RoutePath.WITH_EXTRAS, emptySet()).toSet(), noRed.toSet())
        // En Personalizado, todo lo que se ve es parte del camino.
        assertTrue(noRed.all { GuideRoutesStore.follows(route.items[it], RoutePath.CUSTOM, RoutePart.entries.toSet() - RoutePart.REDSKIES) })
    }

    @Test fun puntosDeUnaHistoria() {
        val route = routes.first { it.id == "avengers" }
        val story = RouteStories.story("civilwar")!!
        val need = StoryProgress(story, emptySet()).needs
        val empty = GuideProgress.score(route, emptySet())
        assertEquals(0, empty.points)
        assertEquals(RouteStories.medalStops("avengers").size, empty.storyTotal)
        val gain = RouteGain(route, need[0].toSet(), need[0].toSet())
        val issues = route.items.filter { it.cvID in need[0] }.sumOf { GuideLayout.points(it) }
        assertEquals(issues + 30, gain.points)
        assertEquals(listOf(1), gain.medals.map { it.level })
        assertEquals("Leíste ${need[0].size} números y ganaste una medalla.", gain.summary)
    }

    /** Las series de un personaje cuando Comic Vine manda la lista cortada. */
    @Test fun seriesDeUnPersonaje() {
        assertTrue(CharacterWorks.isCut(1, 11803))
        assertTrue(!CharacterWorks.isCut(900, 6000))
        for (n in listOf(0, 1, 499, 500, 501, 3300, 11803)) {
            val ids = (1..n).toList()
            val rounds = generateSequence(0) { it + 1 }.map { CharacterWorks.sample(ids, it) }.takeWhile { it.isNotEmpty() }.toList()
            assertTrue("$n", rounds.all { it.size <= 500 })
            assertEquals("$n", ids, rounds.flatten().sorted()) // entre todas las vueltas, cada número una sola vez
        }
        assertTrue(CharacterWorks.hasName("The Invincible Iron Man", "Iron Man"))
        assertTrue(CharacterWorks.hasName("Blade: Vampire Hunter", "Blade"))
        assertTrue(!CharacterWorks.hasName("Bladerunner", "Blade"))
        assertTrue(!CharacterWorks.hasName("Iron Fist", "Iron Man"))
    }

    /** Lo guardado de la comunidad vuelve igual. */
    /** Las frases del aviso "los que siguen ya los leíste". */
    @Test fun avisoDeLosYaLeidos() {
        val utc = java.time.ZoneOffset.UTC
        fun at(day: String) = java.time.LocalDate.parse(day).atTime(12, 0).toInstant(utc).toEpochMilli()
        assertEquals("Thor #80", SkipText.names(listOf("Thor #80")))
        assertEquals("Fallen Son #1 y #2", SkipText.names(listOf("Fallen Son #1", "Fallen Son #2")))
        assertEquals("Thor #80, Iron Man #84 y #85", SkipText.names(listOf("Thor #80", "Iron Man #84", "Iron Man #85")))
        assertEquals("Thor #1, #2, #3, #4 y 6 más", SkipText.names((1..10).map { "Thor #$it" }))
        assertEquals("Watchmen y Maus", SkipText.names(listOf("Watchmen", "Maus")))
        assertEquals("", SkipText.dates(listOf(null, null), utc))
        assertEquals("el 12 de marzo de 2025", SkipText.dates(listOf(at("2025-03-12"), at("2025-03-12")), utc))
        assertEquals("entre el 3 de marzo de 2025 y el 1 de abril de 2025", SkipText.dates(listOf(at("2025-04-01"), at("2025-03-03")), utc))
        assertEquals("el último, el 3 de marzo de 2025", SkipText.dates(listOf(null, at("2025-03-03")), utc))
    }

    @Test fun cacheDeLaComunidad() {
        val review = RemoteReview("u1", "issue-5", 5, null, "issue", "Thor #80", null, 4, null, "¡Muy bueno!", null, "2026-12-01T00:00:00Z",
                                  "ana", "🦸", true, listOf(PageRef(3, 20, "mirá", true, "u1/x.jpg")))
        val cache = CommunityCache(
            "yo", listOf(review), listOf(CommunityProfile("u1", "ana", displayName = "Ana", shareLists = true)), emptyList(), emptyList(),
            listOf(Recommendation("r1", "u1", "issue-5", 5, null, "issue", "Thor #80", null, "leelo", false, null, "ana", null)),
            listOf(ReplyItem("p1", "yo", "issue-5", "u1", "sí", false, null, "ana", null)),
            listOf(ActivityItem("a1", "u1", "termino", 5, "issue", "Thor #80", null, null, null, "ana", null)),
            listOf(Club("c1", "u1", "Club", "arc", "9", null, listOf(ClubItem(5, "Thor #80", null)))),
            listOf(RouteProgressRow("u1", "avengers", 120, 1, 9, "ana", null)),
            mapOf("u1|issue-5" to listOf(ReactionItem("u1", "issue-5", "yo", "🔥"))), mapOf("u1|issue-5" to 2),
        )
        val back = CommunityCache.fromJson(JSONObject(cache.toJson().toString()))
        assertEquals(cache.account, back.account)
        assertEquals(cache.feed, back.feed)
        assertEquals(cache.friends, back.friends)
        assertEquals(cache.recommendations, back.recommendations)
        assertEquals(cache.replies, back.replies)
        assertEquals(cache.activity, back.activity)
        assertEquals(cache.clubs, back.clubs)
        assertEquals(cache.routeRows, back.routeRows)
        assertEquals(cache.reactions, back.reactions)
        assertEquals(cache.replyCounts, back.replyCounts)
    }
}
