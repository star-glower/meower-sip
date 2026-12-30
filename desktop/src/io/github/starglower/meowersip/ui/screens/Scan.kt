package io.github.starglower.meowersip.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.SetupLink
import io.github.starglower.meowersip.ui.EmptyState
import io.github.starglower.meowersip.ui.Frame
import io.github.starglower.meowersip.ui.LocalNavigator
import io.github.starglower.meowersip.ui.TextClipboard
import io.github.starglower.meowersip.ui.glass.GlassButton
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.t
import java.awt.FileDialog
import java.awt.Frame as AwtFrame
import java.awt.Image
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Takes the setup code from the FreePBX page as a copied link or as a picture of the QR code. */
@Composable
fun ScanScreen() {
    val nav = LocalNavigator.current
    var isWrong by remember { mutableStateOf(false) }
    fun use(text: String?) {
        val link = text?.let(SetupLink::parse)
        if (link == null) isWrong = true else nav.openAccount(link)
    }
    Frame(header = t(R.string.setup_scan), onBack = { nav.back() }) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.widthIn(max = 520.dp)) {
                EmptyState(Icons.Rounded.QrCode2, t(R.string.desktop_code_title), t(R.string.desktop_code_text)) {
                    Column(Modifier.widthIn(max = 360.dp), Arrangement.spacedBy(13.dp), Alignment.CenterHorizontally) {
                        GlassButton(t(R.string.common_paste), {
                            use(TextClipboard.pastePicture()?.let(::readCode) ?: TextClipboard.paste())
                        }, Modifier.fillMaxWidth(), Icons.Rounded.ContentPaste, isProminent = true)
                        GlassButton(t(R.string.desktop_code_file), {
                            chooseFile()?.let { file -> use(runCatching { ImageIO.read(file) }.getOrNull()?.let(::readCode)) }
                        }, Modifier.fillMaxWidth(), Icons.Rounded.Image)
                        if (isWrong) Text(t(R.string.scan_invalid), color = palette.red, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

private fun chooseFile(): File? {
    val dialog = FileDialog(null as AwtFrame?, "", FileDialog.LOAD)
    dialog.isVisible = true
    return dialog.files.firstOrNull()
}

private fun readCode(picture: Image): String? {
    val width = picture.getWidth(null)
    val height = picture.getHeight(null)
    if (width !in 1..8000 || height !in 1..8000) return null
    // On white, because the squares of the code may stand on nothing.
    val flat = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    flat.createGraphics().run {
        color = java.awt.Color.WHITE
        fillRect(0, 0, width, height)
        drawImage(picture, 0, 0, null)
        dispose()
    }
    val source = RGBLuminanceSource(width, height, flat.getRGB(0, 0, width, height, null, 0, width))
    return try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: ReaderException) {
        null
    }
}
