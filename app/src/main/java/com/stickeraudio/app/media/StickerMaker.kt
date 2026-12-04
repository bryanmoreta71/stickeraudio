package com.stickeraudio.app.media

import android.content.Context
import android.net.Uri
import com.stickeraudio.app.data.Sticker
import com.stickeraudio.app.data.StickerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class MakeResult(val sticker: Sticker, val webpBytes: Int, val hadAudio: Boolean)

/** Convierte un tramo de video en un sticker animado (WebP) + su clip de audio. */
class StickerMaker(private val context: Context) {

    companion object {
        const val MAX_DURATION_MS = 8_000L        // WhatsApp admite hasta 10 s
        const val MAX_BYTES = 500 * 1024          // límite de WhatsApp para stickers animados
        private const val MAX_FRAMES = 60         // limita memoria (60 x 1 MB)
        private const val TARGET_FPS = 15
    }

    suspend fun make(
        uri: Uri,
        info: VideoInfo,
        startMs: Long,
        durationMs: Long,
        mode: CropMode,
        emoji: String,
        onProgress: (String, Float) -> Unit,
    ): MakeResult = withContext(Dispatchers.Default) {
        val repo = StickerRepository.get(context)
        val duration = durationMs.coerceIn(500, MAX_DURATION_MS)
        val frameCount = min(MAX_FRAMES, max(2, (duration * TARGET_FPS / 1000).toInt()))

        onProgress("Extrayendo fotogramas…", 0f)
        val frames = VideoFrameExtractor.extractFrames(
            context, uri, info, startMs, duration, frameCount, mode,
        ) { p -> onProgress("Extrayendo fotogramas…", p * 0.6f) }

        try {
            // Probar calidades / saltos de fotogramas hasta que quepa en 500 KB
            onProgress("Comprimiendo sticker…", 0.6f)
            val attempts = listOf(
                75 to 1, 60 to 1, 45 to 1, 35 to 1,
                60 to 2, 45 to 2, 30 to 2, 20 to 2,
                30 to 3, 15 to 3, 10 to 4,
            )
            var webp: ByteArray? = null
            for ((idx, attempt) in attempts.withIndex()) {
                val (quality, skip) = attempt
                val subset = frames.filterIndexed { i, _ -> i % skip == 0 }
                val frameMs = (duration.toDouble() / subset.size).roundToInt()
                val bytes = AnimatedWebpEncoder.encode(subset, frameMs, quality)
                onProgress("Comprimiendo sticker…", 0.6f + 0.3f * (idx + 1) / attempts.size)
                if (bytes.size <= MAX_BYTES) { webp = bytes; break }
            }
            checkNotNull(webp) { "No se pudo dejar el sticker por debajo de 500 KB. Prueba con un tramo más corto." }

            val id = UUID.randomUUID().toString().replace("-", "").take(16)
            File(repo.dir, "$id.webp").writeBytes(webp)

            onProgress("Recortando audio…", 0.92f)
            val audio = if (info.hasAudio) {
                runCatching {
                    AudioExtractor.extract(context, uri, startMs, duration, File(repo.dir, id))
                }.getOrNull()
            } else null

            val sticker = Sticker(id, emoji.ifBlank { "😀" }, audio?.name, System.currentTimeMillis())
            repo.add(sticker, frames.first())
            onProgress("¡Listo!", 1f)
            MakeResult(sticker, webp.size, audio != null)
        } finally {
            frames.distinct().forEach { it.recycle() }
        }
    }
}
