package com.stickeraudio.app.whatsapp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.stickeraudio.app.BuildConfig
import com.stickeraudio.app.data.StickerRepository
import java.io.File
import java.io.FileNotFoundException

/**
 * Proveedor que WhatsApp consulta para leer nuestro paquete de stickers.
 * Sigue el contrato del ejemplo oficial de WhatsApp (github.com/WhatsApp/stickers).
 */
class StickerContentProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = BuildConfig.STICKER_AUTHORITY

        private const val METADATA = "metadata"
        private const val STICKERS = "stickers"
        private const val STICKERS_ASSET = "stickers_asset"

        private const val MATCH_ALL_PACKS = 1
        private const val MATCH_ONE_PACK = 2
        private const val MATCH_STICKERS = 3
        private const val MATCH_ASSET = 4

        // Columnas que espera WhatsApp
        const val STICKER_PACK_IDENTIFIER = "sticker_pack_identifier"
        const val STICKER_PACK_NAME = "sticker_pack_name"
        const val STICKER_PACK_PUBLISHER = "sticker_pack_publisher"
        const val STICKER_PACK_ICON = "sticker_pack_icon"
        const val ANDROID_PLAY_STORE_LINK = "android_play_store_link"
        const val IOS_APP_STORE_LINK = "ios_app_download_link"
        const val PUBLISHER_EMAIL = "sticker_pack_publisher_email"
        const val PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
        const val PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy_website"
        const val LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement_website"
        const val IMAGE_DATA_VERSION = "image_data_version"
        const val AVOID_CACHE = "whatsapp_will_not_cache_stickers"
        const val ANIMATED_STICKER_PACK = "animated_sticker_pack"

        const val STICKER_FILE_NAME = "sticker_file_name"
        const val STICKER_FILE_EMOJI = "sticker_emoji"
        const val STICKER_ACCESSIBILITY_TEXT = "sticker_accessibility_text"
    }

    private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
        addURI(AUTHORITY, METADATA, MATCH_ALL_PACKS)
        addURI(AUTHORITY, "$METADATA/*", MATCH_ONE_PACK)
        addURI(AUTHORITY, "$STICKERS/*", MATCH_STICKERS)
        addURI(AUTHORITY, "$STICKERS_ASSET/*/*", MATCH_ASSET)
    }

    private val repo get() = StickerRepository.get(context!!)

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor = when (matcher.match(uri)) {
        MATCH_ALL_PACKS -> packCursor(uri)
        MATCH_ONE_PACK -> if (uri.lastPathSegment == StickerRepository.PACK_ID) packCursor(uri) else emptyPack(uri)
        MATCH_STICKERS -> stickersCursor(uri)
        else -> throw IllegalArgumentException("URI desconocida: $uri")
    }

    private fun packColumns() = arrayOf(
        STICKER_PACK_IDENTIFIER, STICKER_PACK_NAME, STICKER_PACK_PUBLISHER, STICKER_PACK_ICON,
        ANDROID_PLAY_STORE_LINK, IOS_APP_STORE_LINK, PUBLISHER_EMAIL, PUBLISHER_WEBSITE,
        PRIVACY_POLICY_WEBSITE, LICENSE_AGREEMENT_WEBSITE, IMAGE_DATA_VERSION, AVOID_CACHE,
        ANIMATED_STICKER_PACK,
    )

    private fun emptyPack(uri: Uri) = MatrixCursor(packColumns()).apply {
        setNotificationUri(context!!.contentResolver, uri)
    }

    private fun packCursor(uri: Uri): Cursor {
        val state = repo.state.value
        val cursor = MatrixCursor(packColumns())
        cursor.addRow(arrayOf<Any?>(
            StickerRepository.PACK_ID,
            StickerRepository.PACK_NAME,
            StickerRepository.PACK_PUBLISHER,
            StickerRepository.TRAY_FILE,
            "", "", "", "", "", "",
            state.version.toString(),
            0,  // dejamos que WhatsApp cachee; cambiamos image_data_version al modificar
            1,  // paquete animado
        ))
        cursor.setNotificationUri(context!!.contentResolver, uri)
        return cursor
    }

    private fun stickersCursor(uri: Uri): Cursor {
        val cursor = MatrixCursor(arrayOf(STICKER_FILE_NAME, STICKER_FILE_EMOJI, STICKER_ACCESSIBILITY_TEXT))
        if (uri.lastPathSegment == StickerRepository.PACK_ID) {
            repo.state.value.stickers.take(StickerRepository.MAX_STICKERS).forEach {
                cursor.addRow(arrayOf(it.webpFileName, it.emoji, "Sticker animado ${it.emoji}"))
            }
        }
        cursor.setNotificationUri(context!!.contentResolver, uri)
        return cursor
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        if (matcher.match(uri) != MATCH_ASSET) throw FileNotFoundException("URI no válida: $uri")
        val segments = uri.pathSegments
        val packId = segments[segments.size - 2]
        val fileName = segments.last()
        if (packId != StickerRepository.PACK_ID) throw FileNotFoundException("Paquete desconocido")

        // Sólo servimos archivos del paquete (evita path traversal)
        val allowed = fileName == StickerRepository.TRAY_FILE ||
            repo.state.value.stickers.any { it.webpFileName == fileName }
        if (!allowed) throw FileNotFoundException("Archivo no encontrado: $fileName")

        val file = File(repo.dir, fileName)
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        MATCH_ALL_PACKS -> "vnd.android.cursor.dir/vnd.$AUTHORITY.$METADATA"
        MATCH_ONE_PACK -> "vnd.android.cursor.item/vnd.$AUTHORITY.$METADATA"
        MATCH_STICKERS -> "vnd.android.cursor.dir/vnd.$AUTHORITY.$STICKERS"
        MATCH_ASSET -> if (uri.lastPathSegment?.endsWith(".png") == true) "image/png" else "image/webp"
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
