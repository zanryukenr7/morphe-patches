/*
 * Lossless PNG size reduction: drops the ancillary chunks that only carry metadata
 * (text comments, timestamps) and keeps every chunk needed to decode the image.
 *
 * Only java.io and java.util are used, so the code passes the Android API check.
 */

package app.black9cloud.patches.util

import java.io.DataInputStream
import java.io.EOFException
import java.io.File

internal object PngChunkStripper {
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    /**
     * Chunks that are safe to remove: they are ancillary (lowercase first letter), not needed to
     * decode the pixels and not part of the image data.
     */
    private val REMOVABLE_CHUNKS = setOf(
        "tEXt", // Textual data, such as the software that wrote the file.
        "zTXt", // Compressed textual data.
        "iTXt", // International textual data.
        "tIME", // Last modification time.
        "eXIf", // Camera metadata.
    )

    /**
     * Rewrites [file] without its metadata chunks, if it has any and is a PNG.
     *
     * @return The number of bytes the file shrunk by, or 0 if the file was left as it is.
     */
    fun strip(file: File): Long {
        if (!file.isFile || file.length() < PNG_SIGNATURE.size + 12) return 0

        val original = file.readBytes()
        if (!original.copyOfRange(0, PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE)) return 0

        val output = mutableListOf<Byte>()
        output.addAll(PNG_SIGNATURE.toList())

        var index = PNG_SIGNATURE.size
        var sawIend = false

        while (index + 12 <= original.size) {
            val length = readInt(original, index)
            val type = String(original, index + 4, 4, Charsets.US_ASCII)
            val chunkEnd = index + 12L + length

            if (length < 0 || chunkEnd > original.size) {
                // Truncated or corrupt chunk: keep the file as it is.
                return 0
            }

            if (type !in REMOVABLE_CHUNKS) {
                for (i in index until chunkEnd.toInt()) {
                    output += original[i]
                }
            }

            index = chunkEnd.toInt()

            if (type == "IEND") {
                sawIend = true
                break
            }
        }

        if (!sawIend || output.size == original.size) return 0

        val stripped = output.toByteArray()
        file.writeBytes(stripped)

        return (original.size - stripped.size).toLong()
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
}
