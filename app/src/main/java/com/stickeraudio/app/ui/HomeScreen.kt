package com.stickeraudio.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import com.stickeraudio.app.data.Sticker
import com.stickeraudio.app.data.StickerRepository
import com.stickeraudio.app.whatsapp.WhatsAppHelper
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, imageLoader: ImageLoader, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val activity = context as Activity
    val pack by vm.pack.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Sticker?>(null) }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.openVideo(uri)
    }
    val addPack = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_CANCELED) {
            val err = res.data?.getStringExtra("validation_error")
            if (err != null) vm.showMessage("WhatsApp rechazó el paquete: $err")
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Stickers con audio") }) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    pickVideo.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.VideoOnly,
                        ),
                    )
                },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Desde video") },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(pad),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PackCard(
                    count = pack.stickers.size,
                    onAdd = {
                        val pkg = WhatsAppHelper.installedPackage(context)
                        if (pkg == null) {
                            vm.showMessage("WhatsApp no está instalado")
                        } else {
                            try {
                                addPack.launch(WhatsAppHelper.addPackIntent(pkg))
                            } catch (_: ActivityNotFoundException) {
                                vm.showMessage("Tu versión de WhatsApp no admite añadir paquetes")
                            }
                        }
                    },
                )
            }
            if (pack.stickers.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Aún no tienes stickers.\nPulsa «Desde video», elige un tramo y se creará " +
                            "el sticker animado con su audio.",
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(pack.stickers.reversed(), key = { it.id }) { s ->
                StickerTile(s, vm.webpFile(s), imageLoader) { selected = s }
            }
        }
    }

    selected?.let { s ->
        StickerDialog(
            sticker = s,
            webp = vm.webpFile(s),
            audio = vm.audioFile(s),
            imageLoader = imageLoader,
            onDismiss = { selected = null },
            onSendAudio = { f -> WhatsAppHelper.shareFiles(activity, listOf(f), "audio/*") },
            onShareSticker = { WhatsAppHelper.shareFiles(activity, listOf(vm.webpFile(s)), "image/webp") },
            onDelete = { vm.delete(s); selected = null },
        )
    }
}

@Composable
private fun PackCard(count: Int, onAdd: () -> Unit) {
    val ready = count >= StickerRepository.MIN_STICKERS
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(StickerRepository.PACK_NAME, style = MaterialTheme.typography.titleMedium)
            Text(
                if (ready) "$count stickers · listo para WhatsApp"
                else "$count / ${StickerRepository.MIN_STICKERS} stickers — WhatsApp pide al menos 3 por paquete",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onAdd, enabled = ready) { Text("Añadir / actualizar en WhatsApp") }
        }
    }
}

@Composable
private fun StickerTile(s: Sticker, file: File, imageLoader: ImageLoader, onClick: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14000000))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(model = file, imageLoader = imageLoader, contentDescription = s.emoji, modifier = Modifier.fillMaxSize())
        if (s.audioFileName != null) {
            Icon(
                Icons.Default.MusicNote, contentDescription = "Con audio",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(Color(0xFF25D366), CircleShape)
                    .padding(3.dp),
            )
        }
    }
}

@Composable
private fun StickerDialog(
    sticker: Sticker,
    webp: File,
    audio: File?,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onSendAudio: (File) -> Unit,
    onShareSticker: () -> Unit,
    onDelete: () -> Unit,
) {
    // Reproduce el audio al abrir, como si el sticker "sonara"
    val player = remember(audio) {
        audio?.let { f -> runCatching { MediaPlayer().apply { setDataSource(f.absolutePath); prepare() } }.getOrNull() }
    }
    DisposableEffect(player) {
        player?.start()
        onDispose { player?.release() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sticker ${sticker.emoji}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AsyncImage(
                    model = webp, imageLoader = imageLoader, contentDescription = null,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
                Text("${webp.length() / 1024} KB" + if (audio == null) " · sin audio" else " · con audio")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (player != null) {
                        FilledTonalButton(onClick = { player.seekTo(0); player.start() }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null); Text("Oír")
                        }
                    }
                    if (audio != null) {
                        FilledTonalButton(onClick = { onSendAudio(audio) }) {
                            Icon(Icons.Default.Send, contentDescription = null); Text("Audio")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onShareSticker) {
                        Icon(Icons.Default.Share, contentDescription = null); Text("Sticker")
                    }
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = null); Text("Borrar")
                    }
                }
                Text(
                    "Consejo: en WhatsApp envía el sticker y justo después el audio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
