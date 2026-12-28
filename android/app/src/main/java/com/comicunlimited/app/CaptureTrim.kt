package com.comicunlimited.app

import android.graphics.Bitmap
import kotlin.math.abs

// Deja prolija una captura del lector de Marvel Comics: saca las franjas lisas de alrededor (el fondo negro,
// lo que tapa las otras viñetas y el margen de la hoja) para que quede solo el dibujo.
// Mira solo los colores de la foto ya sacada, no la página. Igual que CaptureTrim.swift del iPhone.

object CaptureTrim {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** Una foto recién sacada. */
    const val EXACT = 10
    /** Una foto ya guardada como JPG (los colores lisos quedan un poco manchados). */
    const val SAVED = 20

    fun clean(bitmap: Bitmap, tolerance: Int = EXACT): Bitmap = runCatching {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 50 || h <= 50) return bitmap
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val box = find(px, w, h, tolerance)
        if (box == Box(0, 0, w, h)) bitmap
        else Bitmap.createBitmap(bitmap, box.left, box.top, box.right - box.left, box.bottom - box.top)
    }.getOrDefault(bitmap)

    /**
     * Dónde está el dibujo. Primero las franjas de afuera (todo lo que haga falta) y después,
     * como mucho un 6 % de cada lado, el margen de otro color que quede.
     */
    fun find(px: IntArray, width: Int, height: Int, tolerance: Int): Box {
        val full = Box(0, 0, width, height)
        var left = 0; var top = 0; var right = width; var bottom = height

        /** Una fila o columna es lisa si casi todos sus puntos (98,5 %) son del color de la primera de ese lado. */
        fun flat(start: Int, step: Int, count: Int, color: Int): Boolean {
            val r = color shr 16 and 0xFF; val g = color shr 8 and 0xFF; val b = color and 0xFF
            val allowed = count * 15 / 1000
            var different = 0
            var i = start
            repeat(count) {
                val c = px[i]
                if (abs((c shr 16 and 0xFF) - r) > tolerance || abs((c shr 8 and 0xFF) - g) > tolerance || abs((c and 0xFF) - b) > tolerance) {
                    different++
                    if (different > allowed) return false
                }
                i += step
            }
            return true
        }

        for (pass in 0 until 3) {
            val before = Box(left, top, right, bottom)
            val limitY = if (pass == 0) height else (bottom - top) * 6 / 100
            val limitX = if (pass == 0) width else (right - left) * 6 / 100
            // Filas de arriba y de abajo.
            val wide = right - left
            var color = px[top * width + left]
            var n = 0
            while (n < limitY && top < bottom && flat(top * width + left, 1, wide, color)) { top++; n++ }
            if (top >= bottom) return full   // toda lisa: no hay dibujo
            color = px[(bottom - 1) * width + left]
            n = 0
            while (n < limitY && bottom > top && flat((bottom - 1) * width + left, 1, wide, color)) { bottom--; n++ }
            // Columnas de la izquierda y de la derecha (solo a la altura del dibujo).
            val tall = bottom - top
            color = px[top * width + left]
            n = 0
            while (n < limitX && left < right && flat(top * width + left, width, tall, color)) { left++; n++ }
            color = px[top * width + right - 1]
            n = 0
            while (n < limitX && right > left && flat(top * width + right - 1, width, tall, color)) { right--; n++ }
            // El borde del dibujo queda mezclado con el fondo: dos puntos más de cada lado recortado.
            if (top > before.top) top += 2
            if (bottom < before.bottom) bottom -= 2
            if (left > before.left) left += 2
            if (right < before.right) right -= 2
            // Si queda muy poco, mejor la foto entera.
            if (right - left < width / 8 || bottom - top < height / 12) return full
            if (Box(left, top, right, bottom) == before) break
        }
        return Box(left, top, right, bottom)
    }
}
