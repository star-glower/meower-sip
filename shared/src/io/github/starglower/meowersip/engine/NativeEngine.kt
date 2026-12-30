package io.github.starglower.meowersip.engine

import io.github.starglower.meowersip.core.LineState

/** engine/jni/jni.c. The engine runs its own thread, on which [onEvent] is called. */
internal object NativeEngine {
    init {
        loadEngineLibrary()
    }

    @Volatile var receiver: ((EngineEvent) -> Unit)? = null

    @JvmStatic external fun start(
        server: ByteArray, port: Int, user: ByteArray, authUser: ByteArray, password: ByteArray,
        transport: ByteArray, srtp: Int, verify: Boolean, caFile: ByteArray,
    ): Int
    @JvmStatic external fun stop()
    @JvmStatic external fun dial(number: ByteArray): Int
    @JvmStatic external fun answer(call: Int)
    @JvmStatic external fun hangUp(call: Int)
    @JvmStatic external fun hold(call: Int, hold: Boolean)
    @JvmStatic external fun mute(call: Int, mute: Boolean)
    @JvmStatic external fun digit(call: Int, digit: Int)
    @JvmStatic external fun transfer(call: Int, number: ByteArray)
    @JvmStatic external fun consult(call: Int, number: ByteArray): Int
    @JvmStatic external fun completeTransfer(call: Int)
    @JvmStatic external fun watch(numbers: ByteArray)
    @JvmStatic external fun reconnect()
    @JvmStatic external fun wake()

    /** "type" is enum meower_event_type in meower_engine.h. */
    @JvmStatic
    fun onEvent(type: Int, call: Int, code: Int, count: Int, text: ByteArray, user: ByteArray, name: ByteArray) {
        val event = when (type) {
            0 -> EngineEvent.Registering
            1 -> EngineEvent.Registered
            2 -> EngineEvent.RegistrationFailed(text.decodeToString())
            3 -> EngineEvent.Incoming(call, user.decodeToString(), name.decodeToString())
            4 -> EngineEvent.Ringing(call)
            5 -> EngineEvent.EarlyMedia(call)
            6 -> EngineEvent.Connected(call)
            7 -> EngineEvent.Closed(call, code, text.decodeToString())
            8 -> EngineEvent.TransferFailed(call)
            10 -> EngineEvent.Secured(call)
            12 -> EngineEvent.Voicemail(count)
            11, 13 -> EngineEvent.Log(text.decodeToString())
            // enum meower_line, where 0 is unknown
            14 -> EngineEvent.Line(user.decodeToString(), LineState.entries.getOrNull(count - 1))
            else -> return
        }
        receiver?.invoke(event)
    }
}
