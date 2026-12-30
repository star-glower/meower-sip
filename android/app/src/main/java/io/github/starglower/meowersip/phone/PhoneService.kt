package io.github.starglower.meowersip.phone

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.meower
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps the app alive while it should be reachable, and shows the current call to Android. */
class PhoneService : Service() {
    private data class Shown(val state: Store.State, val status: Status, val call: ActiveCall?, val isVisible: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var types = 0
    private var shownId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val app = meower
        show(Shown(app.store.now, app.phone.status.value, app.phone.call.value, app.presence.isVisible.value))
        scope.launch {
            combine(app.store.state, app.phone.status, app.phone.call, app.presence.isVisible, ::Shown).collect(::show)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start has to be answered with a notification, or Android stops the app.
        types = 0
        val app = meower
        show(Shown(app.store.now, app.phone.status.value, app.phone.call.value, app.presence.isVisible.value))
        // Without an intent, Android has brought the service back after running out of memory.
        if (intent == null) app.presence.resume()
        return START_STICKY
    }

    private fun show(now: Shown) {
        val call = now.call?.takeUnless { it.isOver || now.state.isDemo }
        if (call == null && !Presence.wantsService(now.state)) {
            // Still has to have been in the foreground once.
            if (shownId == 0) enter(Notifications.STATUS, now, null, IDLE)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (call == null) {
            enter(Notifications.STATUS, now, null, IDLE)
        } else if (call.phase == ActiveCall.Phase.Incoming) {
            enter(Notifications.CALL, now, call, CALL)
        } else {
            // The microphone may only be added once the person has opened the app, which answering does.
            enter(Notifications.CALL, now, call, if (now.isVisible || types == IN_CALL) IN_CALL else CALL)
        }
    }

    private fun enter(id: Int, now: Shown, call: ActiveCall?, wanted: Int) {
        val notification = if (call != null) Notifications.call(this, call, now.isVisible)
        else Notifications.status(this, now.status, now.state.account?.username.orEmpty())
        // From most to least; Android may refuse a type, for example the microphone from the background.
        for (type in listOf(wanted, CALL, IDLE).distinct()) {
            val done = runCatching { startForeground(id, notification, type) }
            if (done.isSuccess) {
                types = type
                shownId = id
                return
            }
            meower.diagnostics.add("service: ${done.exceptionOrNull()?.message?.take(120)}")
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val IDLE = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        const val CALL = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        const val IN_CALL = CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    }
}
