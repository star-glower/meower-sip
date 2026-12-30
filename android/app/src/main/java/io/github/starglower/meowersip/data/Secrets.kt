package io.github.starglower.meowersip.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Passwords and access keys, encrypted with a key that never leaves this device's secure storage. */
class Secrets(context: Context) {
    enum class Name { SIP_PASSWORD, DIRECTORY_TOKEN, VOICEMAIL_TOKEN }

    private val file = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    operator fun get(name: Name): String? = runCatching {
        val bytes = Base64.decode(file.getString(name.name, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_LENGTH))
        // The name is authenticated too, so stored values cannot be swapped.
        cipher.updateAAD(name.name.encodeToByteArray())
        cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH).decodeToString()
    }.getOrNull()

    operator fun set(name: Name, value: String?) {
        if (value.isNullOrEmpty()) {
            file.edit { remove(name.name) }
            return
        }
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(name.name.encodeToByteArray())
        val bytes = cipher.iv + cipher.doFinal(value.encodeToByteArray())
        file.edit { putString(name.name, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "meower"
        const val MODE = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}
