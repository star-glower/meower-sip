package io.github.starglower.meowersip.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import io.github.starglower.meowersip.core.ScriptAddress
import io.github.starglower.meowersip.core.VoicemailMessage
import io.github.starglower.meowersip.core.VoicemailPayload
import io.github.starglower.meowersip.core.Waveform
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The mailbox as a list: what is in it, playing a message, and deleting. */
class VoicemailBox(
    context: Context,
    scope: CoroutineScope,
    private val store: Store,
    private val diagnostics: Diagnostics,
) {
    data class State(
        val isSetUp: Boolean = false,
        val messages: List<VoicemailMessage> = emptyList(),
        val problem: ServerProblem? = null,
        val isLoading: Boolean = false,
        val waveforms: Map<String, List<Float>> = emptyMap(),
    )

    /** Which mailbox the list belongs to, so another account never sees it. */
    private data class Owner(val isDemo: Boolean, val box: String, val address: String)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    val player = VoicemailPlayer(context)
    private var owner = ownerNow(store.now)
    private val recordings = mutableMapOf<String, ByteArray>()

    init {
        scope.launch {
            store.state.map(::ownerNow).distinctUntilChanged().collect { now ->
                owner = now
                player.stop()
                recordings.clear()
                _state.value = State(isSetUp = now.isDemo || now.address.isNotEmpty())
            }
        }
    }

    private fun ownerNow(state: Store.State) =
        Owner(state.isDemo, state.account?.username.orEmpty(), state.settings.voicemailAddress)

    suspend fun refresh() {
        val asked = owner
        if (asked.isDemo) {
            if (_state.value.messages.isEmpty()) _state.update { it.copy(messages = demoMessages()) }
            return
        }
        if (asked.address.isEmpty()) return
        _state.update { it.copy(isLoading = true) }
        val result = runCatching {
            val payload = Server.json.decodeFromString<VoicemailPayload>(Server.send(address(), token()).decodeToString())
            if (payload.version == 1) payload.messages else throw ServerException(ServerProblem.RESPONSE)
        }
        // The account or address may have changed while waiting.
        if (asked != owner) return
        result.onSuccess { messages -> _state.update { it.copy(messages = messages, problem = null, isLoading = false) } }
        result.onFailure { error -> report("voicemail", error).let { why -> _state.update { it.copy(problem = why, isLoading = false) } } }
    }

    /** Fetches the recording and its shape, once. */
    suspend fun load(message: VoicemailMessage): ByteArray? {
        recordings[message.id]?.let { return it }
        val asked = owner
        return try {
            val data = if (asked.isDemo) demoRecording(message.seconds)
            else Server.send(address("folder" to message.folder, "audio" to message.id), token())
            val peaks = withContext(Dispatchers.Default) { Waveform.peaks(data, 48) }
            if (asked != owner) return null
            recordings[message.id] = data
            _state.update { it.copy(waveforms = it.waveforms + (message.id to peaks)) }
            data
        } catch (error: ServerException) {
            val why = report("voicemail recording", error)
            // Gone, for example deleted from a desk phone: show what is there now.
            if (why == ServerProblem.NOT_FOUND) refresh() else _state.update { it.copy(problem = why) }
            null
        }
    }

    /** Plays or pauses. A new message counts as heard from the first time it plays. */
    suspend fun togglePlayback(message: VoicemailMessage) {
        if (player.state.value.current == message.id) {
            player.togglePause()
            return
        }
        val data = load(message) ?: return
        if (!player.play(data, message.id)) return
        if (_state.value.messages.none { it.id == message.id && it.isNew }) return
        _state.update { state ->
            state.copy(messages = state.messages.map { if (it.id == message.id) it.copy(folder = "Old") else it })
        }
        change("heard", message)
    }

    suspend fun delete(message: VoicemailMessage) {
        if (player.state.value.current == message.id) player.stop()
        recordings.remove(message.id)
        _state.update { state -> state.copy(messages = state.messages.filterNot { it.id == message.id }) }
        change("delete", message)
    }

    private suspend fun change(action: String, message: VoicemailMessage) {
        if (owner.isDemo) return
        try {
            Server.send(address(), token(), query("action" to action, "folder" to message.folder, "id" to message.id))
        } catch (error: ServerException) {
            val why = report("voicemail $action", error)
            // Show what the server really has, then say what went wrong. A message
            // that is simply gone needs no warning.
            refresh()
            if (why != ServerProblem.NOT_FOUND) _state.update { it.copy(problem = why) }
        }
    }

    private fun report(what: String, error: Throwable): ServerProblem {
        val problem = (error as? ServerException)?.problem ?: ServerProblem.RESPONSE
        diagnostics.add("$what: $problem")
        return problem
    }

    private fun token() = store.voicemailToken ?: throw ServerException(ServerProblem.TOKEN)

    private fun address(vararg extra: Pair<String, String>): URI {
        val script = ScriptAddress.voicemail(owner.address) ?: throw ServerException(ServerProblem.ADDRESS)
        return URI("${script.toString().substringBefore('?')}?${query("box" to owner.box, *extra)}")
    }

    private fun query(vararg fields: Pair<String, String>) =
        fields.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }

    private fun demoMessages(): List<VoicemailMessage> {
        val now = System.currentTimeMillis() / 1000.0
        return listOf(
            VoicemailMessage("demo-1", "INBOX", "111", "Ion Rusu", now - 900, 9),
            VoicemailMessage("demo-2", "INBOX", "+49301234567", null, now - 7_200, 6),
            VoicemailMessage("demo-3", "Old", "110", "Anna Weber", now - 93_000, 12),
        )
    }

    /** Soft tones that rise and fall like talking, so the demo has something to show. */
    private fun demoRecording(seconds: Long): ByteArray {
        val rate = 8000
        return wav(rate, ShortArray(rate * seconds.toInt()) { index ->
            val time = index.toDouble() / rate
            val words = maxOf(0.0, sin(time * 5.3) * sin(time * 1.7 + 1))
            (sin(2 * PI * (220 + 90 * sin(time * 3)) * time) * words * 5000).toInt().toShort()
        })
    }

    private fun wav(rate: Int, samples: ShortArray): ByteArray {
        val size = samples.size * 2
        val out = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".encodeToByteArray()).putInt(36 + size).put("WAVEfmt ".encodeToByteArray()).putInt(16)
        out.putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        out.put("data".encodeToByteArray()).putInt(size)
        samples.forEach(out::putShort)
        return out.array()
    }
}

/** Plays one recording at a time through the speaker. */
class VoicemailPlayer(context: Context) {
    data class State(val current: String? = null, val isPlaying: Boolean = false, val moves: Int = 0)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val speech = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(speech)
        .setOnAudioFocusChangeListener { if (it < 0) pause() }
        .build()
    private var player: MediaPlayer? = null

    /** Milliseconds. Read while redrawing; it changes too often to be observed. */
    val position get() = player?.currentPosition ?: 0
    val progress get() = player?.takeIf { it.duration > 0 }?.let { it.currentPosition.toFloat() / it.duration } ?: 0f

    fun play(data: ByteArray, id: String): Boolean {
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
            _state.value = State(id)
            resume()
            true
        } catch (_: Exception) {
            new.release()
            false
        }
    }

    fun togglePause() = if (_state.value.isPlaying) pause() else resume()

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

    fun seek(fraction: Float) {
        val player = player ?: return
        player.seekTo((player.duration * fraction.coerceIn(0f, 0.999f)).toLong(), MediaPlayer.SEEK_CLOSEST)
        _state.update { it.copy(moves = it.moves + 1) }
    }

    fun stop() {
        val old = player ?: return
        player = null
        old.release()
        audio.abandonAudioFocusRequest(focus)
        _state.value = State()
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
