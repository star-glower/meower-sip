package io.github.starglower.meowersip.phone

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Plays a sound over and over until told to stop. */
class Tone(private val sound: ShortArray, private val report: (String) -> Unit) {
    @Volatile private var isOn = true

    init {
        thread(isDaemon = true, name = "meower-tone") {
            try {
                AudioSystem.getSourceDataLine(FORMAT).use(::play)
            } catch (error: Exception) {
                // A computer without a speaker still shows the call.
                report(error.message ?: error.javaClass.simpleName)
            }
        }
    }

    private fun play(line: SourceDataLine) {
        val bytes = ByteArray(sound.size * 2) { (sound[it / 2].toInt() shr if (it % 2 == 0) 0 else 8).toByte() }
        // Short pieces, so that it falls silent at once.
        val piece = RATE / 20 * 2
        line.open(FORMAT, piece * 4)
        line.start()
        var at = 0
        while (isOn) {
            val size = minOf(piece, bytes.size - at)
            line.write(bytes, at, size)
            at = (at + size) % bytes.size
        }
        line.flush()
    }

    fun stop() {
        isOn = false
    }

    companion object {
        private const val RATE = 44_100
        private val FORMAT = AudioFormat(RATE.toFloat(), 16, 1, true, false)

        /** A soft run of four notes on something like a marimba, twice, then a pause. */
        val ring: ShortArray by lazy {
            val notes = listOf(659.26, 830.61, 987.77, 1318.51)
            val starts = notes.indices.map { it * 0.13 } + notes.indices.map { 0.85 + it * 0.13 }
            sound(3.2) { time ->
                starts.withIndex().sumOf { (index, start) ->
                    val age = time - start
                    if (age < 0 || age > 1.6) 0.0 else {
                        val pitch = notes[index % notes.size]
                        val strike = minOf(1.0, age / 0.004)
                        strike * (0.20 * exp(-age * 5) * sin(2 * PI * pitch * age) + 0.07 * exp(-age * 16) * sin(2 * PI * pitch * 3.93 * age))
                    }
                }
            }
        }

        /** What a European exchange plays while the other side rings. */
        val ringback: ShortArray by lazy {
            sound(5.0) { time ->
                val edge = minOf(1.0, time / 0.01, (1.0 - time).coerceAtLeast(0.0) / 0.01)
                0.12 * edge * sin(2 * PI * 425 * time)
            }
        }

        private fun sound(seconds: Double, wave: (Double) -> Double) =
            ShortArray((seconds * RATE).toInt()) { (wave(it.toDouble() / RATE).coerceIn(-1.0, 1.0) * 32_000).toInt().toShort() }
    }
}
