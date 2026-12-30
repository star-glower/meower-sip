package io.github.starglower.meowersip

import android.app.Application
import android.content.Context
import io.github.starglower.meowersip.data.Diagnostics
import io.github.starglower.meowersip.data.DirectorySync
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.data.VoicemailBox
import io.github.starglower.meowersip.phone.Notifications
import io.github.starglower.meowersip.phone.PhoneController
import io.github.starglower.meowersip.phone.Presence
import io.github.starglower.meowersip.ui.Navigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Holds what lives as long as the process, with or without a screen. */
class MeowerApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var store: Store private set
    lateinit var diagnostics: Diagnostics private set
    lateinit var directory: DirectorySync private set
    lateinit var phone: PhoneController private set
    lateinit var voicemail: VoicemailBox private set
    lateinit var presence: Presence private set
    lateinit var navigator: Navigator private set

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        diagnostics = Diagnostics()
        store = Store(this)
        navigator = Navigator(store)
        directory = DirectorySync(store, diagnostics)
        phone = PhoneController(this, scope, store, diagnostics)
        voicemail = VoicemailBox(this, scope, store, diagnostics)
        phone.onCallStarted = { voicemail.player.stop() }
        presence = Presence(this, scope, store, phone)
    }
}

val Context.meower get() = applicationContext as MeowerApp
