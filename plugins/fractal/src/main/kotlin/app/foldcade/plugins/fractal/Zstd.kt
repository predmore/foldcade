package app.foldcade.plugins.fractal

/**
 * A Zstandard decoder (RFC 8878) for one frame of known decompressed size, as a `.wua`
 * stores each 64 KiB block of file data. Null when [src] isn't exactly one such frame
 * that decodes to [size] bytes: a wrong magic, a dictionary, a reserved bit or block type,
 * a table, bitstream or offset out of range, or bytes left over.
 *
 * Everything is bounded by [size] and by [src]: a corrupt frame can't make it allocate
 * more, read outside [src], or loop past its input. A frame's content checksum, when it
 * has one, is skipped; ZArchive writes none.
 *
 * Written here rather than taken as a dependency: aircompressor, the pure-Java decoder,
 * copies with a `sun.misc.Unsafe` method Android doesn't have (or, from v3, needs Java
 * 22+), and zstd-jni would put native libraries in the app and a decompressor in the
 * plugin API for one 64 KiB block per game.
 */
internal object Zstd {
    fun decompress(src: ByteArray, size: Int): ByteArray? {
        if (size < 0 || size > MAX_OUTPUT) return null
        return try {
            FrameDecoder(src, size).decode()
        } catch (_: Corrupt) {
            null
        } catch (_: IndexOutOfBoundsException) {
            // Every index is checked first; this is a second line of defence.
            null
        }
    }

    /** Far more than a `.wua` block; it keeps a corrupt caller from asking for gigabytes. */
    private const val MAX_OUTPUT = 1 shl 20
}

private class Corrupt : Exception() {
    override fun fillInStackTrace(): Throwable = this
}

private fun need(ok: Boolean) {
    if (!ok) throw Corrupt()
}

private fun highBit(value: Int): Int = 31 - Integer.numberOfLeadingZeros(value)

private const val MAGIC = 0xFD2FB528L
private const val BLOCK_MAX = 128 * 1024
private const val MAX_HUFFMAN_BITS = 11

private class FrameDecoder(private val src: ByteArray, private val size: Int) {
    private val out = ByteArray(size)
    private var outPos = 0

    // Kept from block to block within the frame.
    private var huffman: HuffmanTable? = null
    private var literalLengths: FseTable? = null
    private var offsets: FseTable? = null
    private var matchLengths: FseTable? = null
    private var rep1 = 1L
    private var rep2 = 4L
    private var rep3 = 8L

    private fun byte(at: Int): Int {
        need(at >= 0 && at < src.size)
        return src[at].toInt() and 0xFF
    }

    private fun le(at: Int, count: Int): Long {
        var value = 0L
        for (index in count - 1 downTo 0) value = (value shl 8) or byte(at + index).toLong()
        return value
    }

    fun decode(): ByteArray {
        need(src.size >= 6 && le(0, 4) == MAGIC)
        val descriptor = byte(4)
        need(descriptor and 0x08 == 0)
        val singleSegment = descriptor and 0x20 != 0
        val checksum = descriptor and 0x04 != 0
        var at = 5
        var window = Long.MAX_VALUE
        if (!singleSegment) {
            val windowDescriptor = byte(at++)
            val base = 1L shl (10 + (windowDescriptor ushr 3))
            window = base + base / 8 * (windowDescriptor and 7)
        }
        val dictionaryBytes = intArrayOf(0, 1, 2, 4)[descriptor and 3]
        need(le(at, dictionaryBytes) == 0L)
        at += dictionaryBytes
        val contentSizeBytes = when (descriptor ushr 6) {
            0 -> if (singleSegment) 1 else 0
            1 -> 2
            2 -> 4
            else -> 8
        }
        if (contentSizeBytes > 0) {
            val contentSize = le(at, contentSizeBytes) + if (contentSizeBytes == 2) 256 else 0
            need(contentSize == size.toLong())
            at += contentSizeBytes
        }
        if (singleSegment) window = size.toLong()
        val blockMax = minOf(window, BLOCK_MAX.toLong()).toInt()
        while (true) {
            val header = le(at, 3).toInt()
            at += 3
            val blockSize = header ushr 3
            need(blockSize <= blockMax)
            when ((header ushr 1) and 3) {
                0 -> {
                    need(blockSize <= src.size - at && blockSize <= size - outPos)
                    System.arraycopy(src, at, out, outPos, blockSize)
                    outPos += blockSize
                    at += blockSize
                }
                1 -> {
                    val value = byte(at).toByte()
                    need(blockSize <= size - outPos)
                    out.fill(value, outPos, outPos + blockSize)
                    outPos += blockSize
                    at += 1
                }
                2 -> {
                    need(blockSize <= src.size - at)
                    val before = outPos
                    compressedBlock(at, at + blockSize)
                    need(outPos - before <= blockMax)
                    at += blockSize
                }
                else -> throw Corrupt()
            }
            if (header and 1 != 0) break
        }
        if (checksum) at += 4
        need(at == src.size && outPos == size)
        return out
    }

    private fun compressedBlock(start: Int, end: Int) {
        var at = start
        need(at < end)
        val b0 = byte(at)
        val sizeFormat = (b0 ushr 2) and 3
        val literals: ByteArray
        when (b0 and 3) {
            0, 1 -> {
                val headerBytes: Int
                val regenerated: Int
                when (sizeFormat) {
                    0, 2 -> { headerBytes = 1; regenerated = b0 ushr 3 }
                    1 -> { headerBytes = 2; regenerated = (b0 ushr 4) + (byte(at + 1) shl 4) }
                    else -> { headerBytes = 3; regenerated = (b0 ushr 4) + (byte(at + 1) shl 4) + (byte(at + 2) shl 12) }
                }
                need(at + headerBytes <= end && regenerated <= BLOCK_MAX)
                at += headerBytes
                if (b0 and 3 == 0) {
                    need(regenerated <= end - at)
                    literals = src.copyOfRange(at, at + regenerated)
                    at += regenerated
                } else {
                    need(at < end)
                    literals = ByteArray(regenerated) { src[at] }
                    at += 1
                }
            }
            else -> {
                val headerBytes = when (sizeFormat) { 0, 1 -> 3; 2 -> 4; else -> 5 }
                val bits = when (sizeFormat) { 0, 1 -> 10; 2 -> 14; else -> 18 }
                need(at + headerBytes <= end)
                val header = le(at, headerBytes)
                val mask = (1L shl bits) - 1
                val regenerated = ((header ushr 4) and mask).toInt()
                val compressed = ((header ushr (4 + bits)) and mask).toInt()
                at += headerBytes
                need(regenerated <= BLOCK_MAX && compressed >= 1 && compressed <= end - at)
                val literalsEnd = at + compressed
                if (b0 and 3 == 2) {
                    val (table, used) = readHuffmanTable(at, literalsEnd)
                    huffman = table
                    at += used
                }
                val table = huffman ?: throw Corrupt()
                literals = decodeHuffman(table, at, literalsEnd, regenerated, if (sizeFormat == 0) 1 else 4)
                at = literalsEnd
            }
        }
        sequences(at, end, literals)
    }

    // Literals.

    private fun readHuffmanTable(start: Int, end: Int): Pair<HuffmanTable, Int> {
        val header = byte(start)
        val weights = IntArray(256)
        val count: Int
        val used: Int
        if (header >= 128) {
            count = header - 127
            val bytes = (count + 1) / 2
            need(1 + bytes <= end - start)
            for (index in 0 until count) {
                val packed = byte(start + 1 + index / 2)
                weights[index] = if (index % 2 == 0) packed ushr 4 else packed and 0x0F
            }
            used = 1 + bytes
        } else {
            need(header >= 1 && 1 + header <= end - start)
            count = decodeWeights(start + 1, start + 1 + header, weights)
            used = 1 + header
        }
        var total = 0
        for (index in 0 until count) {
            val weight = weights[index]
            need(weight <= MAX_HUFFMAN_BITS)
            if (weight > 0) total += 1 shl (weight - 1)
        }
        need(total > 0)
        val maxBits = highBit(total) + 1
        need(maxBits <= MAX_HUFFMAN_BITS)
        val rest = (1 shl maxBits) - total
        need(rest and (rest - 1) == 0)
        weights[count] = highBit(rest) + 1
        val symbols = count + 1
        val ranks = IntArray(maxBits + 1)
        for (symbol in 0 until symbols) ranks[weights[symbol]]++
        // The least likely codes pair up, so there is an even number of them, at least two.
        need(ranks[1] >= 2 && ranks[1] % 2 == 0)
        val next = IntArray(maxBits + 1)
        var position = 0
        for (weight in 1..maxBits) {
            next[weight] = position
            position += ranks[weight] shl (weight - 1)
        }
        val tableSymbols = ByteArray(1 shl maxBits)
        val tableBits = ByteArray(1 shl maxBits)
        for (symbol in 0 until symbols) {
            val weight = weights[symbol]
            if (weight == 0) continue
            val from = next[weight]
            val until = from + (1 shl (weight - 1))
            tableSymbols.fill(symbol.toByte(), from, until)
            tableBits.fill((maxBits + 1 - weight).toByte(), from, until)
            next[weight] = until
        }
        return HuffmanTable(maxBits, tableSymbols, tableBits) to used
    }

    /** Huffman weights compressed with FSE: two states taking turns until the bitstream runs out. Returns how many. */
    private fun decodeWeights(start: Int, end: Int, weights: IntArray): Int {
        val (table, headerBytes) = readFseTable(start, end, maxLog = 6, maxSymbol = 255)
        val stream = BackwardBits(src, start + headerBytes, end)
        var state1 = stream.read(table.log)
        var state2 = stream.read(table.log)
        need(stream.position >= 0)
        var count = 0
        fun emit(state: Int) {
            need(count < 255)
            weights[count++] = table.symbols[state]
        }
        while (true) {
            emit(state1)
            state1 = table.next(state1, stream)
            if (stream.position < 0) {
                emit(state2)
                break
            }
            emit(state2)
            state2 = table.next(state2, stream)
            if (stream.position < 0) {
                emit(state1)
                break
            }
        }
        return count
    }

    private fun decodeHuffman(table: HuffmanTable, start: Int, end: Int, regenerated: Int, streams: Int): ByteArray {
        val literals = ByteArray(regenerated)
        if (streams == 1) {
            decodeHuffmanStream(table, start, end, literals, 0, regenerated)
            return literals
        }
        need(end - start >= 10)
        val sizes = intArrayOf(le(start, 2).toInt(), le(start + 2, 2).toInt(), le(start + 4, 2).toInt(), 0)
        sizes[3] = end - start - 6 - sizes[0] - sizes[1] - sizes[2]
        need(sizes[3] >= 1)
        val segment = (regenerated + 3) / 4
        need(regenerated - 3 * segment >= 0)
        var at = start + 6
        for (index in 0 until 4) {
            val count = if (index < 3) segment else regenerated - 3 * segment
            decodeHuffmanStream(table, at, at + sizes[index], literals, index * segment, count)
            at += sizes[index]
        }
        return literals
    }

    private fun decodeHuffmanStream(table: HuffmanTable, start: Int, end: Int, into: ByteArray, from: Int, count: Int) {
        val stream = BackwardBits(src, start, end)
        for (index in from until from + count) {
            val entry = stream.peek(table.maxBits)
            into[index] = table.symbols[entry]
            stream.position -= table.bits[entry]
            need(stream.position >= 0)
        }
        need(stream.position == 0)
    }

    // Sequences.

    private fun sequences(start: Int, end: Int, literals: ByteArray) {
        var at = start
        need(at < end)
        val b0 = byte(at)
        val count: Int
        when {
            b0 < 128 -> { count = b0; at += 1 }
            b0 < 255 -> { count = ((b0 - 128) shl 8) + byte(at + 1); at += 2 }
            else -> { count = byte(at + 1) + (byte(at + 2) shl 8) + 0x7F00; at += 3 }
        }
        need(at <= end)
        if (count == 0) {
            need(at == end)
            copyLiterals(literals, 0, literals.size)
            return
        }
        need(at < end)
        val modes = byte(at++)
        need(modes and 3 == 0)
        literalLengths = sequenceTable(modes ushr 6, at, end, LITERAL_LENGTHS_DEFAULT, literalLengths, maxLog = 9, maxSymbol = 35)
            .also { at += it.second }.first
        offsets = sequenceTable((modes ushr 4) and 3, at, end, OFFSETS_DEFAULT, offsets, maxLog = 8, maxSymbol = 31)
            .also { at += it.second }.first
        matchLengths = sequenceTable((modes ushr 2) and 3, at, end, MATCH_LENGTHS_DEFAULT, matchLengths, maxLog = 9, maxSymbol = 52)
            .also { at += it.second }.first
        val ll = literalLengths!!
        val of = offsets!!
        val ml = matchLengths!!
        need(at < end)
        val stream = BackwardBits(src, at, end)
        var llState = stream.read(ll.log)
        var ofState = stream.read(of.log)
        var mlState = stream.read(ml.log)
        need(stream.position >= 0)
        var literalPos = 0
        for (index in 0 until count) {
            val offsetCode = of.symbols[ofState]
            val matchCode = ml.symbols[mlState]
            val literalCode = ll.symbols[llState]
            val offsetValue = (1L shl offsetCode) + stream.read(offsetCode)
            val matchLength = MATCH_LENGTH_BASE[matchCode] + stream.read(MATCH_LENGTH_BITS[matchCode])
            val literalLength = LITERAL_LENGTH_BASE[literalCode] + stream.read(LITERAL_LENGTH_BITS[literalCode])
            val offset = if (offsetValue > 3) {
                rep3 = rep2
                rep2 = rep1
                rep1 = offsetValue - 3
                rep1
            } else {
                when (offsetValue.toInt() - 1 + if (literalLength == 0) 1 else 0) {
                    0 -> rep1
                    1 -> rep2.also { rep2 = rep1; rep1 = it }
                    2 -> rep3.also { rep3 = rep2; rep2 = rep1; rep1 = it }
                    else -> (rep1 - 1).also { rep3 = rep2; rep2 = rep1; rep1 = it }
                }
            }
            if (index != count - 1) {
                llState = ll.next(llState, stream)
                mlState = ml.next(mlState, stream)
                ofState = of.next(ofState, stream)
            }
            need(stream.position >= 0)
            need(literalLength <= literals.size - literalPos)
            copyLiterals(literals, literalPos, literalLength)
            literalPos += literalLength
            need(offset in 1..outPos.toLong() && matchLength <= size - outPos)
            val distance = offset.toInt()
            for (step in 0 until matchLength) {
                out[outPos] = out[outPos - distance]
                outPos++
            }
        }
        need(stream.position == 0)
        copyLiterals(literals, literalPos, literals.size - literalPos)
    }

    private fun copyLiterals(literals: ByteArray, from: Int, count: Int) {
        need(count <= size - outPos)
        System.arraycopy(literals, from, out, outPos, count)
        outPos += count
    }

    /** A sequence table in [mode], and how many bytes its description took. */
    private fun sequenceTable(
        mode: Int,
        at: Int,
        end: Int,
        default: FseTable,
        previous: FseTable?,
        maxLog: Int,
        maxSymbol: Int,
    ): Pair<FseTable, Int> = when (mode) {
        0 -> default to 0
        1 -> {
            need(at < end)
            val symbol = byte(at)
            need(symbol <= maxSymbol)
            FseTable(0, intArrayOf(symbol), intArrayOf(0), intArrayOf(0)) to 1
        }
        2 -> readFseTable(at, end, maxLog, maxSymbol)
        else -> (previous ?: throw Corrupt()) to 0
    }

    private fun readFseTable(start: Int, end: Int, maxLog: Int, maxSymbol: Int): Pair<FseTable, Int> {
        val bits = ForwardBits(src, start, end)
        val log = bits.read(4) + 5
        need(log <= maxLog)
        val counts = IntArray(maxSymbol + 1)
        var remaining = (1 shl log) + 1
        var threshold = 1 shl log
        var width = log + 1
        var symbol = 0
        var previousZero = false
        while (remaining > 1) {
            if (previousZero) {
                var zeroes = symbol
                while (true) {
                    val repeat = bits.read(2)
                    zeroes += repeat
                    need(zeroes <= maxSymbol)
                    if (repeat != 3) break
                }
                symbol = zeroes
            }
            need(symbol <= maxSymbol)
            val max = 2 * threshold - 1 - remaining
            var value = bits.peek(width - 1)
            if (value < max) {
                bits.skip(width - 1)
            } else {
                value = bits.peek(width)
                if (value >= threshold) value -= max
                bits.skip(width)
            }
            val count = value - 1
            remaining -= if (count < 0) -count else count
            need(remaining >= 1)
            counts[symbol++] = count
            previousZero = count == 0
            while (remaining < threshold) {
                width--
                threshold = threshold shr 1
            }
        }
        need(remaining == 1 && bits.position <= (end - start) * 8)
        return FseTable.build(counts, symbol, log) to (bits.position + 7) / 8
    }
}

private class HuffmanTable(val maxBits: Int, val symbols: ByteArray, val bits: ByteArray)

/** An FSE decoding table: for each state, its symbol, and how to reach the next state. */
private class FseTable(val log: Int, val symbols: IntArray, val bits: IntArray, val baselines: IntArray) {
    fun next(state: Int, stream: BackwardBits): Int = baselines[state] + stream.read(bits[state])

    companion object {
        /** From normalized counts, -1 for "less than one". The counts must fill the table exactly. */
        fun build(counts: IntArray, symbolCount: Int, log: Int): FseTable {
            val size = 1 shl log
            val symbols = IntArray(size)
            val bits = IntArray(size)
            val baselines = IntArray(size)
            val next = IntArray(symbolCount)
            var high = size - 1
            for (symbol in 0 until symbolCount) {
                if (counts[symbol] == -1) {
                    need(high >= 0)
                    symbols[high--] = symbol
                    next[symbol] = 1
                } else {
                    next[symbol] = counts[symbol]
                }
            }
            val step = (size shr 1) + (size shr 3) + 3
            var position = 0
            for (symbol in 0 until symbolCount) {
                repeat(counts[symbol].coerceAtLeast(0)) {
                    symbols[position] = symbol
                    do {
                        position = (position + step) and (size - 1)
                    } while (position > high)
                }
            }
            need(position == 0)
            for (state in 0 until size) {
                val n = next[symbols[state]]++
                need(n >= 1)
                bits[state] = log - highBit(n)
                baselines[state] = (n shl bits[state]) - size
            }
            return FseTable(log, symbols, bits, baselines)
        }

        fun predefined(counts: IntArray, log: Int): FseTable = build(counts, counts.size, log)
    }
}

/** A bitstream read from its end back to its start, after the end's marker bit. Bits before its start read as zero. */
private class BackwardBits(private val src: ByteArray, private val start: Int, end: Int) {
    /** How many bits are left to read. Negative once a read runs past the start. */
    var position: Int

    init {
        need(start in 0 until end && end <= src.size)
        val last = src[end - 1].toInt() and 0xFF
        need(last != 0)
        position = (end - 1 - start) * 8 + highBit(last)
    }

    /** The [count] bits (at most 31) below [position], the first of them as the highest. */
    fun peek(count: Int): Int {
        if (count == 0 || position <= 0) return 0
        val low = position - count
        val firstByte = Math.floorDiv(low, 8)
        val lastByte = (position - 1) shr 3
        var value = 0L
        for (index in lastByte downTo maxOf(firstByte, 0)) value = (value shl 8) or (src[start + index].toLong() and 0xFF)
        if (firstByte < 0) value = value shl (-8 * firstByte)
        return ((value ushr (low - firstByte * 8)) and ((1L shl count) - 1)).toInt()
    }

    fun read(count: Int): Int = peek(count).also { position -= count }
}

/** A bitstream read from its start, lowest bits first. Bits past its end read as zero. */
private class ForwardBits(private val src: ByteArray, private val start: Int, private val end: Int) {
    var position = 0
        private set

    /** The next [count] bits, at most 24. */
    fun peek(count: Int): Int {
        if (count == 0) return 0
        var value = 0L
        for (index in (position + count - 1) shr 3 downTo (position shr 3)) {
            val at = start + index
            value = (value shl 8) or (if (at < end) src[at].toLong() and 0xFF else 0L)
        }
        return ((value ushr (position and 7)) and ((1L shl count) - 1)).toInt()
    }

    fun skip(count: Int) {
        position += count
    }

    fun read(count: Int): Int = peek(count).also { skip(count) }
}

private val LITERAL_LENGTHS_DEFAULT = FseTable.predefined(
    intArrayOf(4, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 2, 1, 1, 1, 1, 1, -1, -1, -1, -1),
    log = 6,
)
private val MATCH_LENGTHS_DEFAULT = FseTable.predefined(
    intArrayOf(
        1, 4, 3, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
        1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1, -1, -1,
    ),
    log = 6,
)
private val OFFSETS_DEFAULT = FseTable.predefined(
    intArrayOf(1, 1, 1, 1, 1, 1, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1),
    log = 5,
)

private val LITERAL_LENGTH_BASE = intArrayOf(
    0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
    16, 18, 20, 22, 24, 28, 32, 40, 48, 64, 128, 256, 512, 1024, 2048, 4096,
    8192, 16384, 32768, 65536,
)
private val LITERAL_LENGTH_BITS = intArrayOf(
    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
    1, 1, 1, 1, 2, 2, 3, 3, 4, 6, 7, 8, 9, 10, 11, 12,
    13, 14, 15, 16,
)
private val MATCH_LENGTH_BASE = IntArray(32) { it + 3 } + intArrayOf(
    35, 37, 39, 41, 43, 47, 51, 59, 67, 83, 99, 131, 259, 515, 1027, 2051,
    4099, 8195, 16387, 32771, 65539,
)
private val MATCH_LENGTH_BITS = IntArray(32) + intArrayOf(1, 1, 1, 1, 2, 2, 3, 3, 4, 4, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
