package io.github.starglower.meowersip

import io.github.starglower.meowersip.core.*
import io.github.starglower.meowersip.core.CallRecord.Direction
import io.github.starglower.meowersip.core.CallRecord.Outcome
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as Packages/MeowerCore/Tests, so both apps behave alike. */
class CoreTest {
    private fun record(number: String, date: Long = 0, name: String? = null) =
        CallRecord(number, name, Direction.OUTGOING, Outcome.ANSWERED, date)

    @Test fun serverInputIsNormalised() {
        fun parse(text: String) = SipAccount.parseServer(text)?.let { (host, port) -> "$host|${port ?: "-"}" }
        assertEquals("pbx.example.org|-", parse(" pbx.example.org "))
        assertEquals("pbx.example.org|5061", parse("sip:110@pbx.example.org:5061;transport=tls"))
        assertEquals("10.0.0.2|-", parse("https://10.0.0.2/admin/config.php"))
        assertEquals("2001:db8::1|5060", parse("[2001:db8::1]:5060"))
        assertEquals("2001:db8::1|-", parse("2001:db8::1"))
        for (bad in listOf("", "bad server", "pbx:99999", "pbx\";auth_user=x")) assertNull(bad, parse(bad))
    }

    @Test fun usernamesRejectSeparators() {
        assertTrue(SipAccount.isValidUsername("110"))
        assertTrue(SipAccount.isValidUsername("desk.phone_2"))
        for (bad in listOf("", "1;2", "a b")) assertFalse(bad, SipAccount.isValidUsername(bad))
    }

    @Test fun audioEncryptionNeedsTls() {
        assertEquals(1, SipAccount(transport = Transport.TLS).audioEncryption)
        assertEquals(2, SipAccount(transport = Transport.TLS, requireEncryptedAudio = true).audioEncryption)
        assertEquals(0, SipAccount(transport = Transport.UDP, requireEncryptedAudio = true).audioEncryption)
    }

    @Test fun pastedNumbersAreCleaned() {
        assertEquals("110", DialString.clean("sip:110@pbx.example.org"))
        assertEquals("+49301234", DialString.clean("+49 (30) 12-34"))
        assertEquals("*97#", DialString.clean("*97#"))
        assertEquals("", DialString.clean("hello"))
    }

    @Test fun typingADigitSuggestsMatchingExtensions() {
        val contacts = listOf(
            Contact("Anna", "110"), Contact("Ion", "111"), Contact("Kai", "1"), Contact("Lena", "205"), Contact("", "12"),
        )
        val history = listOf(record("111", 100), record("130", 50, "Desk"))
        val found = Suggestion.matching("1", contacts, history, 10)
        assertEquals(listOf("1", "111", "130", "12", "110"), found.map { it.number })
        assertEquals("Desk", found.first { it.number == "130" }.name)
        assertNull(found.first { it.number == "12" }.name)
        assertTrue(Suggestion.matching("", contacts, history).isEmpty())
        assertTrue(Suggestion.matching("9", contacts, history).isEmpty())
        assertEquals(3, Suggestion.matching("1", contacts, history).size)
    }

    @Test fun directorySyncKeepsWhatThePersonMade() {
        val old = listOf(
            Contact("My Anna", "110", isFavorite = true),
            Contact("Ion", "111", isFavorite = true, isSynced = true),
            Contact("Gone", "150", isSynced = true),
        )
        val users = listOf("110" to "Anna Server", "111" to "Ion Rusu", "112" to "112", "100" to "Me", "bad number" to "x")
            .map { (number, name) -> DirectoryPayload.User(number, name) }
        val merged = ContactBook.merge(users, old, "100")
        assertEquals(listOf("110", "111", "112"), merged.map { it.number })
        assertEquals(listOf("My Anna", "Ion Rusu", ""), merged.map { it.name })
        assertTrue(merged[1].isFavorite)
        assertEquals(old[1].id, merged[1].id)
    }

    @Test fun contactSearchAndOrder() {
        val contacts = listOf(Contact("Ștefan", "120"), Contact("Anna", "110"))
        assertEquals(listOf("120"), ContactBook.search("stefan", contacts).map { it.number })
        assertEquals(listOf("110"), ContactBook.search("11", contacts).map { it.number })
        assertEquals(listOf("Anna", "Ștefan"), ContactBook.search("", contacts).map { it.name })
        val rooms = listOf("Room 10", "room 2", "9", "10").map { Contact(it, "1") }
        assertEquals(listOf("9", "10", "room 2", "Room 10"), ContactBook.sorted(rooms).map { it.name })
    }

    @Test fun durations() {
        assertEquals("0:07", durationText(7))
        assertEquals("12:30", durationText(750))
        assertEquals("1:02:05", durationText(3725))
    }

    @Test fun callFailures() {
        assertEquals(CallFailure.BUSY, CallFailure.of(486, "486 Busy Here"))
        assertEquals(CallFailure.NOT_FOUND, CallFailure.of(404, ""))
        assertNull(CallFailure.of(0, "Connection reset by user"))
        assertEquals(CallFailure.NETWORK, CallFailure.of(0, "Connection timed out [110]"))
        assertNull(CallFailure.of(0, ""))
    }

    @Test fun registrationProblems() {
        fun of(reason: String, transport: Transport = Transport.TLS) = RegistrationProblem.of(reason, transport)
        assertEquals(RegistrationProblem.CREDENTIALS, of("401 Unauthorized", Transport.UDP))
        assertEquals(RegistrationProblem.CREDENTIALS, of("403 Forbidden"))
        assertEquals(RegistrationProblem.UNKNOWN_EXTENSION, of("404 Not Found"))
        assertEquals(RegistrationProblem.CERTIFICATE, of("Protocol error [71]"))
        assertEquals(RegistrationProblem.UNREACHABLE, of("Connection refused [111]"))
        assertEquals(RegistrationProblem.TIMEOUT, of("Connection timed out [110]", Transport.UDP))
    }

    @Test fun logsAreRedacted() {
        assertEquals("call to sip:••••••••••56@pbx", Redaction.clean("call to sip:004930123456@pbx"))
        assertEquals("ext 110 at 192.168.1.20:5061", Redaction.clean("ext 110 at 192.168.1.20:5061"))
        assertEquals("[line with credentials removed]", Redaction.clean("Authorization: Digest username=\"110\""))
    }

    @Test fun scriptAddresses() {
        assertEquals("https://pbx.example.org/meower/meower-directory.php", "${ScriptAddress.directory("pbx.example.org")}")
        assertEquals("http://192.168.1.5/dir.php", "${ScriptAddress.directory("http://192.168.1.5/dir.php")}")
        val voicemail = "https://pbx.example.org/meower/meower-voicemail.php"
        assertEquals(voicemail, "${ScriptAddress.voicemail("pbx.example.org")}")
        assertEquals(voicemail, "${ScriptAddress.voicemail("https://pbx.example.org/meower/meower-directory.php")}")
        for (bad in listOf("ftp://pbx", "https://user:pass@pbx", "", "a b", "http://pbx.example.org", "http://8.8.8.8")) {
            assertNull(bad, ScriptAddress.directory(bad))
        }
        for (local in listOf("10.0.0.1", "172.20.0.1", "pbx", "pbx.local", "[fe80::1]")) assertTrue(local, ScriptAddress.isLocal(local))
        for (remote in listOf("172.40.0.1", "pbx.org", "[2001:db8::1]", "10.example.org")) assertFalse(remote, ScriptAddress.isLocal(remote))
    }

    @Test fun serverMarksSayWhatACallIsFor() {
        assertEquals(CallPurpose.ORDINARY to "Ann Baker", CallPurpose.read("Ann Baker"))
        assertEquals(CallPurpose.SCREENING to "Ann", CallPurpose.read("[meower-screen] Ann"))
        assertEquals(CallPurpose.LIVE_VOICEMAIL to "", CallPurpose.read("[meower-live] "))
        assertEquals(CallPurpose.ORDINARY to "Ann [meower-live]", CallPurpose.read("Ann [meower-live]"))
    }

    @Test fun watchedLinesAreTheUsefulExtensions() {
        val contacts = listOf(
            Contact("Zed", "130"), Contact("Anna", "110"), Contact("Mobile", "+49301234567"), Contact("Me", "100"),
            Contact("Ion", "111", isFavorite = true),
        )
        assertEquals(listOf("111", "130", "110"), LineWatch.numbers(contacts, listOf(record("130")), "100"))
        val many = (200..299).map { Contact("", "$it") }
        assertEquals(LineWatch.LIMIT, LineWatch.numbers(many, emptyList(), "100").size)
        assertEquals("*275110", DialString.clean(AskReason.destination("110")))
    }

    private fun wav(vararg samples: Int): ByteArray {
        val out = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVEfmt ".toByteArray()).putInt(16)
        out.putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        out.put("data".toByteArray()).putInt(samples.size * 2)
        samples.forEach { out.putShort(it.toShort()) }
        return out.array()
    }

    @Test fun waveformShowsHowLoudEachPartIs() {
        assertArrayEquals(floatArrayOf(0f, 1f, 0.5f), Waveform.peaks(wav(0, 0, -8000, 100, 4000, 0), 3).toFloatArray(), 0f)
        assertArrayEquals(floatArrayOf(0.005f, 0.005f), Waveform.peaks(wav(10, 10), 2).toFloatArray(), 0f)
        for (bad in listOf("not a recording".toByteArray(), wav(), wav(1, 2, 3).copyOf(30))) {
            assertTrue(Waveform.peaks(bad, 3).isEmpty())
        }
    }

    @Test fun licenceTextReadsAsParagraphs() {
        val text = "Copyright (c) Someone\nAll rights reserved.\n\n\n1. Keep the\n   notice.\n2. No\n   warranty.\n"
        assertEquals(
            "Copyright (c) Someone All rights reserved.\n\n1. Keep the notice.\n\n2. No warranty.", reflowLicense(text),
        )
    }

    @Test fun setupLinkReadsEverything() {
        val key = "a1".repeat(24)
        val link = SetupLink.parse(
            " meower://setup?v=1&server=pbx.example.org&port=5061&transport=tls&extension=110" +
                "&secret=p%26s%2Bs%3B%22w+&directory=$key&voicemail=$key\n",
        )!!
        assertEquals(SipAccount("pbx.example.org", username = "110"), link.account)
        assertEquals("p&s+s;\"w+", link.password)
        assertEquals(key, link.directoryKey)
        assertEquals(key, link.voicemailKey)
        val other = SetupLink.parse("meower://setup?v=1&server=10.0.0.2&port=5160&transport=udp&extension=110&secret=x")!!
        assertEquals(5160, other.account.port)
        assertEquals(Transport.UDP, other.account.transport)
        assertNull(other.directoryKey)
    }

    @Test fun setupLinkRefusesAnythingElse() {
        for (bad in listOf(
            "meower://wake?call=1",
            "https://setup?v=1&server=a.b&extension=110&secret=x",
            "meower://setup?v=2&server=a.b&extension=110&secret=x",
            "meower://setup?v=1&server=a%20b&extension=110&secret=x",
            "meower://setup?v=1&server=a.b&extension=1%0A0&secret=x",
            "meower://setup?v=1&server=a.b&extension=110",
            "meower://setup?v=1&server=a.b&extension=110&secret=x&port=99999",
            "meower://setup?v=1&server=a.b&extension=110&secret=x&transport=carrier-pigeon",
            "meower://setup?v=1&server=a.b&extension=110&secret=%zz",
            "hello",
        )) assertNull(bad, SetupLink.parse(bad))
    }
}
