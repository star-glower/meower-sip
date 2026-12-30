import Foundation
import Testing
@testable import MeowerCore

@Test func serverInputIsNormalised() throws {
    func parse(_ text: String) -> String? {
        SIPAccount.parseServer(text).map { "\($0.host)|\($0.port.map(String.init) ?? "-")" }
    }
    #expect(parse(" pbx.example.org ") == "pbx.example.org|-")
    #expect(parse("sip:110@pbx.example.org:5061;transport=tls") == "pbx.example.org|5061")
    #expect(parse("https://10.0.0.2/admin/config.php") == "10.0.0.2|-")
    #expect(parse("[2001:db8::1]:5060") == "2001:db8::1|5060")
    #expect(parse("2001:db8::1") == "2001:db8::1|-")
    #expect(parse("") == nil)
    #expect(parse("bad server") == nil)
    #expect(parse("pbx:99999") == nil)
    #expect(parse("pbx\";auth_user=x") == nil)
}

@Test func usernamesRejectSeparators() {
    #expect(SIPAccount.isValidUsername("110"))
    #expect(SIPAccount.isValidUsername("desk.phone_2"))
    #expect(!SIPAccount.isValidUsername(""))
    #expect(!SIPAccount.isValidUsername("1;2"))
    #expect(!SIPAccount.isValidUsername("a b"))
}

@Test func audioEncryptionNeedsTLS() {
    #expect(SIPAccount(transport: .tls).audioEncryption == .whenPossible)
    #expect(SIPAccount(transport: .tls, requireEncryptedAudio: true).audioEncryption == .required)
    #expect(SIPAccount(transport: .udp, requireEncryptedAudio: true).audioEncryption == .off)
}

@Test func pastedNumbersAreCleaned() {
    #expect(DialString.clean("sip:110@pbx.example.org") == "110")
    #expect(DialString.clean("+49 (30) 12-34") == "+49301234")
    #expect(DialString.clean("*97#") == "*97#")
    #expect(DialString.clean("hello") == "")
}

private func record(_ number: String, at seconds: TimeInterval, name: String? = nil) -> CallRecord {
    CallRecord(number: number, name: name, direction: .outgoing, outcome: .answered,
               date: Date(timeIntervalSince1970: seconds))
}

@Test func typingADigitSuggestsMatchingExtensions() {
    let contacts = [
        Contact(name: "Anna", number: "110"),
        Contact(name: "Ion", number: "111"),
        Contact(name: "Kai", number: "1"),
        Contact(name: "Lena", number: "205"),
        Contact(name: "", number: "12"),
    ]
    let history = [record("111", at: 100), record("130", at: 50, name: "Desk")]

    let found = Suggestions.matching("1", contacts: contacts, history: history, limit: 10)
    #expect(found.map(\.number) == ["1", "111", "130", "12", "110"])
    #expect(found.first { $0.number == "130" }?.name == "Desk")
    #expect(found.first { $0.number == "12" }?.name == nil)
    #expect(Suggestions.matching("", contacts: contacts, history: history).isEmpty)
    #expect(Suggestions.matching("9", contacts: contacts, history: history).isEmpty)
    #expect(Suggestions.matching("1", contacts: contacts, history: history).count == 3)
}

@Test func directorySyncKeepsWhatTheUserMade() {
    let old = [
        Contact(name: "My Anna", number: "110", isFavorite: true),
        Contact(name: "Ion", number: "111", isFavorite: true, source: .directory),
        Contact(name: "Gone", number: "150", source: .directory),
    ]
    let users = [
        DirectoryPayload.User(extension: "110", name: "Anna Server"),
        DirectoryPayload.User(extension: "111", name: "Ion Rusu"),
        DirectoryPayload.User(extension: "112", name: "112"),
        DirectoryPayload.User(extension: "100", name: "Me"),
        DirectoryPayload.User(extension: "bad number", name: "x"),
    ]

    let merged = ContactBook.merge(directory: users, into: old, ownNumber: "100")
    #expect(merged.map(\.number) == ["110", "111", "112"])
    #expect(merged[0].name == "My Anna")
    #expect(merged[1].name == "Ion Rusu")
    #expect(merged[1].isFavorite)
    #expect(merged[1].id == old[1].id)
    #expect(merged[2].name == "")
}

@Test func directoryResponseDecodes() throws {
    let json = #"{"version":1,"users":[{"extension":"110","name":"Anna"},{"extension":"111"}]}"#
    let payload = try JSONDecoder().decode(DirectoryPayload.self, from: Data(json.utf8))
    #expect(payload.users.count == 2)
    #expect(payload.users[1].name == nil)
}

@Test func contactSearchMatchesNamesAndNumbers() {
    let contacts = [Contact(name: "Ștefan", number: "120"), Contact(name: "Anna", number: "110")]
    #expect(ContactBook.search("stefan", in: contacts).map(\.number) == ["120"])
    #expect(ContactBook.search("11", in: contacts).map(\.number) == ["110"])
    #expect(ContactBook.search("", in: contacts).map(\.name) == ["Anna", "Ștefan"])
}

@Test func historyIsCapped() {
    var history: [CallRecord] = []
    for index in 0..<(CallHistory.limit + 5) {
        history = CallHistory.adding(record("\(index)", at: Double(index)), to: history)
    }
    #expect(history.count == CallHistory.limit)
    #expect(history.first?.number == "\(CallHistory.limit + 4)")
}

@Test func durations() {
    #expect(CallDuration.text(7) == "0:07")
    #expect(CallDuration.text(750) == "12:30")
    #expect(CallDuration.text(3725) == "1:02:05")
}

@Test func callFailures() {
    #expect(CallFailure(sipCode: 486, reason: "486 Busy Here") == .busy)
    #expect(CallFailure(sipCode: 404, reason: "") == .notFound)
    #expect(CallFailure(sipCode: 0, reason: "Connection reset by user") == nil)
    #expect(CallFailure(sipCode: 0, reason: "Connection timed out [110]") == .network)
    #expect(CallFailure(sipCode: 0, reason: "") == nil)
}

@Test func registrationProblems() {
    #expect(RegistrationProblem(reason: "401 Unauthorized", transport: .udp) == .credentials)
    #expect(RegistrationProblem(reason: "403 Forbidden", transport: .tls) == .credentials)
    #expect(RegistrationProblem(reason: "404 Not Found", transport: .tls) == .unknownExtension)
    #expect(RegistrationProblem(reason: "Protocol error [71]", transport: .tls) == .certificate)
    #expect(RegistrationProblem(reason: "Connection refused [111]", transport: .tls) == .unreachable)
    #expect(RegistrationProblem(reason: "Connection timed out [110]", transport: .udp) == .timeout)
    #expect(RegistrationProblem.credentials.stopsRetrying)
    #expect(!RegistrationProblem.unreachable.stopsRetrying)
}

@Test func logsAreRedacted() {
    #expect(Redaction.clean("call to sip:004930123456@pbx") == "call to sip:••••••••••56@pbx")
    #expect(Redaction.clean("ext 110 at 192.168.1.20:5061") == "ext 110 at 192.168.1.20:5061")
    #expect(Redaction.clean("Authorization: Digest username=\"110\"") == "[line with credentials removed]")
}

@Test func directoryAddresses() {
    #expect(DirectoryAddress.url(from: "pbx.example.org")?.absoluteString
            == "https://pbx.example.org/meower/meower-directory.php")
    #expect(DirectoryAddress.url(from: "http://192.168.1.5/dir.php")?.absoluteString == "http://192.168.1.5/dir.php")
    #expect(DirectoryAddress.url(from: "ftp://pbx") == nil)
    #expect(DirectoryAddress.url(from: "https://user:pass@pbx") == nil)
    #expect(DirectoryAddress.url(from: "") == nil)
}

@Test func serverMarksSayWhatACallIsFor() {
    #expect(CallPurpose.read("Ann Baker") == (.ordinary, "Ann Baker"))
    #expect(CallPurpose.read("[meower-screen] Ann") == (.screening, "Ann"))
    #expect(CallPurpose.read("[meower-live] Ann") == (.liveVoicemail, "Ann"))
    #expect(CallPurpose.read("[meower-live] ") == (.liveVoicemail, ""))
    #expect(CallPurpose.read("Ann [meower-live]") == (.ordinary, "Ann [meower-live]"))
}

@Test func watchedLinesAreTheUsefulExtensions() {
    let contacts = [
        Contact(name: "Zed", number: "130"),
        Contact(name: "Anna", number: "110"),
        Contact(name: "Mobile", number: "+49301234567"),
        Contact(name: "Me", number: "100"),
        Contact(name: "Ion", number: "111", isFavorite: true),
    ]
    let history = [CallRecord(number: "130", name: nil, direction: .outgoing, outcome: .answered, date: .now)]
    #expect(LineWatch.numbers(contacts: contacts, history: history, ownNumber: "100") == ["111", "130", "110"])

    let many = (200..<300).map { Contact(name: "", number: String($0)) }
    #expect(LineWatch.numbers(contacts: many, history: [], ownNumber: "100").count == LineWatch.limit)
}

/// A 16-bit mono WAV file holding these samples.
private func wav(_ samples: [Int16]) -> Data {
    var data = Data()
    func text(_ value: String) { data.append(contentsOf: value.utf8) }
    func number(_ value: Int, _ length: Int) {
        for byte in 0..<length { data.append(UInt8(truncatingIfNeeded: value >> (8 * byte))) }
    }
    text("RIFF"); number(36 + samples.count * 2, 4); text("WAVE")
    text("fmt "); number(16, 4); number(1, 2); number(1, 2); number(8000, 4); number(16000, 4); number(2, 2); number(16, 2)
    text("data"); number(samples.count * 2, 4)
    samples.forEach { number(Int($0), 2) }
    return data
}

@Test func waveformShowsHowLoudEachPartIs() {
    let peaks = Waveform.peaks(wav: wav([0, 0, -8000, 100, 4000, 0]), count: 3)
    #expect(peaks == [0, 1, 0.5])
    #expect(Waveform.peaks(wav: wav([10, 10]), count: 2) == [0.005, 0.005])
    #expect(Waveform.peaks(wav: Data("not a recording".utf8), count: 3).isEmpty)
    #expect(Waveform.peaks(wav: wav([]), count: 3).isEmpty)
    #expect(Waveform.peaks(wav: wav([1, 2, 3]).prefix(30), count: 3).isEmpty)
}

@Test func voicemailListAndAddress() throws {
    let json = Data(#"{"version":1,"messages":[{"id":"1-2","folder":"INBOX","from":"111","name":"","date":5,"seconds":7}]}"#.utf8)
    let message = try #require(try JSONDecoder().decode(VoicemailPayload.self, from: json).messages.first)
    #expect(message.isNew && message.seconds == 7)

    let expected = "https://pbx.example.org/meower/meower-voicemail.php"
    #expect(VoicemailAddress.url(from: "pbx.example.org")?.absoluteString == expected)
    #expect(VoicemailAddress.url(from: "https://pbx.example.org/meower/meower-directory.php")?.absoluteString == expected)
    #expect(VoicemailAddress.url(from: "ftp://pbx.example.org") == nil)
}

@Test func licenceTextReadsAsParagraphs() {
    let text = "Copyright (c) Someone\nAll rights reserved.\n\n\n1. Keep the\n   notice.\n2. No\n   warranty.\n"
    #expect(LicenseText.reflow(text) == "Copyright (c) Someone All rights reserved.\n\n1. Keep the notice.\n\n2. No warranty.")
}

@Test func askReasonDestination() {
    #expect(AskReason.destination(for: "110") == "*275110")
    #expect(DialString.clean(AskReason.destination(for: "110")) == "*275110")
}

@Suite struct SetupLinkTests {
    let key = String(repeating: "a1", count: 24)

    @Test func readsEverything() throws {
        let link = try #require(SetupLink(
            " meower://setup?v=1&server=pbx.example.org&port=5061&transport=tls&extension=110"
                + "&secret=p%26s%2Bs%3B%22w&directory=\(key)&voicemail=\(key)\n"
        ))
        #expect(link.account == SIPAccount(server: "pbx.example.org", username: "110"))
        #expect(link.password == "p&s+s;\"w")
        #expect(link.directoryKey == key)
        #expect(link.voicemailKey == key)
    }

    @Test func keepsUnusualPorts() {
        let link = SetupLink("meower://setup?v=1&server=10.0.0.2&port=5160&transport=udp&extension=110&secret=x")
        #expect(link?.account.port == 5160)
        #expect(link?.account.transport == .udp)
        #expect(link?.directoryKey == nil)
    }

    @Test(arguments: [
        "meower://wake?call=1",
        "https://setup?v=1&server=a.b&extension=110&secret=x",
        "meower://setup?v=2&server=a.b&extension=110&secret=x",
        "meower://setup?v=1&server=a%20b&extension=110&secret=x",
        "meower://setup?v=1&server=a.b&extension=1%0A0&secret=x",
        "meower://setup?v=1&server=a.b&extension=110",
        "meower://setup?v=1&server=a.b&extension=110&secret=x&port=99999",
        "meower://setup?v=1&server=a.b&extension=110&secret=x&transport=carrier-pigeon",
        "hello",
    ])
    func refusesAnythingElse(_ text: String) {
        #expect(SetupLink(text) == nil)
    }
}
