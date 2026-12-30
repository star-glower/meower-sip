package io.github.starglower.meowersip.engine

import io.github.starglower.meowersip.core.AskReason
import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.SipAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Behaves like a phone system without any network, so every screen can be tried. */
class DemoEngine : PhoneEngine {
    override var onEvent: ((EngineEvent) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var nextCall = 1
    private var liveCall = 0
    private var consultCall = 0

    override suspend fun start(account: SipAccount, password: String): Boolean {
        later(400, null, EngineEvent.Registered, EngineEvent.Voicemail(2))
        return true
    }

    override suspend fun stop() {
        liveCall = 0
        consultCall = 0
        scope.coroutineContext.cancelChildren()
    }

    override fun dial(number: String): Int {
        val call = newCall()
        later(800, call, EngineEvent.Ringing(call))
        later(3000, call, EngineEvent.Connected(call))
        return call
    }

    fun simulateIncoming(purpose: CallPurpose) {
        val call = newCall()
        val mark = when (purpose) {
            CallPurpose.ORDINARY -> ""
            CallPurpose.SCREENING -> "[meower-screen] "
            CallPurpose.LIVE_VOICEMAIL -> "[meower-live] "
        }
        later(100, call, EngineEvent.Incoming(call, "111", mark + "Ion Rusu"))
    }

    override fun answer(call: Int) = later(300, call, EngineEvent.Connected(call))

    override fun hangUp(call: Int) {
        if (call == liveCall) {
            liveCall = 0
            consultCall = 0
        } else if (call == consultCall) {
            later(200, call, EngineEvent.Closed(call, 0, ""))
        }
    }

    override fun setHold(call: Int, hold: Boolean) {}
    override fun setMute(call: Int, mute: Boolean) {}
    override fun sendDigit(call: Int, digit: Char) {}

    override fun watch(numbers: List<String>) {
        val states = mapOf(
            "110" to LineState.FREE, "111" to LineState.BUSY, "112" to LineState.RINGING, "120" to LineState.OFFLINE,
            "121" to LineState.FREE, "200" to LineState.BUSY, AskReason.LINE to LineState.FREE,
        )
        later(600, null, *numbers.map { EngineEvent.Line(it, states[it]) }.toTypedArray())
    }

    override fun transfer(call: Int, number: String) {
        later(1000, call, EngineEvent.Closed(call, 0, ""))
        if (!number.startsWith(AskReason.LINE)) return
        // As the server would: ring again once the caller has said why.
        scope.launch {
            delay(6000)
            simulateIncoming(CallPurpose.SCREENING)
        }
    }

    override fun consult(call: Int, number: String): Int {
        val second = ++nextCall
        consultCall = second
        later(600, second, EngineEvent.Ringing(second))
        later(2500, second, EngineEvent.Connected(second))
        return second
    }

    override fun completeTransfer(call: Int) =
        later(800, call, EngineEvent.Closed(consultCall, 0, ""), EngineEvent.Closed(call, 0, ""))

    private fun newCall(): Int {
        liveCall = ++nextCall
        return nextCall
    }

    /** Events for a call that has since ended are dropped. */
    private fun later(milliseconds: Long, call: Int?, vararg events: EngineEvent) {
        scope.launch {
            delay(milliseconds)
            if (call == null || call == liveCall || call == consultCall) events.forEach { onEvent?.invoke(it) }
        }
    }
}
