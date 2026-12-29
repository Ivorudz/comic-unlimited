package com.comicunlimited.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** El historial con lo que leés en Marvel Comics (0.19.4). */
class ReadingHistoryTest {
    private fun read(cvID: Int, start: Long, from: Int, to: Int, finished: Boolean = false) =
        ReadingSession("s$start", ReadingHistory.marvelID(cvID), "Thor #80", cvID, start, start + 60_000, 60, from, to, finished, marvel = true, cover = "t")

    @Test fun seGuardaYSeLee() {
        val s = read(1, 1000, 0, 21, finished = true)
        assertEquals(s, ReadingSession.fromJson(JSONObject(s.toJson().toString())))
        assertEquals(22, s.pages)
        // Lo guardado por versiones de antes no tiene los datos nuevos.
        val before = ReadingSession.fromJson(JSONObject("""{"id":"a","comicID":"b","title":"c","start":1,"end":2,"seconds":3,"fromPage":0,"toPage":4}"""))
        assertEquals(listOf(false, false, null, 5), listOf(before.finished, before.marvel, before.cover, before.pages))
    }

    @Test fun retomarEnseguidaSuma() {
        val first = read(1, 0, 0, 9)
        val joined = ReadingHistory.joined(first, read(1, 120_000, 9, 21, finished = true))!!
        assertEquals(listOf(22, 120, true), listOf(joined.pages, joined.seconds, joined.finished))
        assertNull(ReadingHistory.joined(first, read(1, 60_000 + 600_000, 9, 21)))
        assertNull(ReadingHistory.joined(first, read(2, 120_000, 0, 5)))
    }

    @Test fun loLeidoAntesEnMarvel() {
        fun entry(id: Int, status: ReadStatus?, date: Long?, kind: EntryKind = EntryKind.ISSUE) =
            RealEntry(id, kind, "N$id", "tapa$id", null, status = status, readDate = date)
        val entries = listOf(entry(1, ReadStatus.READ, 500), entry(2, ReadStatus.READ, 600), entry(3, ReadStatus.READ, null),
                             entry(4, ReadStatus.READING, null), entry(5, ReadStatus.READ, 700), entry(6, ReadStatus.READ, 800, EntryKind.SERIES))
        // El 2 ya estaba en el historial y el 5 nunca se abrió en Marvel.
        val old = ReadingHistory.oldMarvelReads(entries, setOf(1, 2, 3, 4, 6), listOf(read(2, 600, 0, 3)))
        assertEquals(listOf(1), old.map { it.cvIssueID })
        assertEquals(listOf(0, 0, 500L, true, "tapa1"), old.single().let { listOf(it.pages, it.seconds, it.start, it.finished, it.cover) })
    }
}
