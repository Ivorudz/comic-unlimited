package com.comicunlimited.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Detecta las viñetas de una página, sin internet (lo mismo que `PanelDetector.swift` del iPhone).
 * Las viñetas están separadas por "calles": franjas rectas de un solo color (blanco, negro, gris, beige…).
 * 1. Achica la página (400 px de ancho).
 * 2. Busca los colores de calle: filas o columnas de toda la página que son casi de un solo color.
 * 3. Corta la página por las calles que la cruzan de lado a lado (primero en filas, después en columnas)
 *    y repite adentro de cada parte, solo con calles del mismo color que las que la separaron.
 * 4. Saca lo muy chico; si queda una sola parte (página de un solo dibujo), no hay viñetas.
 * Devuelve rectángulos de 0 a 1 (proporción de la página), en orden de lectura.
 */
object PanelDetector {
    private const val WIDTH = 400

    fun detect(page: Bitmap, rightToLeft: Boolean): List<RectF> {
        if (page.width <= 40 || page.height <= 40) return emptyList()
        val w = WIDTH
        val h = max(20, (page.height.toFloat() * w / page.width).roundToInt())
        if (h > w * 4) return emptyList() // tiras larguísimas: no
        val small = Bitmap.createScaledBitmap(page, w, h, true)
        val argb = IntArray(w * h)
        small.getPixels(argb, 0, w, 0, 0, w, h)
        if (small !== page) small.recycle()
        return PanelCutter(argb, w, h).panels(rightToLeft).map { RectF(it[0], it[1], it[2], it[3]) }
    }
}

internal class PanelColor(val r: Int, val g: Int, val b: Int) {
    /** Diferencia más grande entre los tres canales. */
    fun distance(o: PanelColor) = maxOf(abs(r - o.r), abs(g - o.g), abs(b - o.b))
}

internal data class PanelBox(var x0: Int, var y0: Int, var x1: Int, var y1: Int) {
    val width get() = x1 - x0
    val height get() = y1 - y0
    val area get() = width * height
}

internal class PanelCutter(private val px: IntArray, private val w: Int, private val h: Int) {
    companion object {
        const val TOLERANCE = 32
        const val SIMILAR = 40
        const val LINE_SHARE = 0.72
    }

    private val pieces = mutableListOf<PanelBox>()

    /** Viñetas en orden de lectura: izquierda, arriba, derecha, abajo (de 0 a 1). */
    fun panels(rightToLeft: Boolean): List<FloatArray> {
        val colors = pageColors()
        if (colors.isEmpty()) return emptyList()
        cut(PanelBox(0, 0, w, h), colors, 0, rightToLeft)
        val pageArea = w * h
        val found = pieces.filter { it.width * 10 >= w && it.height * 100 >= h * 6 && it.area * 100 >= pageArea * 2 }
        if (found.size < 2 || found.any { it.area * 100 >= pageArea * 85 }) return emptyList()
        return found.map {
            floatArrayOf(it.x0.toFloat() / w, it.y0.toFloat() / h, it.x1.toFloat() / w, it.y1.toFloat() / h)
        }
    }

    private val red = IntArray(px.size) { (px[it] shr 16) and 0xFF }
    private val green = IntArray(px.size) { (px[it] shr 8) and 0xFF }
    private val blue = IntArray(px.size) { px[it] and 0xFF }

    /** Posición en la copia del punto número `i` de una línea: una fila `k` o una columna `k`. */
    private fun index(horizontal: Boolean, k: Int, i: Int) = if (horizontal) k * w + i else i * w + k

    private fun dist(p: Int, c: PanelColor) = maxOf(abs(red[p] - c.r), abs(green[p] - c.g), abs(blue[p] - c.b))

    /** Si la línea es casi toda de un color (95 %), ese color. */
    private fun uniformColor(horizontal: Boolean, k: Int, a0: Int, a1: Int): PanelColor? {
        val n = a1 - a0
        if (n <= 0) return null
        var r = 0; var g = 0; var b = 0
        for (i in a0 until a1) {
            val p = index(horizontal, k, i)
            r += red[p]; g += green[p]; b += blue[p]
        }
        val mean = PanelColor(r / n, g / n, b / n)
        var near = 0
        for (i in a0 until a1) if (dist(index(horizontal, k, i), mean) <= TOLERANCE) near++
        return if (near * 100 >= n * 95) mean else null
    }

    /** ¿La línea es calle de alguno de esos colores? Devuelve el color. */
    private fun separator(horizontal: Boolean, k: Int, a0: Int, a1: Int, colors: List<PanelColor>): PanelColor? {
        val n = a1 - a0
        if (n <= 0) return null
        val end = max(2, n / 50)
        for (c in colors) {
            var near = 0; var first = 0; var last = 0
            for (i in a0 until a1) {
                if (dist(index(horizontal, k, i), c) <= TOLERANCE) {
                    near++
                    if (i - a0 < end) first++
                    if (a1 - 1 - i < end) last++
                }
            }
            if (near >= LINE_SHARE * n && first * 2 >= end && last * 2 >= end) return c
        }
        return null
    }

    private fun adding(c: PanelColor, colors: List<PanelColor>) =
        if (colors.any { it.distance(c) <= SIMILAR }) colors else colors + c

    /** Colores de calle de la página: los de las filas y columnas enteras de un solo color (los 3 más comunes). */
    private fun pageColors(): List<PanelColor> {
        val found = mutableListOf<Pair<PanelColor, Int>>()
        for (horizontal in listOf(true, false)) {
            val lines = if (horizontal) h else w
            val length = if (horizontal) w else h
            for (k in 0 until lines) {
                val c = uniformColor(horizontal, k, 0, length) ?: continue
                val i = found.indexOfFirst { it.first.distance(c) <= SIMILAR }
                if (i >= 0) found[i] = found[i].first to found[i].second + 1 else found += c to 1
            }
        }
        return found.filter { it.second >= 2 }.sortedByDescending { it.second }.take(3).map { it.first }
    }

    /** Saca márgenes y calles de los bordes de la zona. */
    private fun trim(start: PanelBox, colors: List<PanelColor>): PanelBox {
        val b = start.copy()
        var changed = true
        while (changed && b.width > 4 && b.height > 4) {
            changed = false
            if (separator(true, b.y0, b.x0, b.x1, colors) != null) { b.y0++; changed = true }
            if (b.height > 4 && separator(true, b.y1 - 1, b.x0, b.x1, colors) != null) { b.y1--; changed = true }
            if (separator(false, b.x0, b.y0, b.y1, colors) != null) { b.x0++; changed = true }
            if (b.width > 4 && separator(false, b.x1 - 1, b.y0, b.y1, colors) != null) { b.x1--; changed = true }
        }
        return b
    }

    private fun cut(start: PanelBox, colors: List<PanelColor>, depth: Int, rightToLeft: Boolean) {
        val b = trim(start, colors)
        if (b.width < 8 || b.height < 8) return
        if (depth < 10) {
            for (horizontal in listOf(true, false)) {
                val lines = if (horizontal) (b.y0 until b.y1) else (b.x0 until b.x1)
                val a0 = if (horizontal) b.x0 else b.y0
                val a1 = if (horizontal) b.x1 else b.y1
                val seps = lines.map { separator(horizontal, it, a0, a1, colors) }
                val minBand = max(3, (if (horizontal) h else w) * 4 / 100)
                var bands = mutableListOf<Pair<Int, Int>>()
                var bandStart: Int? = null
                seps.forEachIndexed { i, s ->
                    if (s == null && bandStart == null) bandStart = i
                    if (s != null && bandStart != null) { bands += bandStart!! to i; bandStart = null }
                }
                bandStart?.let { bands += it to seps.size }
                bands = bands.filter { it.second - it.first >= minBand }.toMutableList()
                if (bands.size < 2) continue
                // Adentro, las calles son del mismo color que las que separaron estas bandas.
                var used = listOf<PanelColor>()
                for (j in 0 until bands.size - 1) {
                    val run = seps.subList(bands[j].second, bands[j + 1].first).filterNotNull()
                    val best = run.maxByOrNull { a -> run.count { it.distance(a) <= SIMILAR } }
                    if (best != null) used = adding(best, used)
                }
                if (used.isEmpty()) used = colors
                val base = if (horizontal) b.y0 else b.x0
                val ordered = if (!horizontal && rightToLeft) bands.reversed() else bands
                for ((s, e) in ordered) {
                    val part = if (horizontal) PanelBox(b.x0, base + s, b.x1, base + e)
                               else PanelBox(base + s, b.y0, base + e, b.y1)
                    cut(part, used, depth + 1, rightToLeft)
                }
                return
            }
        }
        pieces += b
    }
}

/** Guarda las viñetas de cada página (en memoria y en la carpeta de caché), así se buscan una sola vez. */
object PanelStore {
    private const val VERSION = 2
    private val memory = HashMap<String, JSONObject>()
    private lateinit var folder: File

    fun init(context: Context) {
        folder = File(context.cacheDir, "vinetas").apply { mkdirs() }
    }

    private fun file(comicID: String) = File(folder, "v$VERSION-" + comicID.map { if (it.isLetterOrDigit() || it == '-') it else '_' }.joinToString("") + ".json")

    @Synchronized
    fun panels(comicID: String, index: Int, rightToLeft: Boolean, page: Bitmap, cropped: Boolean = false): List<RectF> {
        val key = "$index-${if (cropped) 1 else 0}-${if (rightToLeft) 1 else 0}"
        val saved = memory.getOrPut(comicID) {
            runCatching { JSONObject(file(comicID).readText()) }.getOrDefault(JSONObject())
        }
        saved.optJSONArray(key)?.let { array ->
            return (0 until array.length()).mapNotNull { i ->
                val r = array.getJSONArray(i)
                if (r.length() == 4) RectF(r.getDouble(0).toFloat(), r.getDouble(1).toFloat(),
                                           (r.getDouble(0) + r.getDouble(2)).toFloat(), (r.getDouble(1) + r.getDouble(3)).toFloat()) else null
            }
        }
        val found = PanelDetector.detect(page, rightToLeft)
        saved.put(key, JSONArray().apply {
            found.forEach { put(JSONArray().put(it.left.toDouble()).put(it.top.toDouble()).put(it.width().toDouble()).put(it.height().toDouble())) }
        })
        runCatching { file(comicID).writeText(saved.toString()) }
        return found
    }

    @Synchronized
    fun forget(comicID: String) {
        memory.remove(comicID)
        if (::folder.isInitialized) file(comicID).delete()
    }
}
