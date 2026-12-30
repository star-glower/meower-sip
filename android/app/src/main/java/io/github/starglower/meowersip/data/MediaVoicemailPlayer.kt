package io.github.starglower.meowersip.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class MediaVoicemailPlayer(context: Context) : VoicemailPlayer {
    private val _state = MutableStateFlow(VoicemailPlayer.State())
    override val state: StateFlow<VoicemailPlayer.State> = _state.asStateFlow()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val speech = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(speech)
        .setOnAudioFocusChangeListener { if (it < 0) pause() }
        .build()
    private var player: MediaPlayer? = null

    override val position get() = player?.currentPosition ?: 0
    override val progress get() = player?.takeIf { it.duration > 0 }?.let { it.currentPosition.toFloat() / it.duration } ?: 0f

    override fun play(data: ByteArray, id: String): Boolean {
        stop()
        val new = MediaPlayer()
        return try {
            new.setAudioAttributes(speech)
            new.setDataSource(Recording(data))
            new.prepare()
            new.setOnCompletionListener { ended ->
                ended.seekTo(0)
                audio.abandonAudioFocusRequest(focus)
                _state.update { it.copy(isPlaying = false, moves = it.moves + 1) }
            }
            player = new
            _state.value = VoicemailPlayer.State(id)
            resume()
            true
        } catch (_: Exception) {
            new.release()
            false
        }
    }

    override fun togglePause() = if (_state.value.isPlaying) pause() else resume()

    private fun resume() {
        audio.requestAudioFocus(focus)
        player?.start()
        _state.update { it.copy(isPlaying = player != null) }
    }

    private fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        audio.abandonAudioFocusRequest(focus)
        _state.update { it.copy(isPlaying = false) }
    }

    override fun seek(fraction: Float) {
        val player = player ?: return
        player.seekTo((player.duration * fraction.coerceIn(0f, 0.999f)).toLong(), MediaPlayer.SEEK_CLOSEST)
        _state.update { it.copy(moves = it.moves + 1) }
    }

    override fun stop() {
        val old = player ?: return
        player = null
        old.release()
        audio.abandonAudioFocusRequest(focus)
        _state.value = VoicemailPlayer.State()
    }

    private class Recording(private val data: ByteArray) : MediaDataSource() {
        override fun getSize() = data.size.toLong()
        override fun close() {}
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(size, data.size - position.toInt())
            data.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }
    }
}
