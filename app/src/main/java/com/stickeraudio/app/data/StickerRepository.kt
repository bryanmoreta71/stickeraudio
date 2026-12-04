package com.stickeraudio.app.data

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class Sticker(
    val id: String,
    val emoji: String,
    val audioFileName: String?,
    val createdAt: Long,
) {
    val webpFileName get() = "$id.webp"
}

data class PackState(
    val stickers: List<Sticker>,
    val version: Int,
)

/**
 * Guarda los stickers (WebP + audio) en almacenamiento interno y un índice JSON.
 * Hay un único paquete de stickers que se expone a WhatsApp.
 */
class StickerRepository private constructor(context: Context) {

    val dir: File = File(context.filesDir, "stickers").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val _state = MutableStateFlow(load())
    val state: StateFlow<PackState> = _state

    fun webpFile(s: Sticker) = File(dir, s.webpFileName)
    fun audioFile(s: Sticker) = s.audioFileName?.let { File(dir, it) }
    val trayFile get() = File(dir, TRAY_FILE)

    @Synchronized
    fun add(sticker: Sticker, firstFrame: Bitmap) {
        val list = _state.value.stickers + sticker
        if (list.size == 1 || !trayFile.exists()) writeTray(firstFrame)
        save(PackState(list, _state.value.version + 1))
    }

    @Synchronized
    fun delete(sticker: Sticker) {
        webpFile(sticker).delete()
        audioFile(sticker)?.delete()
        save(PackState(_state.value.stickers.filterNot { it.id == sticker.id }, _state.value.version + 1))
    }

    fun find(id: String) = _state.value.stickers.firstOrNull { it.id == id }

    /** Icono de la bandeja: PNG 96x96, < 50 KB. */
    private fun writeTray(bitmap: Bitmap) {
        val tray = Bitmap.createScaledBitmap(bitmap, 96, 96, true)
        FileOutputStream(trayFile).use { tray.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (tray !== bitmap) tray.recycle()
    }

    private fun load(): PackState {
        if (!indexFile.exists()) return PackState(emptyList(), 1)
        return runCatching {
            val json = JSONObject(indexFile.readText())
            val arr = json.getJSONArray("stickers")
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Sticker(
                    id = o.getString("id"),
                    emoji = o.optString("emoji", "😀"),
                    audioFileName = o.optString("audio").takeIf { it.isNotEmpty() },
                    createdAt = o.optLong("createdAt"),
                )
            }.filter { File(dir, it.webpFileName).exists() }
            PackState(list, json.optInt("version", 1))
        }.getOrElse { PackState(emptyList(), 1) }
    }

    private fun save(state: PackState) {
        val arr = JSONArray()
        state.stickers.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("emoji", it.emoji)
                put("audio", it.audioFileName ?: "")
                put("createdAt", it.createdAt)
            })
        }
        val json = JSONObject().put("version", state.version).put("stickers", arr)
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(indexFile)
        _state.value = state
    }

    companion object {
        const val PACK_ID = "stickers_con_audio"
        const val PACK_NAME = "Stickers con audio"
        const val PACK_PUBLISHER = "Sticker Audio"
        const val TRAY_FILE = "tray.png"
        const val MIN_STICKERS = 3   // mínimo que exige WhatsApp por paquete
        const val MAX_STICKERS = 30  // máximo por paquete

        @Volatile private var instance: StickerRepository? = null
        fun get(context: Context): StickerRepository =
            instance ?: synchronized(this) {
                instance ?: StickerRepository(context.applicationContext).also { instance = it }
            }
    }
}
