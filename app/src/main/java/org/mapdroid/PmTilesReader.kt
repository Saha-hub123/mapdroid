package org.mapdroid

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

data class PmTilesEntry(
    val tileId: Long,
    val offset: Long,
    val length: Long,
    val runLength: Long
)

class PmTilesReader(private val file: RandomAccessFile) {
    data class Header(
        val rootOffset: Long,
        val rootLength: Long,
        val leafOffset: Long,
        val leafLength: Long,
        val tileDataOffset: Long,
        val internalCompression: Int,
        val tileCompression: Int,
        val tileType: Int,
        val minZoom: Int,
        val maxZoom: Int,
        val centerZoom: Int,
        val centerLonE7: Int,
        val centerLatE7: Int
    )

    val header: Header

    init {
        val bytes = readBytes(0, 127)
        if (String(bytes, 0, 7) != "PMTiles") {
            throw IllegalArgumentException("Invalid PMTiles file")
        }
        if (bytes[7].toInt() and 0xff != 3) {
            throw IllegalArgumentException("Unsupported PMTiles version")
        }

        header = Header(
            rootOffset = readUInt64(bytes, 8),
            rootLength = readUInt64(bytes, 16),
            leafOffset = readUInt64(bytes, 40),
            leafLength = readUInt64(bytes, 48),
            tileDataOffset = readUInt64(bytes, 56),
            internalCompression = bytes[97].toInt() and 0xff,
            tileCompression = bytes[98].toInt() and 0xff,
            tileType = bytes[99].toInt() and 0xff,
            minZoom = bytes[100].toInt() and 0xff,
            maxZoom = bytes[101].toInt() and 0xff,
            centerZoom = bytes[118].toInt() and 0xff,
            centerLonE7 = readInt32(bytes, 119),
            centerLatE7 = readInt32(bytes, 123)
        )
    }

    fun getTile(z: Int, x: Int, y: Int): ByteArray? {
        val tileId = zxyToTileId(z, x, y)
        var dirOffset = header.rootOffset
        var dirLength = header.rootLength

        repeat(4) {
            val entries = readDirectory(dirOffset, dirLength)
            val result = findTile(entries, tileId) ?: return@repeat
            if (result.runLength == 0L) {
                dirOffset = header.leafOffset + result.offset
                dirLength = result.length
            } else {
                val tile = readBytes(
                    header.tileDataOffset + result.offset,
                    result.length
                )
                return decompressTileIfNeeded(tile)
            }
        }

        return null
    }

    private fun decompressTileIfNeeded(bytes: ByteArray): ByteArray {
        if (header.tileCompression != 2) return bytes
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            return input.readBytes()
        }
    }

    private fun readDirectory(offset: Long, length: Long): List<PmTilesEntry> {
        val compressed = readBytes(offset, length)
        val decoded = if (header.internalCompression == 2) {
            GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
        } else {
            compressed
        }

        val reader = VarIntReader(decoded)
        val count = reader.readVarInt()
        val entries = mutableListOf<PmTilesEntry>()
        var lastId = 0L

        repeat(count.toInt()) {
            val delta = reader.readVarInt()
            lastId += delta
            entries += PmTilesEntry(lastId, 0, 0, 0)
        }

        repeat(count.toInt()) { index ->
            entries[index] = entries[index].copy(runLength = reader.readVarInt())
        }
        repeat(count.toInt()) { index ->
            entries[index] = entries[index].copy(length = reader.readVarInt())
        }
        repeat(count.toInt()) { index ->
            val encodedOffset = reader.readVarInt()
            val offsetValue = if (index > 0 && encodedOffset == 0L) {
                entries[index - 1].offset + entries[index - 1].length
            } else {
                encodedOffset - 1
            }
            entries[index] = entries[index].copy(offset = offsetValue)
        }

        return entries
    }

    private fun findTile(entries: List<PmTilesEntry>, tileId: Long): PmTilesEntry? {
        var low = 0
        var high = entries.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val diff = tileId - entries[mid].tileId
            if (diff > 0) low = mid + 1
            else if (diff < 0) high = mid - 1
            else return entries[mid]
        }

        if (high >= 0) {
            val entry = entries[high]
            if (entry.runLength == 0L || tileId - entry.tileId < entry.runLength) {
                return entry
            }
        }
        return null
    }

    @Synchronized
    private fun readBytes(offset: Long, length: Long): ByteArray {
        val size = length.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val bytes = ByteArray(size)
        file.seek(offset)
        var total = 0
        while (total < size) {
            val read = file.read(bytes, total, size - total)
            if (read < 0) throw IllegalStateException("Unexpected end of PMTiles file")
            total += read
        }
        return bytes
    }

    private fun readUInt64(bytes: ByteArray, offset: Int): Long {
        return ByteBuffer.wrap(bytes, offset, 8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .long
    }

    private fun readInt32(bytes: ByteArray, offset: Int): Int {
        return ByteBuffer.wrap(bytes, offset, 4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .int
    }

    companion object {
        private fun zxyToTileId(z: Int, x: Int, y: Int): Long {
            val limit = (1 shl z) - 1
            if (z > 31 || x > limit || y > limit || x < 0 || y < 0) {
                throw IllegalArgumentException("Tile outside zoom bounds")
            }

            var acc = ((1L shl (z * 2)) - 1) / 3
            var currentX = x
            var currentY = y
            var a = z - 1
            while (a >= 0) {
                val s = 1 shl a
                val rx = s and currentX
                val ry = s and currentY
                acc += (((3 * rx) xor ry).toLong()) shl a
                val rotated = rotate(s, currentX, currentY, rx, ry)
                currentX = rotated.first
                currentY = rotated.second
                a--
            }
            return acc
        }

        private fun rotate(n: Int, x: Int, y: Int, rx: Int, ry: Int): Pair<Int, Int> {
            var rotatedX = x
            var rotatedY = y
            if (ry == 0) {
                if (rx != 0) {
                    rotatedX = n - 1 - rotatedX
                    rotatedY = n - 1 - rotatedY
                }
                val swap = rotatedX
                rotatedX = rotatedY
                rotatedY = swap
            }
            return rotatedX to rotatedY
        }
    }

    private class VarIntReader(private val bytes: ByteArray) {
        private var position = 0

        fun readVarInt(): Long {
            var shift = 0
            var result = 0L
            while (position < bytes.size) {
                val value = bytes[position++].toInt() and 0xff
                result = result or ((value and 0x7f).toLong() shl shift)
                if (value and 0x80 == 0) return result
                shift += 7
            }
            throw IllegalStateException("Unexpected end of PMTiles directory")
        }
    }
}
