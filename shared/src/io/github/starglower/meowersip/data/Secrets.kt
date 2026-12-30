package io.github.starglower.meowersip.data

/** Passwords and access keys, kept the way each system keeps such things. */
interface Secrets {
    enum class Name { SIP_PASSWORD, DIRECTORY_TOKEN, VOICEMAIL_TOKEN }

    operator fun get(name: Name): String?
    operator fun set(name: Name, value: String?)
}
