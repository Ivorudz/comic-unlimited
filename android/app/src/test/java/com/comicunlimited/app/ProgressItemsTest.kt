package com.comicunlimited.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** De los datos de la app a los ítems de la cuenta y al revés, sin perder nada (AccountProgress.kt). */
class ProgressItemsTest {
    /** Como viaja de verdad: a texto JSON y de vuelta. */
    private fun send(o: PMap): PMap {
        val back = ProgressMerge.plain(JSONObject(ProgressMerge.json(o).toString()))
        assertEquals(ProgressMerge.signature(o), ProgressMerge.signature(back))
        @Suppress("UNCHECKED_CAST") return back as PMap
    }

    private val comic = LocalComic(id = "local-1", title = "Ñandú 01 (2020)", fileName = "a.cbz", pageCount = 24, added = 5)

    /** Lo que guardó un iPhone (AccountProgress.swift) se lee y se vuelve a escribir igual: los dos usan el mismo formato. */
    @Test fun loDelIPhone() {
        val all = JSONObject(javaClass.getResource("/progreso-iphone.json")!!.readText())
        var seen = 0
        for (key in all.keys()) {
            val item = key.substringAfter('/')
            val there = ProgressMerge.plain(all.get(key))
            @Suppress("UNCHECKED_CAST") val o = (there as? Map<String, Any?>).orEmpty()
            val here: Any? = when (key.substringBefore('/')) {
                "lib" -> ProgressItems.entry(ProgressItems.entry(item, o)!!)
                "hist" -> ProgressItems.session(ProgressItems.session(item, o) { null })
                "read" -> ProgressItems.reading(ProgressItems.apply(o, comic.copy(title = "Café #1", pageCount = 22, cvIssueID = 77)))
                "marvel" -> ProgressItems.marvel(ProgressItems.marvel(item.toInt(), o))
                "lists" -> ProgressItems.list(ProgressItems.list(item.toInt(), o))
                else -> continue
            }
            assertEquals(key, ProgressMerge.signature(there), ProgressMerge.signature(here))
            seen++
        }
        assertEquals(7, seen)
    }

    @Test fun entrada() {
        val full = RealEntry(12, EntryKind.ISSUE, "Serie #1", "https://x/y.jpg", NamedRef(3, "Serie"), listOf(NamedRef(4, "Ana")), listOf(NamedRef(5, "Él")),
                             ReadStatus.READ, 4, 2, 1000, "Muy \"bueno\"\n✓", 900, 77, true,
                             listOf(PageRef(3, 24, "nota", true, "issue-12-p3.jpg"), PageRef(5, 24)), 800)
        assertEquals(full, ProgressItems.entry(full.key, send(ProgressItems.entry(full))))
        // Los cómics de Metron tienen código negativo.
        val metron = RealEntry(-9, EntryKind.ISSUE, "Otra", null, null, updated = 1, thumbs = -1)
        assertEquals(metron, ProgressItems.entry(metron.key, send(ProgressItems.entry(metron))))
        assertNull(ProgressItems.entry("nada-1", emptyMap()))
    }

    @Test fun historial() {
        val s = ReadingSession("abc", "local-1", "Serie #1", 12, 100, 200, 90, 0, 23, true)
        assertEquals(s.copy(comicID = "otro"), ProgressItems.session("abc", send(ProgressItems.session(s))) { "otro" })
        assertEquals(s, ProgressItems.session("abc", send(ProgressItems.session(s))) { null })
        val marvel = s.copy(comicID = "marvel-12", marvel = true, cover = "https://x", toPage = -1)
        assertEquals(marvel, ProgressItems.session("abc", send(ProgressItems.session(marvel))) { "otro" })
    }

    @Test fun porDondeIbas() {
        assertNull(ProgressItems.reading(comic))
        val read = comic.copy(lastPage = 10, lastOpened = 50, bookmarks = listOf(2, 10), pageNotes = mapOf(2 to "acá"), customTitle = "Mío",
                              lastContext = ReadContext(ReadContext.Kind.ROUTE, 1, "Avengers"), finished = true,
                              contents = listOf(ContainedIssue(7, "Serie #7", "2020-01-01", null, 4), ContainedIssue(8, "Serie #8", null, "https://x")))
        val o = send(ProgressItems.reading(read)!!)
        assertEquals(read, ProgressItems.apply(o, comic))
        assertEquals(listOf(7, 8), ProgressItems.issues(o))
        // El mismo cómic con otra cantidad de páginas: el mismo lugar, más o menos, y sin los marcadores.
        val other = ProgressItems.apply(o, comic.copy(pageCount = 47))
        assertEquals(20, other.lastPage)
        assertTrue(other.bookmarks.isEmpty())
        assertEquals(23, ProgressItems.apply(mapOf("n" to 24L, "p" to 99L), comic).lastPage)
    }

    /** Un teléfono encontró la ficha y el otro no: los dos lo guardan con el mismo código. */
    @Test fun mismoCodigoEnLosDos() {
        val linked = ProgressItems.reading(comic.copy(cvIssueID = 7, lastPage = 3, lastOpened = 50))!!
        val here = ProgressItems.apply(send(linked), comic.copy(id = "otro"))
        assertEquals("cv:7", ProgressItems.key(here))
        assertEquals(ProgressMerge.signature(linked), ProgressMerge.signature(ProgressItems.reading(here)!!))
        assertEquals(here, LocalComic.fromJson(JSONObject(here.toJson().toString())))
        // Lo de acá es más nuevo: queda, pero con el mismo código.
        assertEquals("cv:7", ProgressItems.key(ProgressItems.linked(linked, comic.copy(lastPage = 9))))
        // Nombre con los acentos escritos de la otra manera.
        assertEquals(ProgressItems.key(comic), ProgressItems.key(comic.copy(title = "N\u0303andu\u0301 01 (2020)")))
    }

    @Test fun reconocerElArchivo() {
        val o = ProgressItems.reading(comic.copy(lastPage = 1))!!
        val key = ProgressItems.key(comic)
        assertEquals("f:ñandú 01 (2020)|24", key)
        assertTrue(ProgressItems.matches(comic.copy(id = "otro"), key, o))
        assertTrue(!ProgressItems.matches(comic.copy(title = "Ñandú 02 (2020)"), key, o))
        // Unido a su ficha en un teléfono y en el otro todavía no.
        val linked = comic.copy(cvIssueID = 12)
        assertTrue(ProgressItems.matches(comic, ProgressItems.key(linked), ProgressItems.reading(linked.copy(lastPage = 1))!!))
        assertTrue(ProgressItems.matches(linked, key, o))
        // Mismo nombre, pero cada uno con una ficha distinta: no es el mismo.
        assertTrue(!ProgressItems.matches(comic.copy(cvIssueID = 13), "cv:12", ProgressItems.reading(linked.copy(lastPage = 1))!!))
    }

    @Test fun marvelListasYFavoritos() {
        val e = MarvelReading.Entry(12, "Thor", "84", 2004, "https://x", 100, 3, ReadContext(ReadContext.Kind.ARC, 9, "Arco"), 5, 22, 11)
        assertEquals(e, ProgressItems.marvel(12, send(ProgressItems.marvel(e))))
        val list = CustomList(4, "Mía", listOf(ListItem("cv:1", 1, null, "A #1", "A", "1", "2001", "https://x"), ListItem("file:z", null, "z", "B", null, null, null, null)), 70, "CBL")
        assertEquals(list, ProgressItems.list(4, send(ProgressItems.list(list))))
        val f = FavoriteItem(FavoriteKind.CHARACTER, 1455, "Iron Man")
        assertEquals(f, ProgressItems.favorite(ProgressMerge.plain(ProgressMerge.json(ProgressItems.favorite(f)))))
    }

    @Test fun invitaciones() {
        assertEquals("ABCDEFGH23", Groups.code("Te invito…\n3) Copiá\nCUC-ABCDEFGH23"))
        assertEquals("ABCDEFGH23", Groups.code(" abcdefgh23 "))
        assertNull(Groups.code("CU1-aHR0cHM6Ly94"))
        assertNull(Groups.code("hola"))
    }
}
