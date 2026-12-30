package io.github.starglower.meowersip

import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.engine.DesktopAudio
import io.github.starglower.meowersip.system.Device
import io.github.starglower.meowersip.ui.AppTab
import io.github.starglower.meowersip.ui.Appearance
import io.github.starglower.meowersip.ui.Page
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Window
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * For screenshots: "--demo --tab=people --call=incoming --number=1 --language=de --dark --size=430x860 --shot=file.png".
 * Uses made-up people and never touches the network.
 */
class Demo private constructor(private val options: Map<String, String>) {
    fun start(app: MeowerApp) {
        app.preferences.change { it.copy(language = options["language"] ?: "en", appearance = if ("dark" in options) Appearance.DARK else Appearance.LIGHT) }
        options["size"]?.split('x')?.map(String::toInt)?.let { (width, height) -> app.preferences.change { it.copy(width = width, height = height) } }
        app.scope.launch {
            if (options["tab"] != "setup") {
                app.store.enterDemo()
                app.navigator.tab = AppTab.entries.find { it.name.equals(options["tab"], true) } ?: AppTab.CALLS
                app.navigator.number = options["number"].orEmpty()
                app.phone.connect()
                delay(1_000)
                when (options["call"]) {
                    "outgoing" -> app.phone.place("110")
                    "incoming" -> app.phone.simulateIncoming()
                    "screening" -> app.phone.simulateIncoming(CallPurpose.SCREENING)
                }
            }
            when (options["page"]) {
                "about" -> app.navigator.open(Page.About)
                "scan" -> app.navigator.open(Page.Scan)
            }
            options["shot"]?.let { file ->
                // Proves that the engine of this system loads. Fails loudly if it does not.
                if ("check" in options) File("$file.txt").writeText("${Device.description}\n${DesktopAudio.devices().decodeToString()}\n")
                delay(6_500)
                val bounds = Window.getWindows().filter { it.isShowing }.maxBy { it.width * it.height }.bounds
                val picture = Robot().createScreenCapture(if ("screen" in options) Rectangle(java.awt.Toolkit.getDefaultToolkit().screenSize) else bounds)
                ImageIO.write(picture, "png", File(file))
                exitProcess(0)
            }
        }
    }

    companion object {
        fun from(args: Array<String>): Demo? {
            val options = args.filter { it.startsWith("--") }.associate { it.drop(2).substringBefore('=') to it.substringAfter('=', "") }
            return if ("demo" in options) Demo(options) else null
        }
    }
}
