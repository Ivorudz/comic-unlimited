package com.comicunlimited.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** Agrupar lo que hace una persona en poco tiempo (FeedGrouping.kt). Los mismos casos están en tools/comunidad/agrupar.swift. */
class FeedGroupingTest {
    private class Thing(val id: String, val who: String?, val minute: Int?)
    /** "ivo:600": ivo en el minuto 600; "-:10" va solo; "ivo:" sin fecha. */
    private fun group(vararg things: String): String {
        val list = things.mapIndexed { i, t -> Thing("$i", t.substringBefore(':').takeIf { it != "-" }, t.substringAfter(':').toIntOrNull()) }
        return FeedGrouping.blocks(list, { it.id }, { it.who }, { t -> t.minute?.let { it * 60_000L } }).joinToString(" ") { b -> b.items.joinToString("+") { it.id } }
    }

    @Test fun juntar() {
        assertEquals("0+1+2", group("ivo:600", "ivo:590", "ivo:580"))
        // Lo de otra persona en el medio no corta el grupo.
        assertEquals("0+2+3 1", group("ivo:600", "beto:595", "ivo:590", "ivo:580"))
        // Un comentario escrito va solo y tampoco corta.
        assertEquals("0+2 1", group("ivo:600", "-:595", "ivo:590"))
        // Hasta 3 horas entre uno y el siguiente.
        assertEquals("0+1+2", group("ivo:600", "ivo:420", "ivo:240"))
        assertEquals("0 1+2", group("ivo:600", "ivo:419", "ivo:400"))
        assertEquals("0 1 2", group("ivo:600", "ivo:", "beto:600"))
        assertEquals("", group())
    }

    @Test fun titulos() {
        assertEquals("Thor #80–84", FeedGrouping.titles(listOf("Thor #80", "Thor #81", "Thor #82", "Thor #83", "Thor #84")))
        assertEquals("Thor #80, #81, #85, Avengers #500", FeedGrouping.titles(listOf("Thor #85", "Avengers #500", "Thor #81", "Thor #80", "Thor #80")))
        assertEquals("House of M, X-Men #1, #½", FeedGrouping.titles(listOf("House of M", "X-Men #½", "X-Men #1")))
        assertEquals("Algo #1 raro", FeedGrouping.titles(listOf("Algo #1 raro", "Algo #1 raro")))
    }

    @Test fun actividad() {
        fun a(id: String, verb: String, title: String, minute: Int) =
            ActivityItem(id, "ivo", verb, null, "issue", title, null, null, java.time.Instant.ofEpochSecond(1_800_000_000L + minute * 60).toString(), "ivo", null)
        val blocks = FeedGrouping.activity(listOf(a("6", "empezo", "Thor #82", 60), a("5", "termino", "Thor #81", 50), a("4", "empezo", "Thor #81", 40),
                                                  a("3", "medalla", "Avengers", 35), a("2", "termino", "Thor #80", 30), a("1", "empezo", "Thor #80", 20)))
        assertEquals("6 5+2 3", blocks.joinToString(" ") { b -> b.items.joinToString("+") { it.id } })
    }
}
