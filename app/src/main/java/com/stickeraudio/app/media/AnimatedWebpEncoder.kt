package com.stickeraudio.app.media

import android.graphics.Bitmap
import android.os.Build
import java.io.ByteArrayOutputStream

/**
 * Crea un WebP animado (el formato de los stickers animados de WhatsApp) sin librerías nativas.
 *
 * Cada fotograma se codifica con el codificador WebP de Android (Bitmap.compress) y luego
 * se extraen sus chunks de imagen (ALPH + VP8, o VP8L) para meterlos en chunks ANMF
 * dentro de un contenedor RIFF/WEBP con VP8X + ANIM.
 *
 * Especificación: https://developers.google.com/speed/webp/docs/riff_container
 */
object AnimatedWebpEncoder {

    /**
     * @param frames fotogramas, todos del mismo tamaño
     * @param frameDurationMs duración de cada fotograma en milisegundos
     * @param quality calidad lossy 0..100
     */
    fun encode(frames: List<Bitmap>, frameDurationMs: Int, quality: Int): ByteArray {
        require(frames.isNotEmpty()) { "Sin fotogramas" }
        val width = frames[0].width
        val height = frames[0].height

        val body = ByteArrayOutputStream()

        // VP8X: indica animación + alfa y el tamaño del lienzo
        val vp8x = ByteArray(10)
        vp8x[0] = (0x02 or 0x10).toByte() // bit animación (0x02) y alfa (0x10)
        putUInt24(vp8x, 4, width - 1)
        putUInt24(vp8x, 7, height - 1)
        writeChunk(body, "VP8X", vp8x)

        // ANIM: color de fondo transparente, bucle infinito
        val anim = ByteArray(6) // 4 bytes de color (0 = transparente) + 2 bytes de repeticiones (0 = infinito)
        writeChunk(body, "ANIM", anim)

        val duration = frameDurationMs.coerceIn(8, 0xFFFFFF) // WhatsApp exige >= 8 ms
        for (frame in frames) {
            val imageChunks = encodeFrameChunks(frame, quality)
            val anmf = ByteArrayOutputStream()
            val header = ByteArray(16)
            putUInt24(header, 0, 0) // X / 2
            putUInt24(header, 3, 0) // Y / 2
            putUInt24(header, 6, frame.width - 1)
            putUInt24(header, 9, frame.height - 1)
            putUInt24(header, 12, duration)
            // bit1 = 1 -> no mezclar con el fotograma anterior; bit0 = 0 -> no desechar
            header[15] = 0x02
            anmf.write(header)
            anmf.write(imageChunks)
            writeChunk(body, "ANMF", anmf.toByteArray())
        }

        val out = ByteArrayOutputStream(body.size() + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32(body.size() + 4))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        body.writeTo(out)
        return out.toByteArray()
    }

    /** Codifica un Bitmap como WebP estático y devuelve sólo sus chunks de imagen (ALPH/VP8/VP8L). */
    private fun encodeFrameChunks(bitmap: Bitmap, quality: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP // en API < 30 es lossy si quality < 100
        }
        bitmap.compress(format, quality.coerceIn(0, 99), bos)
        val data = bos.toByteArray()

        check(data.size >= 12 &&
            String(data, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(data, 8, 4, Charsets.US_ASCII) == "WEBP") { "Salida WebP inesperada" }

        val result = ByteArrayOutputStream()
        var pos = 12
        while (pos + 8 <= data.size) {
            val fourcc = String(data, pos, 4, Charsets.US_ASCII)
            val size = readLe32(data, pos + 4)
            val padded = size + (size and 1)
            val end = minOf(pos + 8 + padded, data.size)
            when (fourcc) {
                "ALPH", "VP8 ", "VP8L" -> result.write(data, pos, end - pos)
                else -> Unit // VP8X, ICCP, EXIF, XMP... se descartan
            }
            pos += 8 + padded
        }
        check(result.size() > 0) { "No se encontró imagen en el WebP" }
        return result.toByteArray()
    }

    private fun writeChunk(out: ByteArrayOutputStream, fourcc: String, payload: ByteArray) {
        out.write(fourcc.toByteArray(Charsets.US_ASCII))
        out.write(le32(payload.size))
        out.write(payload)
        if (payload.size and 1 == 1) out.write(0) // relleno a tamaño par
    }

    private fun le32(v: Int) = byteArrayOf(
        (v and 0xFF).toByte(),
        (v shr 8 and 0xFF).toByte(),
        (v shr 16 and 0xFF).toByte(),
        (v shr 24 and 0xFF).toByte(),
    )

    private fun readLe32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun putUInt24(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = (v shr 8 and 0xFF).toByte()
        b[o + 2] = (v shr 16 and 0xFF).toByte()
    }
}
