package com.stickeraudio.app.ui

import android.media.MediaPlayer
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.stickeraudio.app.media.CropMode
import com.stickeraudio.app.media.StickerMaker
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(state: EditorState, vm: MainViewModel) {
    BackHandler { vm.closeEditor() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nuevo sticker") },
                navigationIcon = {
                    IconButton(onClick = { vm.closeEditor() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
                    }
                },
            )
        },
    ) { pad ->
        val info = state.info
        if (info == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Vista previa cuadrada que reproduce en bucle el tramo elegido (con sonido)
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF202020)),
                contentAlignment = Alignment.Center,
            ) {
                LoopingVideo(state)
            }

            Text(
                "Tramo: ${fmt(state.startMs)} – ${fmt(state.endMs)}  (${fmt(state.endMs - state.startMs)})",
                style = MaterialTheme.typography.bodyMedium,
            )
            RangeSlider(
                value = state.startMs.toFloat()..state.endMs.toFloat(),
                onValueChange = { r -> vm.setRange(r.start.toLong(), r.endInclusive.toLong()) },
                valueRange = 0f..info.durationMs.toFloat(),
                enabled = !state.working,
            )
            Text(
                "Máximo ${StickerMaker.MAX_DURATION_MS / 1000} s. Cuanto más corto, mejor calidad.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Encuadre", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.mode == CropMode.FIT,
                    onClick = { vm.setMode(CropMode.FIT) },
                    label = { Text("Ajustar (bordes transparentes)") },
                )
                FilterChip(
                    selected = state.mode == CropMode.FILL,
                    onClick = { vm.setMode(CropMode.FILL) },
                    label = { Text("Recortar") },
                )
            }

            OutlinedTextField(
                value = state.emoji,
                onValueChange = vm::setEmoji,
                label = { Text("Emoji del sticker") },
                singleLine = true,
                enabled = !state.working,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!info.hasAudio) {
                Text("⚠️ Este video no tiene audio.", color = MaterialTheme.colorScheme.error)
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (state.working) {
                Text(state.progressText)
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            } else {
                Button(onClick = vm::create, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text("Crear sticker con audio")
                }
            }
        }
    }
}

@Composable
private fun LoopingVideo(state: EditorState) {
    val start by rememberUpdatedState(state.startMs)
    val end by rememberUpdatedState(state.endMs)
    var view by remember { mutableStateOf<VideoView?>(null) }
    var prepared by remember { mutableStateOf(false) }

    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                setOnPreparedListener { mp: MediaPlayer ->
                    mp.isLooping = false
                    prepared = true
                    mp.seekTo(start.toInt())
                    this.start()
                }
                setOnCompletionListener { seekTo(start.toInt()); this.start() }
                setVideoURI(state.uri)
                view = this
            }
        },
        onRelease = { it.stopPlayback() },
    )

    // Al mover el rango, volver al inicio del tramo
    LaunchedEffect(state.startMs, prepared) {
        if (prepared) view?.seekTo(state.startMs.toInt())
    }
    // Repetir el tramo en bucle
    LaunchedEffect(prepared) {
        while (prepared) {
            val v = view
            if (v != null && v.currentPosition >= end) {
                v.seekTo(start.toInt())
                if (!v.isPlaying) v.start()
            }
            delay(50)
        }
    }
}

private fun fmt(ms: Long): String =
    String.format(Locale.getDefault(), "%d:%04.1f", ms / 60_000, (ms % 60_000) / 1000f)
