package io.github.starglower.meowersip.data

import io.github.starglower.meowersip.core.CallRecord
import io.github.starglower.meowersip.core.Contact
import io.github.starglower.meowersip.core.ContactBook
import io.github.starglower.meowersip.core.DirectoryPayload
import io.github.starglower.meowersip.core.SipAccount
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the app remembers. In demo mode nothing is written to disk. */
class Store(private val folder: File, private val secrets: Secrets) {
    @Serializable
    data class Settings(
        val account: SipAccount? = null,
        val directoryAddress: String = "",
        val lastSync: Long? = null,
        val voicemailAddress: String = "",
        val stayReachable: Boolean = true,
        val askBeforeTransfer: Boolean = true,
    )

    data class State(
        val settings: Settings = Settings(),
        val isDemo: Boolean = false,
        val contacts: List<Contact> = emptyList(),
        val history: List<CallRecord> = emptyList(),
    ) {
        val account get() = settings.account
        val isSetUp get() = isDemo || account != null
    }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<State> = _state.asStateFlow()
    val now get() = _state.value

    val password get() = secrets[Secrets.Name.SIP_PASSWORD]
    val directoryToken get() = secrets[Secrets.Name.DIRECTORY_TOKEN]
    val voicemailToken get() = secrets[Secrets.Name.VOICEMAIL_TOKEN]

    fun save(account: SipAccount, password: String) {
        if (now.isDemo) leaveDemo()
        secrets[Secrets.Name.SIP_PASSWORD] = password
        change { it.copy(account = account) }
    }

    /** Removes the account, its password and everything synced or recorded for it. */
    fun removeAccount() {
        Secrets.Name.entries.forEach { secrets[it] = null }
        _state.value = State(
            Settings(stayReachable = now.settings.stayReachable, askBeforeTransfer = now.settings.askBeforeTransfer),
        )
        write()
    }

    fun setStayReachable(on: Boolean) = change { it.copy(stayReachable = on) }
    fun setAskBeforeTransfer(on: Boolean) = change { it.copy(askBeforeTransfer = on) }

    // Directory

    fun saveDirectory(address: String, token: String) {
        secrets[Secrets.Name.DIRECTORY_TOKEN] = token
        change { it.copy(directoryAddress = address) }
    }

    fun removeDirectory() {
        secrets[Secrets.Name.DIRECTORY_TOKEN] = null
        change { it.copy(directoryAddress = "", lastSync = null) }
        changeContacts { contacts -> contacts.filterNot { it.isSynced } }
    }

    fun apply(users: List<DirectoryPayload.User>) {
        change { it.copy(lastSync = System.currentTimeMillis()) }
        changeContacts { ContactBook.merge(users, it, now.account?.username.orEmpty()) }
    }

    // Voicemail list

    fun saveVoicemail(address: String, token: String) {
        secrets[Secrets.Name.VOICEMAIL_TOKEN] = token
        change { it.copy(voicemailAddress = address) }
    }

    fun removeVoicemail() = saveVoicemail("", "")

    // Contacts and history

    fun upsert(contact: Contact) = changeContacts { contacts ->
        if (contacts.any { it.id == contact.id }) contacts.map { if (it.id == contact.id) contact else it }
        else contacts + contact
    }

    fun delete(contact: Contact) = changeContacts { contacts -> contacts.filterNot { it.id == contact.id } }
    fun toggleFavorite(contact: Contact) = upsert(contact.copy(isFavorite = !contact.isFavorite))
    fun name(number: String) = ContactBook.name(number, now.contacts)

    fun add(record: CallRecord) = changeHistory { (listOf(record) + it).take(CallRecord.LIMIT) }
    fun delete(record: CallRecord) = changeHistory { history -> history.filterNot { it.id == record.id } }
    fun clearHistory() = changeHistory { emptyList() }

    // Demo

    fun enterDemo() {
        val time = System.currentTimeMillis()
        _state.value = State(
            Settings(account = SipAccount("demo.invalid", username = "100"), stayReachable = false),
            isDemo = true,
            contacts = listOf(
                Contact("Anna Weber", "110", isFavorite = true, isSynced = true),
                Contact("Ion Rusu", "111", isFavorite = true, isSynced = true),
                Contact("Мария Соколова", "112", isSynced = true),
                Contact("Jonas Becker", "120", isFavorite = true, isSynced = true),
                Contact("Elena Ciobanu", "121", isSynced = true),
                Contact("Front desk", "200", isSynced = true),
            ),
            history = listOf(
                CallRecord("111", "Ion Rusu", CallRecord.Direction.INCOMING, CallRecord.Outcome.MISSED, time - 600_000),
                CallRecord("110", "Anna Weber", CallRecord.Direction.OUTGOING, CallRecord.Outcome.ANSWERED, time - 5_400_000, 184),
                CallRecord("200", "Front desk", CallRecord.Direction.INCOMING, CallRecord.Outcome.ANSWERED, time - 90_000_000, 47),
            ),
        )
    }

    fun leaveDemo() {
        _state.value = load()
    }

    // Files

    private fun change(edit: (Settings) -> Settings) {
        _state.update { it.copy(settings = edit(it.settings)) }
        if (!now.isDemo) write("settings.json", now.settings)
    }

    private fun changeContacts(edit: (List<Contact>) -> List<Contact>) {
        _state.update { it.copy(contacts = edit(it.contacts)) }
        if (!now.isDemo) write("contacts.json", now.contacts)
    }

    private fun changeHistory(edit: (List<CallRecord>) -> List<CallRecord>) {
        _state.update { it.copy(history = edit(it.history)) }
        if (!now.isDemo) write("history.json", now.history)
    }

    private fun write() {
        write("settings.json", now.settings)
        write("contacts.json", now.contacts)
        write("history.json", now.history)
    }

    private fun load() = State(
        read("settings.json") ?: Settings(),
        contacts = read("contacts.json") ?: emptyList(),
        history = read("history.json") ?: emptyList(),
    )

    private inline fun <reified T> read(name: String): T? =
        runCatching { json.decodeFromString<T>(File(folder, name).readText()) }.getOrNull()

    private inline fun <reified T> write(name: String, value: T) {
        try {
            // Written next to the old one first, so that a crash never leaves half a file.
            val part = File(folder, "$name.part")
            part.writeText(json.encodeToString(value))
            Files.move(part.toPath(), File(folder, name).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            // No space left: the app goes on with what it has in memory.
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
