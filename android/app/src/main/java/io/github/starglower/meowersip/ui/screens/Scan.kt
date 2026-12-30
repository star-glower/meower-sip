package io.github.starglower.meowersip.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.SetupLink
import io.github.starglower.meowersip.ui.EmptyState
import io.github.starglower.meowersip.ui.Frame
import io.github.starglower.meowersip.ui.LocalNavigator
import io.github.starglower.meowersip.ui.glass.GlassButton
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.glass.glass
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.t
import java.util.concurrent.Executors
import kotlinx.coroutines.launch

/** Reads the setup code from the FreePBX page, with the camera or as a pasted link. */
@Composable
fun ScanScreen() {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    fun isAllowed() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    /** null until the person has answered the camera question. */
    var mayUseCamera by remember { mutableStateOf(if (isAllowed()) true else null) }
    var isWrongCode by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mayUseCamera = it }
    LaunchedEffect(Unit) { if (mayUseCamera == null) request.launch(Manifest.permission.CAMERA) }
    // Back from Android's settings.
    LifecycleResumeEffect(Unit) {
        if (isAllowed()) mayUseCamera = true
        onPauseOrDispose {}
    }
    fun read(text: String) {
        val link = SetupLink.parse(text)
        if (link == null) isWrongCode = true else nav.openAccount(link)
    }

    Frame(
        header = t(R.string.setup_scan), onBack = { nav.back() },
        actions = {
            GlassIcon(Icons.Rounded.ContentPaste, t(R.string.common_paste), {
                scope.launch {
                    val clip = clipboard.getClipEntry()?.clipData
                    if (clip != null && clip.itemCount > 0) read(clip.getItemAt(0).coerceToText(context).toString())
                }
            })
        },
        bottom = {
            Text(
                t(if (isWrongCode) R.string.scan_invalid else R.string.scan_hint),
                Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 15.dp), textAlign = TextAlign.Center,
            )
        },
    ) { padding ->
        if (mayUseCamera == true) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CodeScanner(::read)
                Box(Modifier.size(250.dp).border(4.dp, palette.accent, RoundedCornerShape(36.dp)))
            }
        } else if (mayUseCamera == false) {
            Box(Modifier.padding(padding)) {
                EmptyState(Icons.Rounded.QrCodeScanner, t(R.string.setup_scan), t(R.string.scan_camera)) {
                    GlassButton(t(R.string.alert_openSettings), {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    })
                }
            }
        }
    }
}

@Composable
private fun CodeScanner(found: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val worker = remember { Executors.newSingleThreadExecutor() }
    val controller = remember { LifecycleCameraController(context) }
    DisposableEffect(owner) {
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        controller.setImageAnalysisAnalyzer(worker) { image ->
            val text = image.use(::readCode)
            if (text != null) context.mainExecutor.execute { found(text) }
        }
        controller.bindToLifecycle(owner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            worker.shutdown()
        }
    }
    // The compatible mode draws into the window, so that the glass on top can bend the picture.
    AndroidView(
        { PreviewView(it).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; this.controller = controller } },
        Modifier.fillMaxSize(),
    )
}

/** The brightness plane is all a QR code needs. */
private fun readCode(image: ImageProxy): String? {
    val plane = image.planes[0]
    val data = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
    if (data.size < plane.rowStride * (image.height - 1) + image.width) return null
    val full = data.copyOf(plane.rowStride * image.height)
    val source = PlanarYUVLuminanceSource(full, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
    return try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: ReaderException) {
        null
    }
}
