package com.stickeraudio.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stickeraudio.app.data.PackState
import com.stickeraudio.app.data.Sticker
import com.stickeraudio.app.data.StickerRepository
import com.stickeraudio.app.media.CropMode
import com.stickeraudio.app.media.StickerMaker
import com.stickeraudio.app.media.VideoFrameExtractor
import com.stickeraudio.app.media.VideoInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EditorState(
    val uri: Uri,
    val info: VideoInfo? = null,
    val startMs: Long = 0,
    val endMs: Long = 0,
    val mode: CropMode = CropMode.FIT,
    val emoji: String = "😂",
    val working: Boolean = false,
    val progressText: String = "",
    val progress: Float = 0f,
    val error: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = StickerRepository.get(app)
    private val maker = StickerMaker(app)

    val pack: StateFlow<PackState> = repo.state

    private val _editor = MutableStateFlow<EditorState?>(null)
    val editor: StateFlow<EditorState?> = _editor

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private var job: Job? = null

    fun openVideo(uri: Uri) {
        if (pack.value.stickers.size >= StickerRepository.MAX_STICKERS) {
            _message.value = "El paquete ya tiene ${StickerRepository.MAX_STICKERS} stickers (máximo de WhatsApp). Borra alguno primero."
            return
        }
        _editor.value = EditorState(uri)
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching { VideoFrameExtractor.readInfo(getApplication(), uri) }.getOrNull()
            }
            if (info == null || info.durationMs <= 0) {
                _editor.value = null
                _message.value = "No se pudo leer el video"
                return@launch
            }
            _editor.update {
                it?.copy(info = info, startMs = 0, endMs = minOf(info.durationMs, 5_000))
            }
            if (!info.hasAudio) _message.value = "Este video no tiene audio: el sticker se creará sin sonido."
        }
    }

    fun setRange(start: Long, end: Long) = _editor.update { s ->
        if (s == null) return@update null
        var st = start
        var en = end
        if (en - st > StickerMaker.MAX_DURATION_MS) {
            // mover el extremo que no se está arrastrando
            if (st != s.startMs) en = st + StickerMaker.MAX_DURATION_MS else st = en - StickerMaker.MAX_DURATION_MS
        }
        if (en - st < 500) en = st + 500
        val dur = s.info?.durationMs ?: en
        s.copy(startMs = st.coerceAtLeast(0), endMs = en.coerceAtMost(dur))
    }

    fun setMode(mode: CropMode) = _editor.update { it?.copy(mode = mode) }
    fun setEmoji(e: String) = _editor.update { it?.copy(emoji = e.take(8)) }

    fun closeEditor() {
        job?.cancel()
        _editor.value = null
    }

    fun create() {
        val s = _editor.value ?: return
        val info = s.info ?: return
        if (s.working) return
        _editor.update { it?.copy(working = true, error = null) }
        job = viewModelScope.launch {
            try {
                val res = maker.make(
                    s.uri, info, s.startMs, s.endMs - s.startMs, s.mode, s.emoji,
                ) { text, p -> _editor.update { it?.copy(progressText = text, progress = p) } }
                _editor.value = null
                _message.value = buildString {
                    append("Sticker creado (${res.webpBytes / 1024} KB)")
                    if (!res.hadAudio) append(" · sin audio")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                _editor.update { it?.copy(working = false, error = e.message ?: e.toString()) }
            }
        }
    }

    fun delete(sticker: Sticker) = viewModelScope.launch(Dispatchers.IO) { repo.delete(sticker) }

    fun webpFile(s: Sticker) = repo.webpFile(s)
    fun audioFile(s: Sticker) = repo.audioFile(s)

    fun showMessage(m: String) { _message.value = m }
    fun consumeMessage() { _message.value = null }
}
