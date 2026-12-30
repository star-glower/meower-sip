package io.github.starglower.meowersip.system

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

enum class Os { WINDOWS, MAC, LINUX }

object Device {
    val os = System.getProperty("os.name").lowercase().let {
        if ("windows" in it) Os.WINDOWS else if ("mac" in it) Os.MAC else Os.LINUX
    }
    val description = "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}"

    /** Where each system wants an app to keep its files. */
    val folder: File = run {
        val home = System.getProperty("user.home")
        val folder = when (os) {
            Os.WINDOWS -> File(System.getenv("APPDATA") ?: "$home/AppData/Roaming", "Meower SIP")
            Os.MAC -> File(home, "Library/Application Support/Meower SIP")
            Os.LINUX -> File(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.startsWith("/") } ?: "$home/.config", "meower-sip")
        }
        folder.mkdirs()
        ownerOnly(folder, "rwx------")
        folder
    }

    /** The engine and the trusted certificates, which lie next to the app. */
    fun bundled(name: String) = File(checkNotNull(System.getProperty("compose.application.resources.dir")), name)

    /** The program that a person starts, or null when run from Gradle. */
    val launcher: String? = System.getProperty("jpackage.app-path")

    fun ownerOnly(file: File, permissions: String) {
        if (os != Os.WINDOWS) runCatching { Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString(permissions)) }
    }

    /** Runs a tool of the system. Returns what it printed, or null when it is missing or fails. */
    fun run(vararg command: String, input: String = ""): String? = runCatching {
        val process = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        process.outputStream.use { it.write(input.encodeToByteArray()) }
        val output = process.inputStream.readBytes().decodeToString()
        output.takeIf { process.waitFor() == 0 }
    }.getOrNull()
}
