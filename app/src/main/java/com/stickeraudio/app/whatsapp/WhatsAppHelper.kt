package com.stickeraudio.app.whatsapp

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import com.stickeraudio.app.data.StickerRepository
import java.io.File

object WhatsAppHelper {
    const val WA = "com.whatsapp"
    const val WA_BUSINESS = "com.whatsapp.w4b"
    private const val ADD_PACK_ACTION = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    fun installedPackage(context: Context): String? = when {
        isInstalled(context, WA) -> WA
        isInstalled(context, WA_BUSINESS) -> WA_BUSINESS
        else -> null
    }

    /** Lanza el diálogo de WhatsApp "Añadir paquete de stickers". */
    fun addPackIntent(pkg: String?): Intent = Intent(ADD_PACK_ACTION).apply {
        putExtra("sticker_pack_id", StickerRepository.PACK_ID)
        putExtra("sticker_pack_authority", StickerContentProvider.AUTHORITY)
        putExtra("sticker_pack_name", StickerRepository.PACK_NAME)
        if (pkg != null) setPackage(pkg)
    }

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** Envía un archivo (audio o sticker) a WhatsApp; si no está, abre el selector del sistema. */
    fun shareFiles(activity: Activity, files: List<File>, mime: String) {
        val uris = ArrayList(files.map { uriFor(activity, it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.type = mime
        intent.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        val pkg = installedPackage(activity)
        try {
            if (pkg != null) activity.startActivity(Intent(intent).setPackage(pkg))
            else activity.startActivity(Intent.createChooser(intent, "Compartir"))
        } catch (_: ActivityNotFoundException) {
            activity.startActivity(Intent.createChooser(intent, "Compartir"))
        }
    }
}
