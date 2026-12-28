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

    @Test fun papelesConocidos() {
        val text = File(assets, "historias.json").readText()
        val roles = Regex("\"r\": \"(\\w+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertTrue(roles.isNotEmpty() && roles.all { r -> StoryRole.entries.any { it.raw == r } })
        val kinds = Regex("\"kind\": \"(\\w+)\"").findAll(text).map { it.groupValues[1] }.toSet()
        assertTrue(kinds.isNotEmpty() && kinds.all { r -> StoryKind.entries.any { it.raw == r } })
    }
}
