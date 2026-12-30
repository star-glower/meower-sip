package io.github.starglower.meowersip.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.starglower.meowersip.R

private enum class Need(val title: Int, val icon: ImageVector) {
    MICROPHONE(R.string.reach_microphone, Icons.Rounded.Mic),
    NOTIFICATIONS(R.string.reach_notifications, Icons.Rounded.NotificationsActive),
    SCREEN(R.string.reach_screen, Icons.Rounded.Lock),
    BATTERY(R.string.reach_battery, Icons.Rounded.BatteryChargingFull);

    fun isMet(context: Context): Boolean = when (this) {
        MICROPHONE -> context.isAllowed(Manifest.permission.RECORD_AUDIO)
        NOTIFICATIONS -> context.isAllowed(Manifest.permission.POST_NOTIFICATIONS)
        SCREEN -> context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        BATTERY -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }

    private fun Context.isAllowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

/** What Android still has to be asked for before calls can come through. Gone once all is granted. */
@SuppressLint("BatteryLife")
@Composable
fun Reachability(staysReachable: Boolean) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun missing() = Need.entries.filter { (it != Need.BATTERY || staysReachable) && !it.isMet(context) }
    var needs by remember(staysReachable) { mutableStateOf(missing()) }
    LifecycleResumeEffect(staysReachable) {
        needs = missing()
        onPauseOrDispose {}
    }
    var asked by remember { mutableStateOf("") }
    fun openSettings(action: String) {
        val intent = Intent(action, "package:${context.packageName}".toUri())
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        needs = missing()
        // After two refusals Android no longer asks, so only its settings are left.
        if (!granted && activity?.shouldShowRequestPermissionRationale(asked) == false) {
            openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        }
    }
    fun ask(permission: String) {
        asked = permission
        request.launch(permission)
    }

    if (needs.isEmpty()) return
    Group(t(R.string.reach_missing)) {
        needs.forEachIndexed { index, need ->
            if (index > 0) Line()
            ListRow(t(need.title), icon = need.icon, onClick = {
                when (need) {
                    Need.MICROPHONE -> ask(Manifest.permission.RECORD_AUDIO)
                    Need.NOTIFICATIONS -> ask(Manifest.permission.POST_NOTIFICATIONS)
                    Need.SCREEN -> openSettings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                    Need.BATTERY -> openSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                }
            }) { Text(t(R.string.reach_allow), style = Type.headline, color = palette.accent) }
        }
    }
}
