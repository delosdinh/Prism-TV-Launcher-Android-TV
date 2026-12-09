package com.prismtv.launcher.home

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Reads the JPEG pictures out of a motion-JPEG stream (multipart/x-mixed-replace), as Home Assistant's
 * camera_proxy_stream sends for cameras that don't stream video. Each part says its Content-Length;
 * a part that doesn't is read from the picture's start marker to its end marker.
 */
class MjpegReader(input: InputStream, private val maxFrame: Int = 8 * 1024 * 1024) {
    private val input = if (input is java.io.BufferedInputStream) input else java.io.BufferedInputStream(input, 64 * 1024)

    /** The next picture, or null at the end of the stream. */
    fun next(): ByteArray? {
        var length = -1
        // Part headers: skip the boundary line and read Content-Length; a blank line ends them.
        var sawHeader = false
        while (true) {
            val line = readLine() ?: return null
            if (line.isEmpty()) {
                if (sawHeader) break else continue
            }
            if (line.startsWith("--")) {
                sawHeader = true
                continue
            }
            val colon = line.indexOf(':')
            if (colon > 0) {
                sawHeader = true
                if (line.substring(0, colon).trim().equals("content-length", ignoreCase = true)) {
                    length = line.substring(colon + 1).trim().toIntOrNull() ?: -1
                }
                continue
            }
            // Not a header: some cameras send pictures with no part headers at all.
            return null
        }
        if (length in 1..maxFrame) {
            val frame = ByteArray(length)
            var off = 0
            while (off < length) {
                val n = input.read(frame, off, length - off)
                if (n < 0) return null
                off += n
            }
            return frame
        }
        return readByMarkers()
    }

    /** From FF D8 (start of image) to FF D9 (end of image). */
    private fun readByMarkers(): ByteArray? {
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (prev == 0xFF && b == 0xD8) break
            prev = b
        }
        val out = ByteArrayOutputStream(256 * 1024)
        out.write(0xFF)
        out.write(0xD8)
        prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            if (prev == 0xFF && b == 0xD9) return out.toByteArray()
            if (out.size() > maxFrame) throw IOException("Camera picture too large")
            prev = b
        }
    }

    private fun readLine(): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 4096) throw IOException("Camera stream isn't motion JPEG")
        }
    }
}
