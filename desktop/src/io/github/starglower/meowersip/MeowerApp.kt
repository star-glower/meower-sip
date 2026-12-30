package io.github.starglower.meowersip

import io.github.starglower.meowersip.data.ClipVoicemailPlayer
import io.github.starglower.meowersip.data.Diagnostics
import io.github.starglower.meowersip.data.DirectorySync
import io.github.starglower.meowersip.data.SealedSecrets
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.data.VoicemailBox
import io.github.starglower.meowersip.phone.DesktopPhone
import io.github.starglower.meowersip.phone.PhoneController
import io.github.starglower.meowersip.phone.RegistrationWatch
import io.github.starglower.meowersip.system.Device
import io.github.starglower.meowersip.system.Preferences
import io.github.starglower.meowersip.ui.Navigator
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Holds what lives as long as the process, with or without a window. The counterpart of Android's class. */
class MeowerApp {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val preferences = Preferences(Device.folder)
    val diagnostics = Diagnostics(Device.description)
    val store = Store(Device.folder, SealedSecrets(Device.folder))
    val navigator = Navigator(store)
    val directory = DirectorySync(store, diagnostics)
    val platform = DesktopPhone(scope, preferences, diagnostics)
    val phone = PhoneController(platform, scope, store, diagnostics)
    val voicemail = VoicemailBox(ClipVoicemailPlayer(scope), scope, store, diagnostics)

    init {
        phone.onCallStarted = { voicemail.player.stop() }
        RegistrationWatch(scope, store, phone)
    }

    /** Licences and other files that come with the app. */
    fun asset(name: String): InputStream =
        checkNotNull(MeowerApp::class.java.getResourceAsStream("/$name")) { "missing $name" }
}
