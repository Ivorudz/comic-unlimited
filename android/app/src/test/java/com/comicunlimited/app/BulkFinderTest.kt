package com.comicunlimited.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** "Descargar los que faltan": une por serie + número y elige la época correcta. */
class BulkFinderTest {
    private fun c(title: String, series: String? = null, number: String? = null, year: String? = null) =
        SourceComic(title = title, download = "https://ejemplo.com/${title.replace(' ', '_')}.cbz", series = series, number = number, year = year)

    private val source = SavedSource("https://ejemplo.com/f.json", SourceManifest("Mi catálogo", null, null, null, null, null, null, listOf(
        c("Avengers 500", "Avengers", "500", "2004"),
        c("Avengers 1 (1963)", "Avengers", "1", "1963"),
        c("Avengers 1 (2010)", "Avengers", "1", "2010"),
        c("Avengers Finale", "Avengers Finale", "1", "2005"),
        c("The Avengers 502 (2004)"),
        c("Iron Man (1998) 88", "Iron Man (1998)", "088"),
        c("Captain America & the Falcon 7", "Captain America and the Falcon", "7"),
        c("Sin https", "Thor", "1", "1966").copy(download = "http://x.com/a.cbz"),
    )), "{}", 0L)

    @Test fun matches() {
        val wanted = listOf(
            WantedIssue.of(1, "Avengers", "500", "2004-12-01"),
            WantedIssue.of(2, "Avengers", "#1", "2010-07-01"),
            WantedIssue.of(3, "Avengers", "502", "2004-12-01"),
            WantedIssue.of(4, "Iron Man", "88", "2004-11-01"),
            WantedIssue.of(5, "Captain America & The Falcon", "7", "2004-11-01"),
            WantedIssue.of(6, "Thor", "1", "1966-03-01"),
            WantedIssue.of(7, "Avengers", "1", "1998-02-01"),
            WantedIssue.of(8, "Avengers", "501", "2004-11-01"),
        )
        val (found, missing) = BulkFinder.find(wanted, listOf(source))
        val byID = found.associate { it.wanted.id to it.comic.title }
        assertEquals("Avengers 500", byID["cv:1"])
        assertEquals("Avengers 1 (2010)", byID["cv:2"])
        assertEquals("The Avengers 502 (2004)", byID["cv:3"])
        assertEquals("Iron Man (1998) 88", byID["cv:4"])
        assertEquals("Captain America & the Falcon 7", byID["cv:5"])
        // Sin https no se baja; Avengers #1 de 1998 no está (no se confunde con 1963 ni 2010); el #501 no está.
        assertEquals(listOf("cv:6", "cv:7", "cv:8"), missing.map { it.id })
    }
}
