package com.stickeraudio.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CropMode { FIT, FILL }

data class VideoInfo(val durationMs: Long, val width: Int, val height: Int, val hasAudio: Boolean)

/** Saca fotogramas de un video y los convierte a 512x512 (tamaño obligatorio de WhatsApp). */
object VideoFrameExtractor {

    const val STICKER_SIZE = 512

    fun readInfo(context: Context, uri: Uri): VideoInfo {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) { val t = w; w = h; h = t }
            val hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            return VideoInfo(duration, w, h, hasAudio)
        } finally {
            r.release()
        }
    }

    /**
     * Extrae [count] fotogramas equiespaciados entre [startMs] y [startMs] + [durationMs].
     * Usa varios MediaMetadataRetriever en paralelo para ir más rápido.
     */
    suspend fun extractFrames(
        context: Context,
        uri: Uri,
        info: VideoInfo,
        startMs: Long,
        durationMs: Long,
        count: Int,
        mode: CropMode,
        onProgress: (Float) -> Unit,
    ): List<Bitmap> = withContext(Dispatchers.Default) {
        val step = durationMs.toDouble() / count
        val times = List(count) { i -> ((startMs + i * step) * 1000).toLong() }

        // Tamaño al que pedimos el fotograma (manteniendo proporción)
        val vw = max(info.width, 1)
        val vh = max(info.height, 1)
        val scale = if (mode == CropMode.FILL) {
            STICKER_SIZE.toFloat() / min(vw, vh)
        } else {
            STICKER_SIZE.toFloat() / max(vw, vh)
        }
        val reqW = max(1, (vw * scale).roundToInt())
        val reqH = max(1, (vh * scale).roundToInt())

        val workers = 3
        var done = 0
        val lock = Any()
        val result = arrayOfNulls<Bitmap>(count)

        coroutineScope {
            (0 until workers).map { w ->
                async(Dispatchers.IO) {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(context, uri)
                        var i = w
                        var last: Bitmap? = null
                        while (i < count) {
                            ensureActive()
                            val raw = r.getScaledFrameAtTime(
                                times[i],
                                MediaMetadataRetriever.OPTION_CLOSEST,
                                reqW, reqH,
                            ) ?: r.getFrameAtTime(times[i], MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            val frame = if (raw != null) {
                                toSticker(raw, mode).also { raw.recycle() }
                            } else {
                                last // si falla, repetimos el anterior
                            }
                            if (frame != null) {
                                result[i] = frame
                                last = frame
                            }
                            synchronized(lock) {
                                done++
                                onProgress(done.toFloat() / count)
                            }
                            i += workers
                        }
                    } finally {
                        r.release()
                    }
                }
            }.awaitAll()
        }

        // Rellenar huecos (fotogramas que no se pudieron leer) con el vecino
        val frames = ArrayList<Bitmap>(count)
        var prev: Bitmap? = null
        for (b in result) {
            val f = b ?: prev
            if (f != null) { frames.add(f); prev = f }
        }
        if (frames.isEmpty()) error("No se pudieron leer fotogramas del video")
        frames
    }

    /** Coloca el fotograma en un lienzo 512x512 (transparente en modo FIT). */
    fun toSticker(src: Bitmap, mode: CropMode): Bitmap {
        val size = STICKER_SIZE
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.TRANSPARENT)
        val s = if (mode == CropMode.FILL) {
            max(size.toFloat() / src.width, size.toFloat() / src.height)
        } else {
            min(size.toFloat() / src.width, size.toFloat() / src.height)
        }
        val m = Matrix().apply {
            postScale(s, s)
            postTranslate((size - src.width * s) / 2f, (size - src.height * s) / 2f)
        }
        canvas.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }
}
