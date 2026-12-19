package com.comicunlimited.app

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.DataInputStream

/**
 * Compara el buscador de viñetas de Android con el de `tools/vinetas/probar_vinetas.py`
 * (la misma lógica que el iPhone). Las páginas de prueba se dibujan con Python (no son de ningún cómic):
 * se pasa la carpeta con la variable `VINETAS_DIR` (cada página ya achicada a 400 px, en .rgb, y lo que encontró Python en python.txt).
 */
class PanelDetectorTest {
    @Test
    fun sameAsPython() {
        val dir = System.getenv("VINETAS_DIR")?.let(::File)
        assumeTrue("Sin páginas de prueba", dir != null && dir.isDirectory)
        val expected = File(dir, "python.txt").readLines().filter { it.isNotBlank() }
        for (line in expected) {
            val (name, rtl, boxes) = line.split("|")
            // Formato: ancho y alto (4 bytes cada uno) y después los píxeles RGB.
            val input = DataInputStream(File(dir!!, "$name-400.rgb").inputStream().buffered())
            val w = input.readInt()
            val h = input.readInt()
            val rgb = ByteArray(w * h * 3).also { input.readFully(it) }
            val argb = IntArray(w * h) { i ->
                (0xFF shl 24) or ((rgb[i * 3].toInt() and 0xFF) shl 16) or ((rgb[i * 3 + 1].toInt() and 0xFF) shl 8) or (rgb[i * 3 + 2].toInt() and 0xFF)
            }
            val found = PanelCutter(argb, w, h).panels(rtl == "1")
                .joinToString(";") { b -> b.joinToString(",") { "%.4f".format(java.util.Locale.ROOT, it) } }
            assertEquals("$name rtl=$rtl", boxes, found)
        }
    }
}
