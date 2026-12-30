package io.github.starglower.meowersip

import android.app.Application
import android.content.Context
import android.os.Build
import io.github.starglower.meowersip.data.Diagnostics
import io.github.starglower.meowersip.data.DirectorySync
import io.github.starglower.meowersip.data.KeystoreSecrets
import io.github.starglower.meowersip.data.MediaVoicemailPlayer
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.data.VoicemailBox
import io.github.starglower.meowersip.phone.AndroidPhone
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
        diagnostics = Diagnostics("Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")
        store = Store(noBackupFilesDir, KeystoreSecrets(this))
        navigator = Navigator(store)
        directory = DirectorySync(store, diagnostics)
        phone = PhoneController(AndroidPhone(this, scope, diagnostics), scope, store, diagnostics)
        voicemail = VoicemailBox(MediaVoicemailPlayer(this), scope, store, diagnostics)
        phone.onCallStarted = { voicemail.player.stop() }
        presence = Presence(this, scope, store, phone)
    }

    /** Licences and other files that come with the app. */
    fun asset(name: String) = assets.open(name)
}

val Context.meower get() = applicationContext as MeowerApp
