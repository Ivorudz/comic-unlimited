package com.comicunlimited.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Guionistas y personajes de los números que leíste (`files/elenco.json`), para las estadísticas (como IssueCast.swift).
 * Van todos: Comic Vine los manda por orden alfabético, así que los 3 primeros no dicen quién protagoniza.
 */
object IssueCast {
    private class Issue(val characters: List<Int>, val writers: List<Int>)

    private val characterNames = HashMap<Int, String>()
    private val peopleNames = HashMap<Int, String>()
    private val issues = HashMap<Int, Issue>()
    private var version by mutableIntStateOf(0)
    private var loaded = false
    private val file get() = File(AppFiles.files, "elenco.json")

    private fun load() {
        if (loaded) return
        loaded = true
        val o = AppFiles.readJson(file) ?: return
        fun names(key: String, into: HashMap<Int, String>) = o.optJSONObject(key)?.let { m -> m.keys().forEach { into[it.toInt()] = m.getString(it) } }
        fun ids(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.getInt(it) }
        names("characters", characterNames)
        names("people", peopleNames)
        o.optJSONObject("issues")?.let { m ->
            m.keys().forEach { k -> m.getJSONObject(k).let { issues[k.toInt()] = Issue(ids(it.optJSONArray("c")), ids(it.optJSONArray("w"))) } }
        }
    }

    fun has(issue: Int): Boolean { load(); version; return issue in issues }

    /** Los personajes de un número (null si todavía no se preguntó). */
    fun characters(issue: Int): List<NamedRef>? {
        load(); version
        return issues[issue]?.characters?.mapNotNull { id -> characterNames[id]?.let { NamedRef(id, it) } }
    }

    fun writers(issue: Int): List<NamedRef> {
        load(); version
        return issues[issue]?.writers.orEmpty().mapNotNull { id -> peopleNames[id]?.let { NamedRef(id, it) } }
    }

    fun save(d: CVIssueDetail) {
        load()
        val characters = d.characterCredits.take(150).filter { it.name != null }.distinctBy { it.id }
        characters.forEach { characterNames[it.id] = it.name!! }
        val writers = RealEntry.of(d).writers
        writers.forEach { peopleNames[it.id] = it.name }
        issues[d.id] = Issue(characters.map { it.id }, writers.map { it.id })
        version++
        fun names(m: Map<Int, String>) = JSONObject().apply { m.forEach { (k, v) -> put("$k", v) } }
        AppFiles.writeJson(file, JSONObject().put("characters", names(characterNames)).put("people", names(peopleNames))
            .put("issues", JSONObject().apply {
                issues.forEach { (k, v) -> put("$k", JSONObject().put("c", JSONArray(v.characters)).put("w", JSONArray(v.writers))) }
            }))
    }
}

/**
 * Las series de un personaje cuando Comic Vine manda la lista cortada (pasa con los que salen en miles de números:
 * Iron Man, con más de 11.000, traía una sola). Se arma con las series que llevan su nombre y una muestra de sus números.
 */
object CharacterWorks {
    fun isCut(series: Int, appearances: Int) = appearances > 0 && series * 100 < appearances

    /** Hasta 500 números repartidos por toda su historia. Cada vuelta trae otros; vacío = ya se vieron todos. */
    fun sample(ids: List<Int>, round: Int, size: Int = 500): List<Int> {
        var step = maxOf(1, (ids.size + size - 1) / size)
        if (step > 1 && step % 7 == 0) step += 1
        if (round >= step) return emptyList()
        return (((round * 7) % step) until ids.size step step).map { ids[it] }
    }

    /** "Blade" sí en "Blade: Vampire Hunter", no en "Bladerunner". */
    fun hasName(series: String?, character: String?): Boolean {
        fun words(text: String?) = text.orEmpty().lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val name = words(character)
        return name.isNotEmpty() && words(series).windowed(name.size).any { it == name }
    }
}
