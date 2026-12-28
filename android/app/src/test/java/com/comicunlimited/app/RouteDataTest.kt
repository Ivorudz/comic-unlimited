package com.comicunlimited.app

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
        val roles = Regex("\"r\": \"(\\w+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertTrue(roles.isNotEmpty() && roles.all { r -> StoryRole.entries.any { it.raw == r } })
        val kinds = Regex("\"kind\": \"(\\w+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertTrue(kinds.isNotEmpty() && kinds.all { r -> StoryKind.entries.any { it.raw == r } })
    }
}
