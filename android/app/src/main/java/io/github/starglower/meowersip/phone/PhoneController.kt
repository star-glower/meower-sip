package io.github.starglower.meowersip.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import io.github.starglower.meowersip.core.AskReason
import io.github.starglower.meowersip.core.CallFailure
import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.core.CallRecord
import io.github.starglower.meowersip.core.DialString
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.LineWatch
import io.github.starglower.meowersip.core.RegistrationProblem
import io.github.starglower.meowersip.core.SipAccount
import io.github.starglower.meowersip.core.Transport
import io.github.starglower.meowersip.data.Diagnostics
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.engine.DemoEngine
import io.github.starglower.meowersip.engine.EngineEvent
import io.github.starglower.meowersip.engine.PhoneEngine
import io.github.starglower.meowersip.engine.SipEngine
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class ActiveCall(
    val number: String,
    val name: String?,
    val direction: CallRecord.Direction,
    val phase: Phase,
    val engineId: Int? = null,
    val purpose: CallPurpose = CallPurpose.ORDINARY,
    /** A screened call that was sent to voicemail or declined. */
    val wasTurnedAway: Boolean = false,
    val isMuted: Boolean = false,
    val isOnHold: Boolean = false,
    val isSecure: Boolean = false,
    val isTransferring: Boolean = false,
    /** The "Ask reason" button was pressed: the server asks the caller, then rings again. */
    val isAskingReason: Boolean = false,
    /** Set while asking a colleague, with the first person on hold. */
    val consult: Consultation? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val id: String = UUID.randomUUID().toString(),
) {
    sealed interface Phase {
        data object Dialing : Phase
        data object Ringing : Phase
        data object Incoming : Phase
        data object Connecting : Phase
        /** Milliseconds since 1970. */
        data class Connected(val since: Long) : Phase
        data class Ended(val failure: CallFailure?) : Phase
    }

    val title get() = name ?: number.ifEmpty { "?" }
    val isOver get() = phase is Phase.Ended
    val connectedSince get() = (phase as? Phase.Connected)?.since
}

/** The second call, made before handing the first one over. */
data class Consultation(
    val engineId: Int,
    val number: String,
    val name: String?,
    val isRinging: Boolean = false,
    val connectedSince: Long? = null,
) {
    val title get() = name ?: number
}

/** A one-off message for the person, shown as an alert. */
enum class PhoneNotice { MICROPHONE, NOT_CONNECTED, TRANSFER_FAILED, COLLEAGUE_UNAVAILABLE, ASK_REASON_FAILED }

sealed interface Status {
    data object Off : Status
    data object Connecting : Status
    data object Ready : Status
    data class Failed(val problem: RegistrationProblem) : Status
}

/**
 * Owns the engine and the one active call, and keeps Android's call handling in step.
 * The counterpart of App/Services/PhoneController.swift. Main thread only.
 */
class PhoneController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val store: Store,
    private val diagnostics: Diagnostics,
) {
    private val _status = MutableStateFlow<Status>(Status.Off)
    val status: StateFlow<Status> = _status.asStateFlow()
    private val _call = MutableStateFlow<ActiveCall?>(null)
    val call: StateFlow<ActiveCall?> = _call.asStateFlow()
    private val _voicemailCount = MutableStateFlow(0)
    val voicemailCount: StateFlow<Int> = _voicemailCount.asStateFlow()

    /** What other extensions are doing. Missing means the server has not said. */
    private val _lines = MutableStateFlow(emptyMap<String, LineState>())
    val lines: StateFlow<Map<String, LineState>> = _lines.asStateFlow()

    val notice = MutableStateFlow<PhoneNotice?>(null)
    var lastRegistrationError = ""
        private set

    /** Lets other sound, such as a voicemail being played, get out of the way. */
    var onCallStarted: () -> Unit = {}

    /** Whether the engine should keep running without a screen; set by [Presence]. */
    var staysConnected: () -> Boolean = { true }

    val audio = CallAudio(context, scope, diagnostics)
    private var engine: PhoneEngine = DemoEngine()
    private var isRunning = false
    private var hasEarlyMedia = false
    private var check: CompletableDeferred<RegistrationProblem?>? = null

    /** True while the setup screens are trying an account; they then handle failures themselves. */
    private var isChecking = false

    /** Counts connection attempts, so an old one never tears down a newer one. */
    private var generation = 0
    private val connection = Mutex()

    init {
        audio.onAnswer = { accept() }
        audio.onEnd = { end() }
        audio.onHold = ::setHold
        audio.onMute = ::setMute
        scope.launch {
            store.state.map { it.contacts }.distinctUntilChanged().collect { watchLines() }
        }
    }

    private val current get() = _call.value
    val hasLiveCall get() = current?.isOver == false
    private val isDemo get() = store.now.isDemo

    private fun edit(change: (ActiveCall) -> ActiveCall) = _call.update { it?.let(change) }

    // Connection

    /** Connects with the saved account, unless already in a call. */
    suspend fun connect() {
        val account = store.now.account
        if (hasLiveCall || account == null) return
        val password = store.password
        when {
            isDemo -> run(DemoEngine(), account, "")
            password != null -> run(SipEngine(context), account, password)
            else -> _status.value = Status.Failed(RegistrationProblem.CREDENTIALS)
        }
    }

    /** Used by the setup screens: tries an account and says what is wrong with it. */
    suspend fun check(account: SipAccount, password: String): RegistrationProblem? {
        check?.complete(RegistrationProblem.OTHER)
        val answer = CompletableDeferred<RegistrationProblem?>()
        check = answer
        isChecking = true
        try {
            val mine = run(SipEngine(context), account, password)
            val problem = if (mine != generation || !isRunning) RegistrationProblem.OTHER
            else withTimeoutOrNull(20_000) { Result.success(answer.await()) }
                .let { if (it == null) RegistrationProblem.TIMEOUT else it.getOrNull() }
            if (problem != null && mine == generation) disconnect()
            return problem
        } finally {
            if (check === answer) {
                check = null
                isChecking = false
            }
        }
    }

    /** Returns the number of this attempt. */
    private suspend fun run(new: PhoneEngine, account: SipAccount, password: String): Int {
        val mine = ++generation
        // Finishes even when the screen that asked for it goes away.
        scope.async {
            connection.withLock {
                stopEngine()
                if (mine != generation) return@withLock
                engine = new
                new.onEvent = { if (mine == generation) handle(it) }
                _status.value = Status.Connecting
                isRunning = true
                val started = new.start(account, password)
                if (mine != generation) return@withLock
                if (started) watchLines() else {
                    isRunning = false
                    _status.value = Status.Failed(RegistrationProblem.OTHER)
                }
            }
        }.await()
        return mine
    }

    suspend fun disconnect() {
        generation++
        check?.complete(RegistrationProblem.OTHER)
        scope.async { connection.withLock { stopEngine() } }.await()
    }

    private suspend fun stopEngine() {
        isRunning = false
        _status.value = Status.Off
        _voicemailCount.value = 0
        _lines.value = emptyMap()
        engine.onEvent = null
        engine.stop()
    }

    private fun watchLines() {
        if (!isRunning) return
        val state = store.now
        val numbers = listOf(AskReason.LINE) +
            LineWatch.numbers(state.contacts, state.history, state.account?.username.orEmpty()).take(LineWatch.LIMIT - 1)
        _lines.update { lines -> lines.filterKeys { it in numbers } }
        engine.watch(numbers)
    }

    /** Connects if there is no connection and trying again makes sense. */
    fun connectIfNeeded() {
        val status = _status.value
        if (status is Status.Off || status is Status.Failed && !status.problem.stopsRetrying && status.problem != RegistrationProblem.CERTIFICATE) {
            scope.launch { connect() }
        }
    }

    fun networkChanged() {
        diagnostics.add("network changed")
        if (isRunning && _status.value !is Status.Failed) engine.reconnect() else connectIfNeeded()
    }

    /** Called by an alarm every few minutes, because timers stand still while the device sleeps. */
    fun wake() {
        if (isRunning && _status.value !is Status.Failed) engine.wake() else connectIfNeeded()
    }

    // Call actions

    fun place(input: String) {
        val number = DialString.clean(input)
        if (number.isEmpty() || hasLiveCall) return
        if (_status.value != Status.Ready) {
            notice.value = PhoneNotice.NOT_CONNECTED
            return
        }
        if (!isDemo && !hasMicrophone()) {
            notice.value = PhoneNotice.MICROPHONE
            return
        }
        hasEarlyMedia = false
        val new = ActiveCall(number, store.name(number), CallRecord.Direction.OUTGOING, ActiveCall.Phase.Dialing)
        begin(new)
        val id = engine.dial(number)
        if (id == null) finish(CallFailure.NETWORK, byUser = false) else edit { it.copy(engineId = id) }
    }

    private fun begin(new: ActiveCall) {
        _call.value = new
        onCallStarted()
        if (!isDemo) audio.begin(new)
    }

    fun answer() = answer(askingReason = false)

    /**
     * Picks up with the mic off and hands the call to the server, which asks the caller
     * and rings again with what they said.
     */
    fun askReason() {
        if (canAskReason(_lines.value) && current?.purpose == CallPurpose.ORDINARY) answer(askingReason = true)
    }

    private fun answer(askingReason: Boolean) {
        val call = current ?: return
        if (call.phase != ActiveCall.Phase.Incoming) return
        if (!isDemo && !hasMicrophone()) {
            notice.value = PhoneNotice.MICROPHONE
            return
        }
        if (askingReason && call.engineId != null) {
            edit { it.copy(isAskingReason = true) }
            engine.setMute(call.engineId, true)
        }
        accept()
    }

    fun hangUp() = end()

    fun toggleMute() {
        val call = current?.takeUnless { it.isOver } ?: return
        setMute(!call.isMuted)
    }

    fun toggleHold() {
        val call = current?.takeIf { it.connectedSince != null } ?: return
        setHold(!call.isOnHold)
    }

    fun send(digit: Char) {
        val call = current ?: return
        val id = call.engineId ?: return
        if (call.connectedSince == null) return
        engine.sendDigit(call.consult?.engineId ?: id, digit)
        if (call.consult != null) return
        if (call.purpose == CallPurpose.LIVE_VOICEMAIL && digit == '1') {
            edit { it.copy(purpose = CallPurpose.ORDINARY) }
            if (call.isMuted) toggleMute()
        } else if (call.purpose == CallPurpose.SCREENING && digit in '1'..'3') {
            edit { it.copy(purpose = CallPurpose.ORDINARY, wasTurnedAway = digit != '1') }
        }
    }

    /**
     * The mic stays off while only listening. The server does not pass it on either,
     * but this also holds if a caller's name merely imitates the server's mark.
     */
    private fun startPurpose() {
        val call = current ?: return
        when (call.purpose) {
            CallPurpose.LIVE_VOICEMAIL -> if (!call.isMuted) toggleMute()
            CallPurpose.SCREENING -> scope.launch {
                // By now the server has connected the call, so the choice is no longer offered.
                delay(15_000)
                edit {
                    if (it.id == call.id && it.purpose == CallPurpose.SCREENING) it.copy(purpose = CallPurpose.ORDINARY) else it
                }
            }
            CallPurpose.ORDINARY -> {}
        }
    }

    /** Asks a colleague first: the caller waits, and nothing is handed over yet. */
    fun consult(input: String) {
        val number = DialString.clean(input)
        val call = current ?: return
        val id = call.engineId ?: return
        if (number.isEmpty() || call.connectedSince == null || call.consult != null || call.isTransferring ||
            call.purpose != CallPurpose.ORDINARY
        ) return
        hasEarlyMedia = false
        val second = engine.consult(id, number) ?: return
        edit { it.copy(isOnHold = false, consult = Consultation(second, number, store.name(number))) }
        if (call.isMuted) engine.setMute(second, true)
    }

    /** Back to the person who is waiting. */
    fun cancelConsult() {
        current?.consult?.let { engine.hangUp(it.engineId) }
    }

    /** Joins the two and leaves them talking. */
    fun handOver() {
        val call = current ?: return
        val id = call.engineId ?: return
        if (call.consult?.connectedSince == null || call.isTransferring) return
        edit { it.copy(isTransferring = true) }
        engine.completeTransfer(id)
    }

    fun transfer(input: String) {
        val number = DialString.clean(input)
        val call = current ?: return
        val id = call.engineId ?: return
        if (number.isEmpty() || call.connectedSince == null) return
        edit { it.copy(isTransferring = true) }
        engine.transfer(id, number)
    }

    fun simulateIncoming(purpose: CallPurpose = CallPurpose.ORDINARY) {
        (engine as? DemoEngine)?.simulateIncoming(purpose)
    }

    // Performing actions

    private fun accept() {
        val call = current ?: return
        val id = call.engineId ?: return
        if (call.phase != ActiveCall.Phase.Incoming) return
        edit { it.copy(phase = ActiveCall.Phase.Connecting) }
        audio.answered()
        engine.answer(id)
    }

    private fun end() {
        val call = current?.takeUnless { it.isOver } ?: return
        call.consult?.let { engine.hangUp(it.engineId) }
        call.engineId?.let(engine::hangUp)
        finish(null, byUser = true)
    }

    private fun setMute(mute: Boolean) {
        val call = current?.takeUnless { it.isOver } ?: return
        // Only listening: a headset button must not open the mic.
        if (!mute && call.purpose == CallPurpose.LIVE_VOICEMAIL) return
        val id = call.consult?.engineId ?: call.engineId ?: return
        if (call.isMuted == mute) return
        edit { it.copy(isMuted = mute) }
        engine.setMute(id, mute)
        audio.setMuted(mute)
    }

    private fun setHold(hold: Boolean) {
        val call = current ?: return
        val id = call.engineId ?: return
        if (call.consult != null || call.connectedSince == null || call.isOnHold == hold) return
        edit { it.copy(isOnHold = hold) }
        engine.setHold(id, hold)
        audio.setHeld(hold)
    }

    private fun record(call: ActiveCall, outcome: CallRecord.Outcome) {
        val seconds = call.connectedSince?.let { (System.currentTimeMillis() - it) / 1000 } ?: 0
        store.add(CallRecord(call.number, call.name, call.direction, outcome, call.startedAt, seconds))
    }

    private fun finish(failure: CallFailure?, byUser: Boolean) {
        val call = current?.takeUnless { it.isOver } ?: return
        val outcome = when {
            call.wasTurnedAway -> CallRecord.Outcome.DECLINED
            call.purpose == CallPurpose.LIVE_VOICEMAIL -> CallRecord.Outcome.MISSED
            call.connectedSince != null -> CallRecord.Outcome.ANSWERED
            call.direction == CallRecord.Direction.INCOMING ->
                if (byUser) CallRecord.Outcome.DECLINED else CallRecord.Outcome.MISSED
            else -> if (failure == null) CallRecord.Outcome.UNANSWERED else CallRecord.Outcome.FAILED
        }
        // A voicemail nobody picked up usually follows a ring that is already listed as missed.
        val last = store.now.history.firstOrNull()
        val isListed = call.purpose == CallPurpose.LIVE_VOICEMAIL && last != null &&
            last.number == call.number && call.startedAt - last.date < 180_000
        if (!isListed) record(call, outcome)
        if (outcome == CallRecord.Outcome.MISSED && !isListed && !isDemo) Notifications.showMissed(context, call)

        audio.end(byUser, call.phase == ActiveCall.Phase.Incoming)
        // Hanging up yourself also ends the question.
        edit {
            it.copy(
                phase = ActiveCall.Phase.Ended(failure), consult = null, isAskingReason = it.isAskingReason && !byUser,
            )
        }

        // Leave the reason on screen for a moment, and longer to say that it will ring again.
        val pause = if (failure != null) 2_500L else if (call.isAskingReason && !byUser) 4_000L else 800L
        scope.launch {
            delay(pause)
            if (current?.id == call.id) _call.value = null
            if (!hasLiveCall && !staysConnected()) disconnect()
        }
    }

    // Engine events

    /** Events of the second call. Returns false for anything else. */
    private fun handleConsult(event: EngineEvent): Boolean {
        val call = current?.takeUnless { it.isOver } ?: return false
        val second = call.consult ?: return false
        when {
            event is EngineEvent.Ringing && event.call == second.engineId -> {
                edit { it.copy(consult = second.copy(isRinging = true)) }
                if (!hasEarlyMedia && !isDemo) audio.startRingback()
            }
            event is EngineEvent.EarlyMedia && event.call == second.engineId -> {
                hasEarlyMedia = true
                audio.stopRingback()
            }
            event is EngineEvent.Connected && event.call == second.engineId -> {
                audio.stopRingback()
                edit { it.copy(consult = second.copy(connectedSince = System.currentTimeMillis())) }
            }
            event is EngineEvent.Secured && event.call == second.engineId -> {}
            event is EngineEvent.Closed && event.call == second.engineId -> {
                diagnostics.add("second call ended: ${event.code} ${event.reason}")
                audio.stopRingback()
                edit { it.copy(consult = null) }
                // The engine has taken the first call off hold.
                if (call.engineId != null && !call.isTransferring) {
                    engine.setMute(call.engineId, call.isMuted)
                    if (second.connectedSince == null && CallFailure.of(event.code, event.reason) != null) {
                        notice.value = PhoneNotice.COLLEAGUE_UNAVAILABLE
                    }
                }
            }
            event is EngineEvent.Closed && event.call == call.engineId && !call.isTransferring ->
                continueWithColleague(call, second)
            else -> return false
        }
        return true
    }

    /** The caller hung up while the colleague was being asked: that conversation carries on. */
    private fun continueWithColleague(call: ActiveCall, second: Consultation) {
        record(call, CallRecord.Outcome.ANSWERED)
        _call.value = call.copy(
            engineId = second.engineId, number = second.number, name = second.name,
            direction = CallRecord.Direction.OUTGOING, startedAt = System.currentTimeMillis(), consult = null, isOnHold = false,
            phase = when {
                second.connectedSince != null -> ActiveCall.Phase.Connected(second.connectedSince)
                second.isRinging -> ActiveCall.Phase.Ringing
                else -> ActiveCall.Phase.Dialing
            },
        )
    }

    private fun handle(event: EngineEvent) {
        if (handleConsult(event)) return
        when (event) {
            EngineEvent.Registering -> if (_status.value != Status.Ready) _status.value = Status.Connecting

            EngineEvent.Registered -> {
                _status.value = Status.Ready
                lastRegistrationError = ""
                check?.complete(null)
            }

            is EngineEvent.RegistrationFailed -> {
                diagnostics.add("registration failed: ${event.reason}")
                val problem = RegistrationProblem.of(event.reason, store.now.account?.transport ?: Transport.TLS)
                _status.value = Status.Failed(problem)
                lastRegistrationError = event.reason
                check?.complete(problem)
                if (problem.stopsRetrying && !isChecking) {
                    val failed = generation
                    scope.launch {
                        if (failed != generation) return@launch
                        disconnect()
                        _status.value = Status.Failed(problem)
                    }
                }
            }

            is EngineEvent.Incoming -> receive(event)

            is EngineEvent.Ringing -> if (current?.engineId == event.call && current?.phase == ActiveCall.Phase.Dialing) {
                edit { it.copy(phase = ActiveCall.Phase.Ringing) }
                if (!hasEarlyMedia && !isDemo) audio.startRingback()
            }

            is EngineEvent.EarlyMedia -> if (current?.engineId == event.call) {
                hasEarlyMedia = true
                audio.stopRingback()
            }

            is EngineEvent.Connected -> {
                val call = current ?: return
                if (call.engineId != event.call || call.isOver || call.connectedSince != null) return
                audio.stopRingback()
                edit { it.copy(phase = ActiveCall.Phase.Connected(System.currentTimeMillis())) }
                if (call.direction == CallRecord.Direction.OUTGOING) audio.connected()
                startPurpose()
                if (call.isAskingReason) {
                    edit { it.copy(isTransferring = true) }
                    engine.transfer(event.call, AskReason.destination(store.now.account?.username.orEmpty()))
                }
            }

            is EngineEvent.Closed -> if (current?.engineId == event.call) {
                diagnostics.add("call ended: ${event.code} ${event.reason}")
                finish(CallFailure.of(event.code, event.reason), byUser = false)
            }

            is EngineEvent.TransferFailed -> {
                val call = current ?: return
                if (call.engineId != event.call || call.isOver) return
                edit { it.copy(isTransferring = false, isAskingReason = false) }
                if (call.isAskingReason) {
                    // The caller is still there: open the mic and say what happened.
                    engine.setMute(event.call, call.isMuted)
                    notice.value = PhoneNotice.ASK_REASON_FAILED
                } else {
                    notice.value = PhoneNotice.TRANSFER_FAILED
                }
            }

            is EngineEvent.Secured -> if (current?.engineId == event.call) edit { it.copy(isSecure = true) }
            is EngineEvent.Voicemail -> _voicemailCount.value = maxOf(0, event.count)
            is EngineEvent.Line -> _lines.update {
                if (event.state == null) it - event.number else it + (event.number to event.state)
            }
            is EngineEvent.Log -> diagnostics.add(event.line)
        }
    }

    private fun receive(event: EngineEvent.Incoming) {
        if (hasLiveCall) {
            engine.hangUp(event.call)
            return
        }
        val (purpose, caller) = CallPurpose.read(event.name)
        val name = store.name(event.number) ?: caller.takeUnless { it.isEmpty() || it == event.number }
        hasEarlyMedia = false
        begin(
            ActiveCall(
                event.number, name, CallRecord.Direction.INCOMING, ActiveCall.Phase.Incoming, event.call, purpose,
            ),
        )
    }

    private fun hasMicrophone() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** True once the server has shown that it can ask callers why they call. */
        fun canAskReason(lines: Map<String, LineState>) = AskReason.LINE in lines
    }
}
