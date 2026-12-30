import Foundation
import MeowerCore
import Observation

/// Everything the app remembers. In demo mode nothing is written to disk.
@MainActor @Observable
final class Store {
    private(set) var account: SIPAccount?
    private(set) var isDemo = false
    private(set) var contacts: [Contact] = []
    private(set) var history: [CallRecord] = []
    private(set) var directoryAddress = ""
    private(set) var lastSync: Date?
    private(set) var voicemailAddress = ""

    var showsCallsInPhoneApp: Bool {
        didSet { defaults.set(showsCallsInPhoneApp, forKey: "showsCallsInPhoneApp") }
    }

    @ObservationIgnored private let defaults = UserDefaults.standard
    /// Tells the phone that there may be other extensions to watch.
    @ObservationIgnored var contactsChanged: (@MainActor () -> Void)?

    var password: String? { Keychain.get("sip-password") }
    var directoryToken: String? { Keychain.get("directory-token") }
    var voicemailToken: String? { Keychain.get("voicemail-token") }
    var isSetUp: Bool { isDemo || account != nil }

    init() {
        showsCallsInPhoneApp = UserDefaults.standard.bool(forKey: "showsCallsInPhoneApp")
        load()
    }

    private func load() {
        account = defaults.data(forKey: "account").flatMap { try? JSONDecoder().decode(SIPAccount.self, from: $0) }
        directoryAddress = defaults.string(forKey: "directoryAddress") ?? ""
        lastSync = defaults.object(forKey: "lastSync") as? Date
        voicemailAddress = defaults.string(forKey: "voicemailAddress") ?? ""
        contacts = read("contacts.json") ?? []
        history = read("history.json") ?? []
    }

    func save(account: SIPAccount, password: String) {
        if isDemo { leaveDemo() }
        self.account = account
        defaults.set(try? JSONEncoder().encode(account), forKey: "account")
        Keychain.set(password, for: "sip-password")
    }

    /// Removes the account, its password and everything synced or recorded for it.
    func removeAccount() {
        Keychain.remove("sip-password")
        Keychain.remove("directory-token")
        Keychain.remove("voicemail-token")
        for key in ["account", "directoryAddress", "lastSync", "voicemailAddress"] { defaults.removeObject(forKey: key) }
        voicemailAddress = ""
        account = nil
        directoryAddress = ""
        lastSync = nil
        contacts = []
        history = []
        write(contacts, to: "contacts.json")
        write(history, to: "history.json")
    }

    // MARK: Directory

    func saveDirectory(address: String, token: String) {
        directoryAddress = address
        defaults.set(address, forKey: "directoryAddress")
        Keychain.set(token, for: "directory-token")
    }

    func removeDirectory() {
        saveDirectory(address: "", token: "")
        lastSync = nil
        defaults.removeObject(forKey: "lastSync")
        contacts.removeAll { $0.source == .directory }
        persistContacts()
    }

    func apply(directory users: [DirectoryPayload.User]) {
        contacts = ContactBook.merge(directory: users, into: contacts, ownNumber: account?.username ?? "")
        lastSync = .now
        defaults.set(lastSync, forKey: "lastSync")
        persistContacts()
    }

    // MARK: Voicemail list

    func saveVoicemail(address: String, token: String) {
        voicemailAddress = address
        defaults.set(address, forKey: "voicemailAddress")
        Keychain.set(token, for: "voicemail-token")
    }

    func removeVoicemail() {
        Keychain.remove("voicemail-token")
        defaults.removeObject(forKey: "voicemailAddress")
        voicemailAddress = ""
    }

    // MARK: Contacts and history

    func upsert(_ contact: Contact) {
        if let index = contacts.firstIndex(where: { $0.id == contact.id }) {
            contacts[index] = contact
        } else {
            contacts.append(contact)
        }
        persistContacts()
    }

    func delete(_ contact: Contact) {
        contacts.removeAll { $0.id == contact.id }
        persistContacts()
    }

    func toggleFavorite(_ contact: Contact) {
        var changed = contact
        changed.isFavorite.toggle()
        upsert(changed)
    }

    func add(_ record: CallRecord) {
        history = CallHistory.adding(record, to: history)
        if !isDemo { write(history, to: "history.json") }
    }

    func delete(_ record: CallRecord) {
        history.removeAll { $0.id == record.id }
        if !isDemo { write(history, to: "history.json") }
    }

    func clearHistory() {
        history = []
        if !isDemo { write(history, to: "history.json") }
    }

    func name(for number: String) -> String? {
        ContactBook.name(for: number, in: contacts)
    }

    private func persistContacts() {
        if !isDemo { write(contacts, to: "contacts.json") }
        contactsChanged?()
    }

    // MARK: Demo

    func enterDemo() {
        isDemo = true
        account = SIPAccount(server: "demo.invalid", username: "100")
        contacts = [
            Contact(name: "Anna Weber", number: "110", isFavorite: true, source: .directory),
            Contact(name: "Ion Rusu", number: "111", isFavorite: true, source: .directory),
            Contact(name: "Мария Соколова", number: "112", source: .directory),
            Contact(name: "Jonas Becker", number: "120", isFavorite: true, source: .directory),
            Contact(name: "Elena Ciobanu", number: "121", source: .directory),
            Contact(name: "Front desk", number: "200", source: .directory),
        ]
        history = [
            CallRecord(number: "111", name: "Ion Rusu", direction: .incoming, outcome: .missed,
                       date: .now.addingTimeInterval(-600)),
            CallRecord(number: "110", name: "Anna Weber", direction: .outgoing, outcome: .answered,
                       date: .now.addingTimeInterval(-5_400), duration: 184),
            CallRecord(number: "200", name: "Front desk", direction: .incoming, outcome: .answered,
                       date: .now.addingTimeInterval(-90_000), duration: 47),
        ]
    }

    func leaveDemo() {
        isDemo = false
        load()
    }

    // MARK: Files

    private func url(for file: String) -> URL {
        let folder = URL.applicationSupportDirectory
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder.appending(path: file)
    }

    private func read<T: Decodable>(_ file: String) -> T? {
        (try? Data(contentsOf: url(for: file))).flatMap { try? JSONDecoder().decode(T.self, from: $0) }
    }

    private func write<T: Encodable>(_ value: T, to file: String) {
        guard let data = try? JSONEncoder().encode(value) else { return }
        try? data.write(to: url(for: file), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
}
