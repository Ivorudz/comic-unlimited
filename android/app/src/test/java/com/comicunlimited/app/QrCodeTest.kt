package com.comicunlimited.app

import org.junit.Test
import java.io.File

/** Escribe códigos QR de prueba en la carpeta de QR_DIR (sin esa variable se saltea). Los lee tools/qr/leer_qr.py. */
class QrCodeTest {
    @Test
    fun writeSamples() {
        val dir = System.getenv("QR_DIR") ?: return
        val texts = listOf("hola", "CU1-" + "x".repeat(40), "Ñandú ¿qué tal? 🙂", "A".repeat(150), "B".repeat(300),
                           "CU1-" + "aHR0cHM6Ly94eXouc3VwYWJhc2UuY28K".repeat(12), "C".repeat(700), "D".repeat(1500))
        texts.forEachIndexed { i, text ->
            for (mask in listOf(-1, 0, 3, 5, 7)) {
                val grid = QrCode.encode(text, mask)
                File(dir, "qr-$i-m$mask.txt").writeText(text + "\n" + grid.joinToString("\n") { row -> row.joinToString("") { if (it) "1" else "0" } })
            }
        }
    }
}
