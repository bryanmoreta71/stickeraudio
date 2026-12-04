package com.stickeraudio.app.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Recorta la pista de audio del video en el rango elegido, SIN recodificar
 * (copia directa de las muestras), así es rápido y no pierde calidad.
 */
object AudioExtractor {

    /**
     * @return el archivo creado (.m4a para AAC, .webm para Opus/Vorbis) o null si el video no tiene audio
     *         o su códec no se puede guardar en un contenedor compatible.
     */
    @SuppressLint("WrongConstant")
    fun extract(context: Context, uri: Uri, startMs: Long, durationMs: Long, outBase: File): File? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i; format = f; break
                }
            }
            if (track < 0 || format == null) return null

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val (muxFormat, ext) = when (mime) {
                MediaFormat.MIMETYPE_AUDIO_AAC -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 to "m4a"
                MediaFormat.MIMETYPE_AUDIO_AMR_NB,
                MediaFormat.MIMETYPE_AUDIO_AMR_WB -> MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP to "3gp"
                MediaFormat.MIMETYPE_AUDIO_OPUS,
                MediaFormat.MIMETYPE_AUDIO_VORBIS -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM to "webm"
                else -> return null
            }

            extractor.selectTrack(track)
            val startUs = startMs * 1000
            val endUs = (startMs + durationMs) * 1000
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val outFile = File(outBase.parentFile, "${outBase.name}.$ext")
            val muxer = MediaMuxer(outFile.absolutePath, muxFormat)
            val outTrack = muxer.addTrack(format)
            muxer.start()

            val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 256 * 1024
            val buffer = ByteBuffer.allocate(maxSize)
            val info = MediaCodec.BufferInfo()
            var firstPts = -1L
            var written = 0

            while (true) {
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                val pts = extractor.sampleTime
                if (pts > endUs) break
                if (pts >= startUs - 50_000) { // pequeño margen para no perder el inicio
                    if (firstPts < 0) firstPts = pts
                    info.presentationTimeUs = pts - firstPts
                    info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(outTrack, buffer, info)
                    written++
                }
                extractor.advance()
            }
            if (written == 0) {
                runCatching { muxer.release() } // stop() falla sin muestras
                outFile.delete()
                return null
            }
            muxer.stop()
            muxer.release()
            return outFile
        } finally {
            extractor.release()
        }
    }
}
