package io.github.starglower.meowersip.phone

import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.meower
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Decides when the phone is connected. With "Stay reachable" that is always, held open by
 * [PhoneService]. Without it, only while the app is on screen or in a call.
 */
class Presence(
    private val context: Context,
    private val scope: CoroutineScope,
    private val store: Store,
    private val phone: PhoneController,
) {
    private val _isVisible = MutableStateFlow(false)
    val isVisible: StateFlow<Boolean> = _isVisible.asStateFlow()
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private var network: Network? = null

    init {
        phone.staysConnected = { _isVisible.value || wantsService(store.now) }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                _isVisible.value = true
                Notifications.clearMissed(context)
                phone.connectIfNeeded()
            }

            override fun onStop(owner: LifecycleOwner) {
                _isVisible.value = false
                if (!phone.staysConnected() && !phone.hasLiveCall) scope.launch { phone.disconnect() }
            }
        })
        // The service is needed for staying reachable, and for the length of any real call.
        scope.launch {
            combine(store.state, phone.call) { state, call -> wantsService(state) || (call?.isOver == false && !state.isDemo) }
                .distinctUntilChanged()
                .collect { if (it) startService() }
        }
        scope.launch {
            phone.status.collect { if (it == Status.Ready && wantsService(store.now)) scheduleWake() }
        }
        watchNetwork()
    }

    /** After a restart of the device, or when Android brings the service back. */
    fun resume() {
        if (!wantsService(store.now)) return
        startService()
        phone.connectIfNeeded()
    }

    private fun startService() {
        // Android refuses this from the background unless the app is exempt. It works again on the next visit.
        try {
            ContextCompat.startForegroundService(context, Intent(context, PhoneService::class.java))
        } catch (_: ForegroundServiceStartNotAllowedException) {
        }
    }

    /** The first answer is the network that is there already. */
    private fun watchNetwork() {
        context.getSystemService(ConnectivityManager::class.java)
            .registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(new: Network) {
                    scope.launch {
                        val before = network
                        network = new
                        if (before != null && before != new) phone.networkChanged()
                        // Right after a restart there may have been no network at all.
                        else if (phone.status.value is Status.Failed && wantsService(store.now)) phone.connectIfNeeded()
                    }
                }
            })
    }

    /**
     * Wakes a sleeping device in time to renew the registration, which the server forgets after
     * ten minutes, and to keep routers and mobile networks from dropping the quiet connection.
     */
    fun scheduleWake() {
        if (!wantsService(store.now)) return
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, KeepAliveReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val time = SystemClock.elapsedRealtime() + 245_000
        // Exact alarms come with the battery exemption that the app asks for.
        if (alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, time, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, time, intent)
        }
    }

    companion object {
        fun wantsService(state: Store.State) =
            state.account != null && !state.isDemo && state.settings.stayReachable
    }
}

class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Long enough for the server to answer.
        context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meower:keepalive").acquire(10_000)
        context.meower.phone.wake()
        context.meower.presence.scheduleWake()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            context.meower.presence.resume()
        }
    }
}

/** The buttons on the call notification. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == END) context.meower.phone.hangUp()
    }

    companion object {
        const val END = "io.github.starglower.meowersip.END"
    }
}
