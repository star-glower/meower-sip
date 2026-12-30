package io.github.starglower.meowersip.data

import io.github.starglower.meowersip.engine.DesktopAudio
import io.github.starglower.meowersip.system.Device
import io.github.starglower.meowersip.system.Os
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json

/**
 * Passwords and access keys, encrypted with a key that the system keeps: Windows ties it to the
 * login, a Mac puts it into the keychain, and Linux into the keyring where there is one.
 */
class SealedSecrets(private val folder: File) : Secrets {
    private val file = File(folder, "secrets.json")
    private val key: SecretKeySpec by lazy { SecretKeySpec(loadKey() ?: newKey(), "AES") }

    private fun values(): Map<String, String> = runCatching { Json.decodeFromString<Map<String, String>>(file.readText()) }.getOrDefault(emptyMap())

    override fun get(name: Secrets.Name): String? = runCatching {
        val bytes = Base64.getDecoder().decode(values()[name.name] ?: return null)
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_LENGTH))
        // The name is authenticated too, so stored values cannot be swapped.
        cipher.updateAAD(name.name.encodeToByteArray())
        cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH).decodeToString()
    }.getOrNull()

    override fun set(name: Secrets.Name, value: String?) {
        if (value.isNullOrEmpty()) {
            write(values() - name.name)
            return
        }
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(name.name.encodeToByteArray())
        val bytes = cipher.iv + cipher.doFinal(value.encodeToByteArray())
        write(values() + (name.name to Base64.getEncoder().encodeToString(bytes)))
    }

    private fun write(values: Map<String, String>) = writePrivately(file, Json.encodeToString(values))

    private fun writePrivately(file: File, text: String) {
        file.createNewFile()
        Device.ownerOnly(file, "rw-------")
        file.writeText(text)
    }

    // The key

    private val keyFile = File(folder, "key")

    private fun loadKey(): ByteArray? {
        val fromSystem = when (Device.os) {
            Os.WINDOWS -> null
            Os.MAC -> Device.run("security", "find-generic-password", "-a", ACCOUNT, "-s", SERVICE, "-w")
            Os.LINUX -> Device.run("secret-tool", "lookup", "service", SERVICE, "account", ACCOUNT)
        }?.trim()
        val stored = runCatching { Base64.getDecoder().decode(fromSystem?.ifEmpty { null } ?: keyFile.readText()) }.getOrNull() ?: return null
        val key = if (Device.os == Os.WINDOWS) DesktopAudio.protect(stored, true) else stored
        return key?.takeIf { it.size == 32 }
    }

    private fun newKey(): ByteArray {
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
        val text = Base64.getEncoder().encodeToString(key)
        when (Device.os) {
            Os.WINDOWS -> {
                val sealed = checkNotNull(DesktopAudio.protect(key, false)) { "Windows would not protect the key" }
                writePrivately(keyFile, Base64.getEncoder().encodeToString(sealed))
            }
            // Through its input: what stands on a command line can be seen by other programs.
            Os.MAC -> Device.run("security", "-i", input = "add-generic-password -U -a $ACCOUNT -s \"$SERVICE\" -w $text\n")
            Os.LINUX -> Device.run("secret-tool", "store", "--label=$SERVICE", "service", SERVICE, "account", ACCOUNT, input = text)
        }
        // Without a keyring, a file that only this person may read has to do.
        if (Device.os != Os.WINDOWS && loadKey()?.contentEquals(key) != true) writePrivately(keyFile, text)
        return key
    }

    private companion object {
        const val SERVICE = "Meower SIP"
        const val ACCOUNT = "meower"
        const val MODE = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}
