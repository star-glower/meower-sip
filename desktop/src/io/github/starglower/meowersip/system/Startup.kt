package io.github.starglower.meowersip.system

import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import kotlin.concurrent.thread

/** A second start hands its link to the app that is already running, and ends. */
object SingleInstance {
    private val address = UnixDomainSocketAddress.of(File(Device.folder, "running").toPath())

    /** Returns false when another one is running and has been told. */
    fun claim(message: String, onMessage: (String) -> Unit): Boolean {
        val isTold = runCatching {
            SocketChannel.open(address).use { it.write(ByteBuffer.wrap(message.encodeToByteArray())) }
        }.isSuccess
        if (isTold) return false
        runCatching {
            // Left behind by one that did not end properly.
            address.path.toFile().delete()
            val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(address)
            address.path.toFile().deleteOnExit()
            thread(isDaemon = true, name = "meower-instance") {
                while (true) runCatching { server.accept().use { onMessage(read(it)) } }
            }
        }
        return true
    }

    private fun read(channel: SocketChannel): String {
        val buffer = ByteBuffer.allocate(4096)
        while (buffer.hasRemaining() && channel.read(buffer) >= 0) Unit
        return String(buffer.array(), 0, buffer.position(), Charsets.UTF_8)
    }
}

/** Starting with the computer, quietly next to the clock. */
object LoginItem {
    const val QUIET = "--quiet"
    private const val RUN = """HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Run"""
    private val home = System.getProperty("user.home")
    private val file = when (Device.os) {
        Os.MAC -> File(home, "Library/LaunchAgents/io.github.starglower.meowersip.plist")
        else -> File(System.getenv("XDG_CONFIG_HOME") ?: "$home/.config", "autostart/meower-sip.desktop")
    }

    /** Without an installed program there is nothing to start. */
    val isPossible get() = Device.launcher != null

    val isOn get() = if (Device.os == Os.WINDOWS) Device.run("reg", "query", RUN, "/v", "MeowerSIP") != null else file.exists()

    fun set(on: Boolean) {
        val launcher = Device.launcher ?: return
        when {
            Device.os == Os.WINDOWS ->
                WindowsRegistry.write(listOf(RUN to mapOf("MeowerSIP" to if (on) "\"$launcher\" $QUIET" else null)))
            !on -> file.delete()
            else -> {
                file.parentFile.mkdirs()
                file.writeText(if (Device.os == Os.MAC) agent(launcher) else entry(launcher))
            }
        }
    }

    private fun entry(launcher: String) = "[Desktop Entry]\nType=Application\nName=Meower SIP\nExec=\"$launcher\" $QUIET\n"

    private fun agent(launcher: String) = """<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>Label</key><string>io.github.starglower.meowersip</string>
<key>ProgramArguments</key><array><string>$launcher</string><string>$QUIET</string></array>
<key>RunAtLoad</key><true/>
</dict></plist>
"""
}

/** Makes "meower:", "tel:" and "sip:" links open in the app. On a Mac, the app's own description does that. */
object Links {
    private val schemes = listOf("meower", "tel", "sip")

    fun register() {
        val launcher = Device.launcher ?: return
        when (Device.os) {
            Os.MAC -> {}
            Os.WINDOWS -> registerOnWindows(launcher)
            Os.LINUX -> {
                val data = System.getenv("XDG_DATA_HOME") ?: "${System.getProperty("user.home")}/.local/share"
                val file = File(data, "applications/meower-sip-links.desktop")
                val text = "[Desktop Entry]\nType=Application\nName=Meower SIP\nExec=\"$launcher\" %u\nNoDisplay=true\n" +
                    "MimeType=${schemes.joinToString("") { "x-scheme-handler/$it;" }}\n"
                if (runCatching { file.readText() }.getOrNull() == text) return
                file.parentFile.mkdirs()
                file.writeText(text)
                Device.run("update-desktop-database", file.parent)
                Device.run("xdg-mime", "default", file.name, "x-scheme-handler/meower")
            }
        }
    }

    /** "meower:" is ours. For the others, Windows asks the person which app to use. */
    private fun registerOnWindows(launcher: String) {
        val classes = """HKEY_CURRENT_USER\Software\Classes"""
        if (Device.run("reg", "query", """$classes\meower\shell\open\command""", "/ve")?.contains(launcher) == true) return
        val app = """Software\Meower SIP\Capabilities"""
        val links = listOf("meower", "MeowerSIP.Link").flatMap { name ->
            listOf(
                """$classes\$name""" to mapOf("" to "URL:Meower SIP", "URL Protocol" to ""),
                """$classes\$name\shell\open\command""" to mapOf("" to "\"$launcher\" \"%1\""),
            )
        }
        WindowsRegistry.write(
            links + listOf(
                """HKEY_CURRENT_USER\$app""" to mapOf("ApplicationName" to "Meower SIP", "ApplicationDescription" to "Meower SIP"),
                """HKEY_CURRENT_USER\$app\URLAssociations""" to mapOf("tel" to "MeowerSIP.Link", "sip" to "MeowerSIP.Link"),
                """HKEY_CURRENT_USER\Software\RegisteredApplications""" to mapOf("Meower SIP" to app),
            ),
        )
    }
}

private object WindowsRegistry {
    /** Through a file, because quotation marks do not survive a command line. null removes a value. */
    fun write(keys: List<Pair<String, Map<String, String?>>>) {
        fun quote(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val text = buildString {
            append("Windows Registry Editor Version 5.00\r\n")
            for ((key, values) in keys) {
                append("\r\n[$key]\r\n")
                for ((name, value) in values) append(if (name.isEmpty()) "@" else quote(name)).append('=').append(value?.let(::quote) ?: "-").append("\r\n")
            }
        }
        val file = File(Device.folder, "settings.reg")
        // Windows expects UTF-16 with a mark in front.
        file.writeBytes(byteArrayOf(-1, -2) + text.toByteArray(Charsets.UTF_16LE))
        Device.run("reg", "import", file.path)
        file.delete()
    }
}
