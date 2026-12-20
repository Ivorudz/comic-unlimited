package com.comicunlimited.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Código QR hecho a mano (sin bibliotecas de afuera), para invitar a la comunidad con un QR (0.10).
 * Modo bytes (UTF-8), corrección de errores nivel M, versiones 1 a 40. Sigue la norma ISO/IEC 18004.
 * Devuelve la grilla: true = cuadradito negro. Sin el margen blanco (se agrega al dibujar).
 */
object QrCode {
    // Por versión (1–40), nivel M: cuántos bytes de corrección tiene cada bloque y cuántos bloques hay.
    private val ECC_PER_BLOCK = intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26,
                                           26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28)
    private val NUM_BLOCKS = intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16,
                                        17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49)
    private const val FORMAT_M = 0

    fun encode(text: String, forcedMask: Int = -1): Array<BooleanArray> {
        val data = text.toByteArray(Charsets.UTF_8)
        var version = 1
        while (true) {
            val countBits = if (version <= 9) 8 else 16
            if (4 + countBits + data.size * 8 <= dataCodewords(version) * 8) break
            version++
            require(version <= 40) { "El texto es muy largo para un código QR" }
        }
        // Bits: modo bytes, largo, los datos, fin y relleno.
        val bits = ArrayList<Boolean>()
        fun append(value: Int, length: Int) { for (i in length - 1 downTo 0) bits.add((value ushr i) and 1 != 0) }
        append(4, 4)
        append(data.size, if (version <= 9) 8 else 16)
        data.forEach { append(it.toInt() and 0xFF, 8) }
        val capacity = dataCodewords(version) * 8
        append(0, min(4, capacity - bits.size))
        append(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < capacity) { append(pad, 8); pad = pad xor 0xEC xor 0x11 }
        val codewords = ByteArray(bits.size / 8)
        bits.forEachIndexed { i, bit -> if (bit) codewords[i / 8] = (codewords[i / 8].toInt() or (1 shl (7 - i % 8))).toByte() }

        val grid = Grid(version)
        grid.drawFunctionPatterns()
        grid.drawCodewords(withCorrection(codewords, version))
        var mask = forcedMask
        if (mask < 0) {
            var best = Int.MAX_VALUE
            for (m in 0 until 8) {
                grid.applyMask(m)
                grid.drawFormatBits(m)
                val penalty = grid.penalty()
                if (penalty < best) { best = penalty; mask = m }
                grid.applyMask(m) // deshace (es un "o exclusivo")
            }
        }
        grid.applyMask(mask)
        grid.drawFormatBits(mask)
        return grid.modules
    }

    private fun rawDataModules(ver: Int): Int {
        var result = (16 * ver + 128) * ver + 64
        if (ver >= 2) {
            val numAlign = ver / 7 + 2
            result -= (25 * numAlign - 10) * numAlign - 55
            if (ver >= 7) result -= 36
        }
        return result
    }

    private fun dataCodewords(ver: Int) = rawDataModules(ver) / 8 - ECC_PER_BLOCK[ver] * NUM_BLOCKS[ver]

    /** Divide en bloques, agrega la corrección de errores (Reed–Solomon) y los intercala. */
    private fun withCorrection(data: ByteArray, ver: Int): ByteArray {
        val numBlocks = NUM_BLOCKS[ver]
        val eccLen = ECC_PER_BLOCK[ver]
        val raw = rawDataModules(ver) / 8
        val numShort = numBlocks - raw % numBlocks
        val shortLen = raw / numBlocks
        val divisor = rsDivisor(eccLen)
        val blocks = ArrayList<ByteArray>()
        var k = 0
        for (i in 0 until numBlocks) {
            val len = shortLen - eccLen + if (i < numShort) 0 else 1
            val dat = data.copyOfRange(k, k + len)
            k += len
            val ecc = rsRemainder(dat, divisor)
            val block = ByteArray(shortLen + 1)
            dat.copyInto(block, 0)
            ecc.copyInto(block, block.size - eccLen)
            blocks.add(block)
        }
        val result = ByteArray(raw)
        var n = 0
        for (i in 0 until shortLen + 1) {
            for (j in blocks.indices) {
                if (i != shortLen - eccLen || j >= numShort) result[n++] = blocks[j][i]
            }
        }
        return result
    }

    private fun gfMul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }

    private fun rsDivisor(degree: Int): IntArray {
        val result = IntArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                result[j] = gfMul(result[j], root)
                if (j + 1 < degree) result[j] = result[j] xor result[j + 1]
            }
            root = gfMul(root, 0x02)
        }
        return result
    }

    private fun rsRemainder(data: ByteArray, divisor: IntArray): ByteArray {
        val result = IntArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor result[0]
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in result.indices) result[i] = result[i] xor gfMul(divisor[i], factor)
        }
        return ByteArray(result.size) { result[it].toByte() }
    }

    private class Grid(val version: Int) {
        val size = version * 4 + 17
        val modules = Array(size) { BooleanArray(size) }
        private val isFunction = Array(size) { BooleanArray(size) }

        private fun set(x: Int, y: Int, dark: Boolean) {
            modules[y][x] = dark
            isFunction[y][x] = true
        }

        fun drawFunctionPatterns() {
            for (i in 0 until size) {
                set(6, i, i % 2 == 0)
                set(i, 6, i % 2 == 0)
            }
            finder(3, 3); finder(size - 4, 3); finder(3, size - 4)
            val pos = alignmentPositions()
            val n = pos.size
            for (i in 0 until n) for (j in 0 until n) {
                if ((i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0)) continue
                for (dy in -2..2) for (dx in -2..2) set(pos[i] + dx, pos[j] + dy, max(abs(dx), abs(dy)) != 1)
            }
            drawFormatBits(0)
            if (version >= 7) {
                var rem = version
                repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
                val bits = (version shl 12) or rem
                for (i in 0 until 18) {
                    val bit = (bits ushr i) and 1 != 0
                    val a = size - 11 + i % 3
                    val b = i / 3
                    set(a, b, bit)
                    set(b, a, bit)
                }
            }
        }

        private fun finder(x: Int, y: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val dist = max(abs(dx), abs(dy))
                val xx = x + dx
                val yy = y + dy
                if (xx in 0 until size && yy in 0 until size) set(xx, yy, dist != 2 && dist != 4)
            }
        }

        private fun alignmentPositions(): IntArray {
            if (version == 1) return IntArray(0)
            val numAlign = version / 7 + 2
            val step = if (version == 32) 26 else (version * 4 + numAlign * 2 + 1) / (numAlign * 2 - 2) * 2
            val result = IntArray(numAlign)
            result[0] = 6
            var p = size - 7
            for (i in numAlign - 1 downTo 1) { result[i] = p; p -= step }
            return result
        }

        fun drawFormatBits(mask: Int) {
            val data = (FORMAT_M shl 3) or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = ((data shl 10) or rem) xor 0x5412
            fun bit(i: Int) = (bits ushr i) and 1 != 0
            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6))
            set(8, 8, bit(7))
            set(7, 8, bit(8))
            for (i in 9 until 15) set(14 - i, 8, bit(i))
            for (i in 0 until 8) set(size - 1 - i, 8, bit(i))
            for (i in 8 until 15) set(8, size - 15 + i, bit(i))
            set(8, size - 8, true)
        }

        fun drawCodewords(data: ByteArray) {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) {
                    for (j in 0..1) {
                        val x = right - j
                        val upward = ((right + 1) and 2) == 0
                        val y = if (upward) size - 1 - vert else vert
                        if (!isFunction[y][x] && i < data.size * 8) {
                            modules[y][x] = ((data[i ushr 3].toInt() ushr (7 - (i and 7))) and 1) != 0
                            i++
                        }
                    }
                }
                right -= 2
            }
        }

        fun applyMask(mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (invert && !isFunction[y][x]) modules[y][x] = !modules[y][x]
            }
        }

        /** Qué tan "feo" queda con una máscara (tiras largas, bloques y balance); se elige la de menos. */
        fun penalty(): Int {
            var result = 0
            for (line in 0 until 2) {
                for (a in 0 until size) {
                    var run = 0
                    var color = false
                    for (b in 0 until size) {
                        val c = if (line == 0) modules[a][b] else modules[b][a]
                        if (b > 0 && c == color) {
                            run++
                            if (run == 5) result += 3 else if (run > 5) result++
                        } else {
                            color = c
                            run = 1
                        }
                    }
                }
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = modules[y][x]
                if (c == modules[y][x + 1] && c == modules[y + 1][x] && c == modules[y + 1][x + 1]) result += 3
            }
            var dark = 0
            for (row in modules) for (c in row) if (c) dark++
            val total = size * size
            val k = (abs(dark * 20 - total * 10) + total - 1) / total - 1
            result += max(0, k) * 10
            return result
        }
    }
}
