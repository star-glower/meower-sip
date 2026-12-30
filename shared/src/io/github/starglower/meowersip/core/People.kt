package io.github.starglower.meowersip.core

import java.text.Collator
import java.text.Normalizer
import java.util.UUID
import kotlinx.serialization.Serializable

object DialString {
    /** Keeps only what can be dialled. "sip:110@host" becomes "110", "+49 (30) 12-34" becomes "+49301234". */
    fun clean(input: String): String {
        var text = input.trim()
        listOf("sips:", "sip:", "tel:").firstOrNull { text.startsWith(it, ignoreCase = true) }
            ?.let { text = text.drop(it.length).substringBefore('@') }
        return text.filter { it in "0123456789*#+" }.take(40)
    }
}

@Serializable
data class Contact(
    val name: String,
    val number: String,
    val isFavorite: Boolean = false,
    /** True for entries from the server's directory. */
    val isSynced: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
) {
    val title get() = name.ifEmpty { number }
}

/** The server's extension list, as written by companion/meower-directory.php. */
@Serializable
data class DirectoryPayload(val version: Int, val users: List<User>) {
    @Serializable
    data class User(val extension: String, val name: String? = null)
}

object ContactBook {
    /**
     * Replaces the synced entries with a fresh list and keeps everything the person made.
     * An entry added by hand wins over a synced one with the same number.
     */
    fun merge(users: List<DirectoryPayload.User>, contacts: List<Contact>, ownNumber: String): List<Contact> {
        val (synced, manual) = contacts.partition { it.isSynced }
        val previous = synced.associateBy { it.number }
        val seen = manual.mapTo(mutableSetOf(ownNumber)) { it.number }
        return manual + users.take(2000).mapNotNull { user ->
            val number = user.extension.trim()
            if (!SipAccount.isValidUsername(number) || !seen.add(number)) return@mapNotNull null
            val name = user.name.orEmpty().trim().take(80).takeIf { it != number }.orEmpty()
            previous[number]?.copy(name = name) ?: Contact(name, number, isSynced = true)
        }
    }

    /** Name for display, or null when only the number is known. */
    fun name(number: String, contacts: List<Contact>): String? =
        contacts.firstOrNull { it.number == number && it.name.isNotEmpty() }?.name

    fun sorted(contacts: List<Contact>): List<Contact> = contacts.sortedWith { a, b -> compareNaturally(a.title, b.title) }

    fun search(query: String, contacts: List<Contact>): List<Contact> {
        val text = query.trim()
        if (text.isEmpty()) return sorted(contacts)
        val plain = withoutAccents(text)
        return sorted(contacts.filter { text in it.number || plain in withoutAccents(it.name) })
    }

    private val accents = Regex("\\p{M}+")
    private fun withoutAccents(text: String) =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(accents, "").lowercase()

    private val parts = Regex("[0-9]+|[^0-9]+")

    /** "Room 2" before "Room 10", ignoring upper and lower case. */
    fun compareNaturally(a: String, b: String): Int {
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        val left = parts.findAll(a).map { it.value }.toList()
        val right = parts.findAll(b).map { it.value }.toList()
        for ((x, y) in left.zip(right)) {
            val order = if (x[0] in '0'..'9' && y[0] in '0'..'9') x.toBigInteger().compareTo(y.toBigInteger())
            else collator.compare(x, y)
            if (order != 0) return order
        }
        return if (left.size != right.size) left.size - right.size else a.compareTo(b)
    }
}

data class Suggestion(val number: String, val name: String?) {
    companion object {
        /**
         * 3CX-style: typing "1" offers every known number starting with 1.
         * An exact match comes first, then recently called numbers, then numeric order.
         */
        fun matching(
            input: String, contacts: List<Contact>, history: List<CallRecord>, limit: Int = 3,
        ): List<Suggestion> {
            if (input.isEmpty()) return emptyList()
            val lastUse = history.groupBy { it.number }.mapValues { (_, records) -> records.maxOf { it.date } }
            val found = mutableMapOf<String, String?>()
            for (contact in contacts) {
                if (contact.number.startsWith(input) && (contact.number !in found || contact.name.isNotEmpty())) {
                    found[contact.number] = contact.name.ifEmpty { null }
                }
            }
            for (record in history) {
                if (record.number.startsWith(input) && found[record.number] == null) found[record.number] = record.name
            }
            return found.keys
                .sortedWith(
                    compareByDescending<String> { it == input }
                        .thenByDescending { lastUse[it] ?: Long.MIN_VALUE }
                        .then(ContactBook::compareNaturally),
                )
                .take(limit)
                .map { Suggestion(it, found[it]) }
        }
    }
}

/** What another extension is doing, as far as the server says. */
enum class LineState { FREE, RINGING, BUSY, OFFLINE }

/** The "Ask reason" button: the server entry in companion/screening/meower-screen.conf. */
object AskReason {
    /** Watched like an extension. An answer means the server can do it. */
    const val LINE = "*275"

    /** Where a phone hands a ringing call so its caller is asked and the phone rings again. */
    fun destination(extension: String) = LINE + extension
}

object LineWatch {
    /** The server is asked about each one separately, so the list is kept short. */
    const val LIMIT = 60

    /**
     * Which extensions to follow: favourites first, then the ones called lately, then the rest.
     * Only internal extensions have a state; outside numbers are left out.
     */
    fun numbers(contacts: List<Contact>, history: List<CallRecord>, ownNumber: String): List<String> {
        val sorted = ContactBook.sorted(contacts)
        return (sorted.filter { it.isFavorite }.map { it.number } + history.map { it.number } + sorted.map { it.number })
            .filter { it != ownNumber && it.length in 2..6 && it.all { digit -> digit in '0'..'9' } }
            .distinct()
            .take(LIMIT)
    }
}
