package io.github.starglower.meowersip.data

import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.LineEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ClipVoicemailPlayer(private val scope: CoroutineScope) : VoicemailPlayer {
    private val _state = MutableStateFlow(VoicemailPlayer.State())
    override val state: StateFlow<VoicemailPlayer.State> = _state.asStateFlow()
    private var clip: Clip? = null

    override val position get() = ((clip?.microsecondPosition ?: 0) / 1000).toInt()
    override val progress get() = clip?.takeIf { it.frameLength > 0 }?.let { it.framePosition.toFloat() / it.frameLength } ?: 0f

    override fun play(data: ByteArray, id: String): Boolean {
        stop()
        return try {
            val new = AudioSystem.getClip()
            new.open(AudioSystem.getAudioInputStream(data.inputStream()))
            new.addLineListener { event ->
                // Also comes when pausing; only at the end is there nothing left.
                if (event.type == LineEvent.Type.STOP && new.framePosition >= new.frameLength) scope.launch { ended(new) }
            }
            clip = new
            _state.value = VoicemailPlayer.State(id)
            resume()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun ended(ended: Clip) {
        if (clip !== ended) return
        ended.framePosition = 0
        _state.update { it.copy(isPlaying = false, moves = it.moves + 1) }
    }

    override fun togglePause() = if (_state.value.isPlaying) pause() else resume()

    private fun resume() {
        clip?.start()
        _state.update { it.copy(isPlaying = clip != null) }
    }

    private fun pause() {
        clip?.stop()
        _state.update { it.copy(isPlaying = false) }
    }

    override fun seek(fraction: Float) {
        val clip = clip ?: return
        clip.framePosition = (clip.frameLength * fraction.coerceIn(0f, 0.999f)).toInt()
        _state.update { it.copy(moves = it.moves + 1) }
    }

    override fun stop() {
        val old = clip ?: return
        clip = null
        old.close()
        _state.value = VoicemailPlayer.State()
    }
}
