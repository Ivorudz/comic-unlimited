package com.comicunlimited.app

import org.json.JSONArray
import org.json.JSONObject

// Juntar el progreso de dos teléfonos que usan la misma cuenta (0.21), sin perder nada de ninguno.
// Mismas reglas y mismos nombres de campos que ProgressMerge.swift del iPhone (los dos leen lo mismo de la cuenta).
// Los datos son valores comunes: Map<String, Any?>, List<Any?>, Long, Double, String, Boolean.

typealias PMap = Map<String, Any?>

object ProgressMerge {
    /** De JSON a valores comunes (los enteros siempre Long, para poder compararlos). */
    fun plain(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> v.keys().asSequence().associateWith { plain(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { plain(v.get(it)) }
        is Int -> v.toLong()
        is Long, is Boolean, is String -> v
        is Number -> v.toDouble().let { d -> if (d == Math.rint(d) && Math.abs(d) < 9e15) d.toLong() else d }
        else -> v.toString()
    }

    fun json(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply { v.forEach { (k, x) -> put(k as String, json(x)) } }
        is List<*> -> JSONArray().apply { v.forEach { put(json(it)) } }
        else -> v
    }

    /** Objeto sin los campos vacíos. */
    fun obj(vararg fields: Pair<String, Any?>): PMap = LinkedHashMap<String, Any?>().apply { fields.forEach { (k, v) -> if (v != null) put(k, v) } }

    private fun write(v: Any?, out: StringBuilder) {
        when (v) {
            null -> out.append("null")
            is String -> out.append('"').append(v).append('"')
            is List<*> -> { out.append('['); v.forEach { write(it, out); out.append(',') }; out.append(']') }
            is Map<*, *> -> {
                out.append('{')
                v.keys.map { it as String }.sorted().forEach { k -> out.append(k).append(':'); write(v[k], out); out.append(',') }
                out.append('}')
            }
            else -> out.append(v.toString())
        }
    }

    /** Una huella corta de los datos, para saber si cambiaron (FNV-1a de 64 bits). */
    fun signature(v: Any?): String {
        val text = StringBuilder()
        write(v, text)
        var hash = -0x340d631b7bdddcdbL
        for (b in text.toString().toByteArray()) hash = (hash xor (b.toLong() and 0xff)) * 0x100000001b3L
        return java.lang.Long.toUnsignedString(hash, 36)
    }

    /** Lo que se recuerda de la última vez que se guardó en la cuenta: la huella de cada ítem y, donde hace falta
     *  saber qué se sacó (marcas, rutas, favoritos…), los datos enteros. */
    class Base(val signatures: HashMap<String, String> = HashMap(), val full: HashMap<String, Any> = HashMap()) {
        fun set(key: String, value: Any?) {
            if (value == null) { signatures.remove(key); full.remove(key); return }
            signatures[key] = signature(value)
            if (keepsFull(key)) full[key] = value
        }
        fun copy() = Base(HashMap(signatures), HashMap(full))
    }

    fun keepsFull(key: String) = key.startsWith("guide/") || key.startsWith("prefs/")

    /** `apply`: lo que hay que cambiar en este teléfono (null = borrarlo). `settled`: de lo que llegó, lo que quedó
     *  igual que en la cuenta (no hace falta volver a subirlo). */
    class Plan(val apply: HashMap<String, Any?> = HashMap(), val settled: HashSet<String> = HashSet())

    fun plan(local: Map<String, Any>, remote: Map<String, Any?>, base: Base): Plan {
        val plan = Plan()
        remote.forEach { (key, incoming) ->
            val mine = local[key]
            val changedHere = mine?.let(::signature) != base.signatures[key]
            when {
                !changedHere -> {
                    if (mine != incoming) plan.apply[key] = incoming
                    plan.settled += key
                }
                // Lo borraste acá, pero en el otro teléfono cambió: vuelve (no se pierde nada).
                incoming != null && mine == null -> { plan.apply[key] = incoming; plan.settled += key }
                incoming != null && mine != null -> {
                    val both = merge(key, mine, incoming, base.full[key])
                    if (both != mine) plan.apply[key] = both
                    if (both == incoming) plan.settled += key
                }
                mine == null -> plan.settled += key
                // Borrado en el otro y cambiado acá: queda lo de acá y se vuelve a subir.
            }
        }
        return plan
    }

    /** Después de aplicar el plan: se anota lo que ya quedó igual que en la cuenta. `local` = cómo quedó el teléfono. */
    fun absorb(plan: Plan, remote: Map<String, Any?>, local: Map<String, Any>, base: Base) {
        remote.forEach { (key, incoming) ->
            if (key in plan.settled) base.set(key, local[key])
            else {
                // Cambió en los dos: lo de la cuenta es lo que ya conocemos, y lo juntado se tiene que subir.
                base.set(key, incoming)
                base.signatures[key] = "?"
            }
        }
    }

    class Changes(val push: Map<String, Any?>, val lost: Set<String>)

    /** Lo que hay que subir: lo que cambió desde la última vez (null = se borró). `cleared`: partes que se vaciaron a
     *  propósito. Si una parte con muchos ítems aparece vacía sin eso, lo más probable es que se hayan perdido los
     *  datos del teléfono: no se borra nada de la cuenta. */
    fun changes(local: Map<String, Any>, base: Base, cleared: Set<String> = emptySet()): Changes {
        val push = LinkedHashMap<String, Any?>()
        local.forEach { (k, v) -> if (signature(v) != base.signatures[k]) push[k] = v }
        val alive = local.keys.mapTo(HashSet(), ::part)
        val lost = HashSet<String>()
        base.signatures.keys.filter { it !in local }.groupBy(::part).forEach { (name, keys) ->
            if (keys.size >= 20 && name !in alive && name !in cleared) lost += name else keys.forEach { push[it] = null }
        }
        return Changes(push, lost)
    }

    fun part(key: String) = key.substringBefore('/')
    fun item(key: String) = key.substringAfter('/')

    // MARK: Cambió en los dos teléfonos

    fun merge(key: String, mine: Any, theirs: Any, base: Any?): Any {
        if (mine == theirs) return mine
        return when (part(key)) {
            "lib" -> mergeEntry(mine.m, theirs.m)
            "hist" -> newer(mine.m, theirs.m, "e")
            "marvel" -> newer(mine.m, theirs.m, "o")
            "read" -> mergeReading(mine.m, theirs.m)
            "lists" -> mergeList(mine.m, theirs.m)
            "guide" -> {
                val name = item(key)
                when {
                    name == "marked" || name == "unmarked" -> mergeSet(mine.l, theirs.l, base.l)
                    name.startsWith("add:") -> mergeRows(mine.l, theirs.l, base.l)
                    else -> mergeFields(mine.m, theirs.m, base)
                }
            }
            // Cambiado acá después de haberlo guardado: vale lo de acá. La primera vez, lo de la cuenta.
            "prefs" -> if (item(key) == "links") mergeFields(mine.m, theirs.m, base) else if (base == null) theirs else mine
            else -> theirs
        }
    }

    @Suppress("UNCHECKED_CAST")
    private val Any?.m: PMap get() = this as? PMap ?: emptyMap()
    private val Any?.l: List<Any?> get() = this as? List<Any?> ?: emptyList()
    private fun PMap.n(k: String) = (this[k] as? Number)?.toLong()

    private fun newer(a: PMap, b: PMap, by: String) = if ((b.n(by) ?: 0) > (a.n(by) ?: 0)) b else a

    /** Un cómic de tus listas: gana lo último que tocaste, completado con lo que solo tenía el otro.
     *  Leído le gana a Leyendo, y la fecha de leído es la primera. */
    private fun mergeEntry(a: PMap, b: PMap): PMap {
        val last = newer(a, b, "u")
        val other = if (last === a) b else a
        val out = HashMap(last)
        fun put(k: String, v: Any?) { if (v == null) out.remove(k) else out[k] = v }
        for (k in listOf("t", "c", "s", "w", "h", "st", "r", "th", "m")) if (out[k] == null) put(k, other[k])
        if (last["st"] == "leido" || other["st"] == "leido") {
            out["st"] = "leido"
            put("f", listOfNotNull(last.n("f"), other.n("f")).minOrNull())
        }
        // El comentario (con su spoiler y sus páginas) va junto: el más nuevo.
        val review = newer(last, other, "rd")
        for (k in listOf("rv", "rd", "sp", "pg")) put(k, review[k])
        return out
    }

    /** Por dónde ibas en un cómic: lo último que abriste, con los marcadores y notas de los dos. */
    private fun mergeReading(a: PMap, b: PMap): PMap {
        val last = newer(a, b, "o")
        val other = if (last === a) b else a
        val out = HashMap(last)
        for (k in listOf("k", "x", "ct", "v")) if (out[k] == null) other[k]?.let { out[k] = it }
        if (last.n("n") == other.n("n")) {
            val marks = (last["b"].l + other["b"].l).mapNotNull { (it as? Number)?.toLong() }.toSortedSet().toList()
            if (marks.isNotEmpty()) out["b"] = marks
            val notes = other["nt"].m + last["nt"].m
            if (notes.isNotEmpty()) out["nt"] = notes
        }
        return out
    }

    /** Una de Mis listas: el orden de acá, y al final los cómics que solo estaban en el otro. */
    private fun mergeList(a: PMap, b: PMap): PMap {
        val mine = a["i"].l
        val known = mine.map { it.m["id"] }.toSet()
        return b + a + ("i" to mine + b["i"].l.filter { it.m["id"] !in known })
    }

    private fun longs(l: List<Any?>) = l.mapNotNull { (it as? Number)?.toLong() }.toSet()

    /** Números marcados: los de los dos, menos los que se sacaron en alguno desde la última vez. */
    private fun mergeSet(a: List<Any?>, b: List<Any?>, base: List<Any?>): List<Long> {
        val mine = longs(a); val theirs = longs(b); val before = longs(base)
        return ((mine + theirs) - (before - mine) - (before - theirs)).sorted()
    }

    /** Números sumados a una ruta (filas que empiezan con su código). */
    private fun mergeRows(a: List<Any?>, b: List<Any?>, base: List<Any?>): List<Any?> {
        fun id(row: Any?) = (row.l.firstOrNull() as? Number)?.toLong() ?: 0
        val mine = a.map(::id).toSet(); val theirs = b.map(::id).toSet(); val before = base.map(::id).toSet()
        val removed = (before - mine) + (before - theirs)
        return (a + b.filter { id(it) !in mine }).filter { id(it) !in removed }
    }

    /** Campo por campo: si acá cambió, lo de acá; si no, lo de la cuenta. La primera vez vale la cuenta. */
    private fun mergeFields(a: PMap, b: PMap, base: Any?): PMap {
        if (base == null) return a + b
        val out = HashMap<String, Any?>()
        (a.keys + b.keys).forEach { k -> (if (a[k] != base.m[k]) a[k] else b[k])?.let { out[k] = it } }
        return out
    }
}
