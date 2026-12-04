package fr.bonobo.soufflytv.pairing

/**
 * Petit générateur de QR code (mode octets, correction d'erreur « M », versions 1 à 10),
 * écrit ici pour éviter une dépendance : il ne sert qu'à afficher l'adresse d'appairage.
 * D'après la norme ISO/IEC 18004 (même découpage que le générateur libre de Project Nayuki).
 *
 * Jusqu'à 213 octets de texte, largement assez pour « http://192.168.1.20:8765/#123456 ».
 */
class QrCode private constructor(
    /** Nombre de modules par côté (21 à 57), sans la marge blanche. */
    val size: Int,
    private val modules: Array<BooleanArray>,
) {
    /** true = module noir ; (0, 0) en haut à gauche. */
    operator fun get(x: Int, y: Int): Boolean = modules[y][x]

    companion object {
        private const val MIN_VERSION = 1
        private const val MAX_VERSION = 10

        // Niveau M : codes correcteurs par bloc et nombre de blocs, par version (index 0 inutilisé)
        private val ECC_PER_BLOCK = intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26)
        private val NUM_BLOCKS = intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5)

        /** Bits du niveau M dans l'information de format. */
        private const val ECC_FORMAT_BITS = 0

        /** @throws IllegalArgumentException si le texte est trop long */
        fun encode(text: String): QrCode {
            val data = text.encodeToByteArray()
            val version = (MIN_VERSION..MAX_VERSION).firstOrNull { v ->
                val bits = 4 + countBits(v) + data.size * 8
                bits <= dataCodewords(v) * 8
            } ?: throw IllegalArgumentException("Texte trop long pour le QR code")

            // Flux de bits : mode octets, longueur, données, terminateur, octets de bourrage
            val capacityBits = dataCodewords(version) * 8
            val bits = BitBuffer()
            bits.append(0x4, 4)
            bits.append(data.size, countBits(version))
            data.forEach { bits.append(it.toInt() and 0xFF, 8) }
            bits.append(0, minOf(4, capacityBits - bits.size))
            bits.append(0, (8 - bits.size % 8) % 8)
            var pad = 0xEC
            while (bits.size < capacityBits) {
                bits.append(pad, 8)
                pad = pad xor 0xEC xor 0x11
            }
            val codewords = ByteArray(bits.size / 8)
            for (i in 0 until bits.size) {
                if (bits[i]) codewords[i ushr 3] = (codewords[i ushr 3].toInt() or (0x80 ushr (i and 7))).toByte()
            }

            val all = addEccAndInterleave(codewords, version)
            val builder = Builder(version)
            builder.drawFunctionPatterns()
            builder.drawCodewords(all)

            // Masque le plus lisible (pénalités de la norme)
            var bestMask = 0
            var bestPenalty = Int.MAX_VALUE
            for (mask in 0 until 8) {
                builder.applyMask(mask)
                builder.drawFormatBits(mask)
                val penalty = builder.penalty()
                if (penalty < bestPenalty) {
                    bestPenalty = penalty
                    bestMask = mask
                }
                builder.applyMask(mask) // le masque s'annule en le réappliquant
            }
            builder.applyMask(bestMask)
            builder.drawFormatBits(bestMask)
            return QrCode(builder.size, builder.modules)
        }

        private fun countBits(version: Int): Int = if (version <= 9) 8 else 16

        private fun rawDataModules(version: Int): Int {
            var result = (16 * version + 128) * version + 64
            if (version >= 2) {
                val numAlign = version / 7 + 2
                result -= (25 * numAlign - 10) * numAlign - 55
                if (version >= 7) result -= 36
            }
            return result
        }

        private fun dataCodewords(version: Int): Int =
            rawDataModules(version) / 8 - ECC_PER_BLOCK[version] * NUM_BLOCKS[version]

        private fun addEccAndInterleave(data: ByteArray, version: Int): ByteArray {
            val numBlocks = NUM_BLOCKS[version]
            val eccLen = ECC_PER_BLOCK[version]
            val rawCodewords = rawDataModules(version) / 8
            val numShortBlocks = numBlocks - rawCodewords % numBlocks
            val shortBlockLen = rawCodewords / numBlocks

            val divisor = reedSolomonDivisor(eccLen)
            val blocks = ArrayList<ByteArray>(numBlocks)
            var k = 0
            for (i in 0 until numBlocks) {
                val datLen = shortBlockLen - eccLen + if (i < numShortBlocks) 0 else 1
                val dat = data.copyOfRange(k, k + datLen)
                k += datLen
                val ecc = reedSolomonRemainder(dat, divisor)
                // Les blocs courts reçoivent un octet vide pour s'aligner sur les longs
                val block = ByteArray(shortBlockLen + 1)
                dat.copyInto(block, 0)
                ecc.copyInto(block, block.size - eccLen)
                blocks += block
            }
            val result = ByteArray(rawCodewords)
            var n = 0
            for (i in 0 until shortBlockLen + 1) {
                for (j in blocks.indices) {
                    if (i != shortBlockLen - eccLen || j >= numShortBlocks) result[n++] = blocks[j][i]
                }
            }
            return result
        }

        private fun reedSolomonDivisor(degree: Int): IntArray {
            val result = IntArray(degree)
            result[degree - 1] = 1
            var root = 1
            for (i in 0 until degree) {
                for (j in 0 until degree) {
                    result[j] = gfMultiply(result[j], root)
                    if (j + 1 < degree) result[j] = result[j] xor result[j + 1]
                }
                root = gfMultiply(root, 0x02)
            }
            return result
        }

        private fun reedSolomonRemainder(data: ByteArray, divisor: IntArray): ByteArray {
            val result = IntArray(divisor.size)
            for (b in data) {
                val factor = (b.toInt() and 0xFF) xor result[0]
                for (i in 0 until result.size - 1) result[i] = result[i + 1]
                result[result.size - 1] = 0
                for (i in result.indices) result[i] = result[i] xor gfMultiply(divisor[i], factor)
            }
            return ByteArray(result.size) { result[it].toByte() }
        }

        /** Multiplication dans GF(2^8) modulo x^8 + x^4 + x^3 + x^2 + 1. */
        private fun gfMultiply(x: Int, y: Int): Int {
            var z = 0
            for (i in 7 downTo 0) {
                z = (z shl 1) xor ((z ushr 7) * 0x11D)
                z = z xor (((y ushr i) and 1) * x)
            }
            return z
        }
    }

    private class BitBuffer {
        private val bits = ArrayList<Boolean>()
        val size: Int get() = bits.size
        operator fun get(i: Int) = bits[i]
        fun append(value: Int, length: Int) {
            for (i in length - 1 downTo 0) bits += ((value ushr i) and 1) != 0
        }
    }

    /** Dessin de la matrice : motifs fixes, données, masque. */
    private class Builder(private val version: Int) {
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
            drawFinder(3, 3)
            drawFinder(size - 4, 3)
            drawFinder(3, size - 4)

            val positions = alignmentPositions()
            val last = positions.size - 1
            for (i in positions.indices) {
                for (j in positions.indices) {
                    val corner = (i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0)
                    if (!corner) drawAlignment(positions[i], positions[j])
                }
            }
            drawFormatBits(0) // réserve les emplacements, réécrits avec le vrai masque
            drawVersion()
        }

        private fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                val x = cx + dx
                val y = cy + dy
                if (x in 0 until size && y in 0 until size) set(x, y, dist != 2 && dist != 4)
            }
        }

        private fun drawAlignment(cx: Int, cy: Int) {
            for (dy in -2..2) for (dx in -2..2) {
                set(cx + dx, cy + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
            }
        }

        private fun alignmentPositions(): IntArray {
            if (version == 1) return IntArray(0)
            val numAlign = version / 7 + 2
            val step = (version * 4 + numAlign * 2 + 1) / (numAlign * 2 - 2) * 2
            val result = IntArray(numAlign)
            result[0] = 6
            var pos = size - 7
            for (i in numAlign - 1 downTo 1) {
                result[i] = pos
                pos -= step
            }
            return result
        }

        fun drawFormatBits(mask: Int) {
            val data = (ECC_FORMAT_BITS shl 3) or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = ((data shl 10) or rem) xor 0x5412
            fun bit(i: Int) = ((bits ushr i) and 1) != 0

            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6))
            set(8, 8, bit(7))
            set(7, 8, bit(8))
            for (i in 9 until 15) set(14 - i, 8, bit(i))

            for (i in 0 until 8) set(size - 1 - i, 8, bit(i))
            for (i in 8 until 15) set(8, size - 15 + i, bit(i))
            set(8, size - 8, true)
        }

        private fun drawVersion() {
            if (version < 7) return
            var rem = version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = (version shl 12) or rem
            for (i in 0 until 18) {
                val dark = ((bits ushr i) and 1) != 0
                val a = size - 11 + i % 3
                val b = i / 3
                set(a, b, dark)
                set(b, a, dark)
            }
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

        /** Pénalités de la norme : suites de même couleur, blocs 2×2, faux repères, équilibre noir/blanc. */
        fun penalty(): Int {
            var result = 0
            for (horizontal in listOf(true, false)) {
                for (a in 0 until size) {
                    var runColor = false
                    var runLength = 0
                    for (b in 0 until size) {
                        val color = if (horizontal) modules[a][b] else modules[b][a]
                        if (b > 0 && color == runColor) {
                            runLength++
                        } else {
                            if (runLength >= 5) result += 3 + (runLength - 5)
                            runColor = color
                            runLength = 1
                        }
                    }
                    if (runLength >= 5) result += 3 + (runLength - 5)
                    // motif 1:1:3:1:1 bordé de 4 modules clairs, qui ressemble à un repère
                    for (b in 0..size - 7) {
                        fun at(k: Int): Boolean? =
                            if (k < 0 || k >= size) false else if (horizontal) modules[a][k] else modules[k][a]
                        val core = at(b) == true && at(b + 1) == false && at(b + 2) == true && at(b + 3) == true &&
                            at(b + 4) == true && at(b + 5) == false && at(b + 6) == true
                        if (!core) continue
                        val before = (1..4).all { at(b - it) == false }
                        val after = (7..10).all { at(b + it) == false }
                        if (before) result += 40
                        if (after) result += 40
                    }
                }
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = modules[y][x]
                if (c == modules[y][x + 1] && c == modules[y + 1][x] && c == modules[y + 1][x + 1]) result += 3
            }
            val dark = modules.sumOf { row -> row.count { it } }
            val total = size * size
            val k = (kotlin.math.abs(dark * 20 - total * 10) + total - 1) / total - 1
            result += maxOf(0, k) * 10
            return result
        }
    }
}
