package io.github.starglower.meowersip.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.lifecycleScope
import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.core.SetupLink
import io.github.starglower.meowersip.meower
import io.github.starglower.meowersip.phone.PhoneNotice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var afterMicrophone: (() -> Unit)? = null
    private val askForMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterMicrophone?.invoke() else meower.phone.notice.value = PhoneNotice.MICROPHONE
        afterMicrophone = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        // A call may be answered without unlocking the device; nothing else is shown over the lock.
        lifecycleScope.launch {
            meower.phone.call.map { it != null }.distinctUntilChanged().collect { isCalling ->
                setShowWhenLocked(isCalling)
                setTurnScreenOn(isCalling)
            }
        }
        if (savedInstanceState == null) handle(intent)
        setContent {
            MeowerTheme {
                CompositionLocalProvider(
                    LocalNavigator provides meower.navigator,
                    LocalWithMicrophone provides ::withMicrophone,
                ) { App(meower) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        val data = intent.data
        when {
            intent.action == ANSWER -> withMicrophone { meower.phone.answer() }
            // Brought back from the list of recent apps: what it once opened with is long done.
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0 -> {}
            data?.scheme.equals("meower", ignoreCase = true) ->
                SetupLink.parse(data.toString())?.let(meower.navigator::openAccount)
            data != null && meower.store.now.isSetUp -> meower.navigator.dial(data.toString().let { android.net.Uri.decode(it) })
            intent.getBooleanExtra("demo", false) -> startDemo(intent)
        }
    }

    private fun withMicrophone(action: () -> Unit) {
        if (meower.store.now.isDemo || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            afterMicrophone = action
            askForMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /** For screenshots, and only where nothing is set up yet: "--ez demo true --es tab people --es call incoming". */
    private fun startDemo(intent: Intent) {
        val app = meower
        if (app.store.now.account != null && !app.store.now.isDemo) return
        app.scope.launch {
            app.store.enterDemo()
            app.navigator.home()
            app.navigator.tab = AppTab.entries.find { it.name.equals(intent.getStringExtra("tab"), true) } ?: AppTab.CALLS
            app.navigator.number = intent.getStringExtra("number").orEmpty()
            app.phone.connect()
            delay(1_000)
            when (intent.getStringExtra("call")) {
                "outgoing" -> app.phone.place("110")
                "incoming" -> app.phone.simulateIncoming()
                "screening" -> app.phone.simulateIncoming(CallPurpose.SCREENING)
            }
        }
    }

    companion object {
        const val ANSWER = "io.github.starglower.meowersip.ANSWER"
    }
}
