package io.github.starglower.meowersip.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import io.github.starglower.meowersip.data.Diagnostics
import io.github.starglower.meowersip.engine.SipEngine
import kotlinx.coroutines.CoroutineScope

class AndroidPhone(private val context: Context, scope: CoroutineScope, diagnostics: Diagnostics) : PhonePlatform {
    override val audio = TelecomAudio(context, scope, diagnostics)
    override fun newEngine() = SipEngine(context)
    override fun showMissed(call: ActiveCall) = Notifications.showMissed(context, call)
    override fun hasMicrophone() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}
