package com.example.nopeupi.installer

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Minimal binary AndroidManifest.xml (AXML) string-pool patcher.
 * Replaces exact string entries while preserving string indices and pool alignment.
 */
object AxmlPatcher {

    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val UTF8_FLAG = 0x00000100

    fun patch(axmlBytes: ByteArray, replacements: Map<String, String>): ByteArray {
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)

        val fileType = buf.getShort(0).toInt() and 0xFFFF
        val fileHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        require(fileType == RES_XML_TYPE && fileHeaderSize == 8) {
            "Invalid AXML header: type=$fileType headerSize=$fileHeaderSize"
        }

        val poolOffset = fileHeaderSize
        val poolType = buf.getShort(poolOffset).toInt() and 0xFFFF
        val poolHeaderSize = buf.getShort(poolOffset + 2).toInt() and 0xFFFF
        val oldPoolSize = buf.getInt(poolOffset + 4)
        require(poolType == RES_STRING_POOL_TYPE && poolHeaderSize == 28) {
            "Expected RES_STRING_POOL_TYPE at offset $poolOffset"
        }

        val stringCount = buf.getInt(poolOffset + 8)
        val styleCount = buf.getInt(poolOffset + 12)
        val flags = buf.getInt(poolOffset + 16)
        val oldStringsStart = buf.getInt(poolOffset + 20)
        val oldStylesStart = buf.getInt(poolOffset + 24)
        val isUtf8 = (flags and UTF8_FLAG) != 0

        val stringOffsets = IntArray(stringCount) { i ->
            buf.getInt(poolOffset + poolHeaderSize + i * 4)
        }

        val stringsBase = poolOffset + oldStringsStart
        val strings = MutableList(stringCount) { i ->
            val strOffset = stringsBase + stringOffsets[i]
            if (isUtf8) readUtf8String(axmlBytes, strOffset) else readUtf16String(axmlBytes, strOffset)
        }

        for (i in strings.indices) {
            replacements[strings[i]]?.let { strings[i] = it }
        }

        val styleOffsetsBytes = if (styleCount > 0) {
            val start = poolOffset + poolHeaderSize + stringCount * 4
            axmlBytes.copyOfRange(start, start + styleCount * 4)
        } else {
            ByteArray(0)
        }

        val styleDataBytes = if (styleCount > 0 && oldStylesStart > 0) {
            val start = poolOffset + oldStylesStart
            val end = poolOffset + oldPoolSize
            axmlBytes.copyOfRange(start, end)
        } else {
            ByteArray(0)
        }

        val encodedStrings = ByteArrayOutputStream()
        val newStringOffsets = IntArray(stringCount)
        for (i in strings.indices) {
            newStringOffsets[i] = encodedStrings.size()
            if (isUtf8) {
                writeUtf8String(encodedStrings, strings[i])
            } else {
                writeUtf16String(encodedStrings, strings[i])
            }
        }
        while (encodedStrings.size() % 4 != 0) {
            encodedStrings.write(0)
        }
        val paddedStringsBytes = encodedStrings.toByteArray()

        val newStringsStart = poolHeaderSize + stringCount * 4 + styleCount * 4
        val newStylesStart = if (styleCount > 0) newStringsStart + paddedStringsBytes.size else 0
        val newPoolSize = newStringsStart + paddedStringsBytes.size + styleDataBytes.size

        val restStart = poolOffset + oldPoolSize
        val restSize = axmlBytes.size - restStart
        val newFileSize = fileHeaderSize + newPoolSize + restSize

        val out = ByteBuffer.allocate(newFileSize).order(ByteOrder.LITTLE_ENDIAN)
        // File header
        out.putShort(RES_XML_TYPE.toShort())
        out.putShort(fileHeaderSize.toShort())
        out.putInt(newFileSize)

        // String pool header
        out.putShort(RES_STRING_POOL_TYPE.toShort())
        out.putShort(poolHeaderSize.toShort())
        out.putInt(newPoolSize)
        out.putInt(stringCount)
        out.putInt(styleCount)
        out.putInt(flags)
        out.putInt(newStringsStart)
        out.putInt(newStylesStart)

        for (offset in newStringOffsets) {
            out.putInt(offset)
        }
        out.put(styleOffsetsBytes)
        out.put(paddedStringsBytes)
        out.put(styleDataBytes)
        out.put(axmlBytes, restStart, restSize)

        return out.array()
    }

    private fun readUtf8String(data: ByteArray, offset: Int): String {
        var pos = offset
        // Skip UTF-16 length (1 or 2 bytes)
        val u16LenFirst = data[pos++].toInt() and 0xFF
        if ((u16LenFirst and 0x80) != 0) pos++

        // Read UTF-8 byte length (1 or 2 bytes)
        val u8LenFirst = data[pos++].toInt() and 0xFF
        val u8Len = if ((u8LenFirst and 0x80) != 0) {
            val u8LenSecond = data[pos++].toInt() and 0xFF
            ((u8LenFirst and 0x7F) shl 8) or u8LenSecond
        } else {
            u8LenFirst
        }
        return String(data, pos, u8Len, StandardCharsets.UTF_8)
    }

    private fun writeUtf8String(out: ByteArrayOutputStream, value: String) {
        val utf8Bytes = value.toByteArray(StandardCharsets.UTF_8)
        writeUtf8Length(out, value.length)
        writeUtf8Length(out, utf8Bytes.size)
        out.write(utf8Bytes)
        out.write(0)
    }

    private fun writeUtf8Length(out: ByteArrayOutputStream, length: Int) {
        if (length >= 0x80) {
            out.write(((length shr 8) and 0x7F) or 0x80)
            out.write(length and 0xFF)
        } else {
            out.write(length)
        }
    }

    private fun readUtf16String(data: ByteArray, offset: Int): String {
        var pos = offset
        val first = ((data[pos + 1].toInt() and 0xFF) shl 8) or (data[pos].toInt() and 0xFF)
        pos += 2
        val u16Len = if ((first and 0x8000) != 0) {
            val second = ((data[pos + 1].toInt() and 0xFF) shl 8) or (data[pos].toInt() and 0xFF)
            pos += 2
            ((first and 0x7FFF) shl 16) or second
        } else {
            first
        }
        return String(data, pos, u16Len * 2, StandardCharsets.UTF_16LE)
    }

    private fun writeUtf16String(out: ByteArrayOutputStream, value: String) {
        val u16Bytes = value.toByteArray(StandardCharsets.UTF_16LE)
        val len = value.length
        if (len >= 0x8000) {
            val high = ((len shr 16) and 0x7FFF) or 0x8000
            val low = len and 0xFFFF
            out.write(high and 0xFF)
            out.write((high shr 8) and 0xFF)
            out.write(low and 0xFF)
            out.write((low shr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
        out.write(u16Bytes)
        out.write(0)
        out.write(0)
    }
}
