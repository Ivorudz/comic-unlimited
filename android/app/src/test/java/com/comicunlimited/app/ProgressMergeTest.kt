package com.comicunlimited.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/** Las reglas que juntan el progreso de dos teléfonos: los mismos casos que el iPhone (tools/progreso/casos.json). */
class ProgressMergeTest {
    private fun file(path: String) = listOf(File(path), File("../$path"), File("../../$path")).first { it.exists() }

    @Test fun mismosCasosQueElIPhone() {
        val cases = JSONArray(file("tools/progreso/casos.json").readText())
        assertTrue(cases.length() >= 18)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = ProgressMerge.merge(c.getString("clave"), ProgressMerge.plain(c.get("aca"))!!, ProgressMerge.plain(c.get("cuenta"))!!,
                                          ProgressMerge.plain(c.opt("base")))
            assertEquals(c.getString("nombre"), ProgressMerge.plain(c.get("queda")), got)
        }
    }

    private class Server { var rev = 0; val rows = HashMap<String, Pair<Any?, Int>>() }
    private class Phone {
        val data = HashMap<String, Any>(); val base = ProgressMerge.Base(); var rev = 0
        fun sync(s: Server) {
            val remote = s.rows.filter { it.value.second > rev }.mapValues { it.value.first }
            val plan = ProgressMerge.plan(data, remote, base)
            plan.apply.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            ProgressMerge.absorb(plan, remote, data, base)
            ProgressMerge.changes(data, base).push.forEach { (k, v) -> s.rev++; s.rows[k] = v to s.rev; base.set(k, v) }
            rev = s.rev
        }
    }

    @Test fun tresTelefonosTerminanIguales() {
        val r = Random(7)
        repeat(300) { round ->
            val server = Server(); val phones = List(3) { Phone() }; val finished = HashSet<String>(); var clock = 1L
            repeat(120) {
                val p = phones[r.nextInt(3)]; clock++
                when (r.nextInt(8)) {
                    0, 1 -> {
                        val k = "lib/issue-${r.nextInt(12)}"
                        @Suppress("UNCHECKED_CAST") val m = HashMap(p.data[k] as? PMap ?: mapOf("t" to "X"))
                        val read = m["st"] == "leido" || r.nextBoolean()
                        m["st"] = if (read) "leido" else "leyendo"; m["u"] = clock
                        if (read) { m.putIfAbsent("f", clock); finished += k }
                        p.data[k] = m
                    }
                    2 -> p.data["marvel/${r.nextInt(5)}"] = mapOf("o" to clock, "p" to r.nextInt(20).toLong())
                    3 -> p.data.remove("marvel/${r.nextInt(5)}")
                    4 -> {
                        val set = ((p.data["guide/marked"] as? List<*>) ?: emptyList<Long>()).map { it as Long }.toSortedSet()
                        val n = r.nextInt(20).toLong()
                        if (n in set && r.nextInt(3) == 0) set.remove(n) else set.add(n)
                        p.data["guide/marked"] = set.toList()
                    }
                    5 -> p.data["hist/$round-$clock"] = mapOf("s" to clock, "e" to clock + 1)
                    else -> p.sync(server)
                }
            }
            repeat(2) { phones.forEach { it.sync(server) } }
            val truth = server.rows.filter { it.value.first != null }.mapValues { it.value.first!! }
            phones.forEach { assertEquals("vuelta $round", truth, it.data) }
            finished.forEach { k -> assertEquals("leido", (truth[k] as Map<*, *>)["st"]) }
            val before = server.rev
            phones.forEach { it.sync(server) }
            assertEquals("sube algo sin cambios", before, server.rev)
        }
    }

    @Test fun datosPerdidosNoBorranLaCuenta() {
        val base = ProgressMerge.Base()
        for (i in 0 until 30) base.set("lib/issue-$i", i.toLong())
        val lost = ProgressMerge.changes(emptyMap(), base)
        assertTrue(lost.push.isEmpty() && lost.lost == setOf("lib"))
        assertEquals(30, ProgressMerge.changes(emptyMap(), base, setOf("lib")).push.size)
        val sample = mapOf("a" to listOf(1L, true, 1.5, null, "ñ🦸"), "b" to 0L)
        assertEquals(sample, ProgressMerge.plain(JSONObject(ProgressMerge.json(sample).toString())))
    }
}
