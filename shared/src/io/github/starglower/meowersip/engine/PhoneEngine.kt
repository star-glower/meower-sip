package io.github.starglower.meowersip.engine

import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.SipAccount

/** Something that happened in the engine. */
sealed interface EngineEvent {
    data object Registering : EngineEvent
    data object Registered : EngineEvent
    data class RegistrationFailed(val reason: String) : EngineEvent
    data class Incoming(val call: Int, val number: String, val name: String) : EngineEvent
    data class Ringing(val call: Int) : EngineEvent
    data class EarlyMedia(val call: Int) : EngineEvent
    data class Connected(val call: Int) : EngineEvent
    data class Closed(val call: Int, val code: Int, val reason: String) : EngineEvent
    data class TransferFailed(val call: Int) : EngineEvent
    data class Secured(val call: Int) : EngineEvent
    data class Voicemail(val count: Int) : EngineEvent

    /** null when the server does not say. */
    data class Line(val number: String, val state: LineState?) : EngineEvent
    data class Log(val line: String) : EngineEvent
}

/** The SIP side of the app. [SipEngine] talks to a server, [DemoEngine] pretends. Used from the main thread. */
interface PhoneEngine {
    var onEvent: ((EngineEvent) -> Unit)?

    suspend fun start(account: SipAccount, password: String): Boolean
    suspend fun stop()
    fun dial(number: String): Int?
    fun answer(call: Int)
    fun hangUp(call: Int)
    fun setHold(call: Int, hold: Boolean)
    fun setMute(call: Int, mute: Boolean)
    fun sendDigit(call: Int, digit: Char)
    fun transfer(call: Int, number: String)

    /** Holds "call" and dials a colleague. Returns the id of that second call. */
    fun consult(call: Int, number: String): Int?

    /** Joins the caller and the colleague, and leaves. */
    fun completeTransfer(call: Int)

    /** Reports what these extensions are doing, replacing any earlier list. */
    fun watch(numbers: List<String>)

    /** The network changed: connect and register again. */
    fun reconnect() {}

    /** Renews the registration if that became due while the device slept. */
    fun wake() {}
}
