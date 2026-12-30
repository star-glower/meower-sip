import MeowerCore
import SwiftUI

/// Registers with the server and, if that fails, offers the likely fix.
struct ConnectionCheckView: View {
    let account: SIPAccount
    let password: String
    var link: SetupLink?
    let retryWith: (SIPAccount) -> Void

    @Environment(AppModel.self) private var model
    @Environment(Store.self) private var store
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss
    @Environment(\.closeSetup) private var closeSetup

    @State private var problem: RegistrationProblem?
    @State private var isChecking = true
    @State private var attempt = 0
    @State private var showDirectory = false

    var body: some View {
        VStack(spacing: 18) {
            Spacer()
            icon
            Text(title)
                .font(.title2.bold())
                .multilineTextAlignment(.center)
            Text(message)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            if !isChecking, problem != nil, !phone.lastRegistrationError.isEmpty {
                Text(phone.lastRegistrationError)
                    .font(.footnote.monospaced())
                    .foregroundStyle(.tertiary)
            }
            Spacer()
            if !isChecking {
                actions.controlSize(.large)
            }
        }
        .frame(maxWidth: 440)
        .padding(24)
        .frame(maxWidth: .infinity)
        .background { AmbientBackground() }
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $showDirectory) {
            DirectoryFormView(onDone: { closeSetup() })
        }
        .task(id: attempt) {
            // Coming back from the directory screen must not start over.
            guard !showDirectory, isChecking else { return }
            problem = await phone.check(account: account, password: password)
            if problem == nil {
                store.save(account: account, password: password)
                if let link { useFeatures(of: link) }
            }
            isChecking = false
        }
    }

    /// The code says which server features are on for this extension; anything older is out of date.
    private func useFeatures(of link: SetupLink) {
        if let key = link.directoryKey {
            store.saveDirectory(address: link.account.server, token: key)
            Task { await model.syncDirectory() }
        } else {
            store.removeDirectory()
        }
        if let key = link.voicemailKey {
            store.saveVoicemail(address: link.account.server, token: key)
        } else {
            store.removeVoicemail()
        }
    }

    @ViewBuilder private var icon: some View {
        if isChecking {
            ProgressView().controlSize(.extraLarge)
        } else {
            Image(systemName: problem == nil ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                .font(.system(size: 64))
                .foregroundStyle(problem == nil ? Color.green : Color.orange)
        }
    }

    private var title: String {
        if isChecking { return lang("check.running") }
        guard let problem else { return lang("check.success") }
        return lang.title(for: problem)
    }

    private var message: String {
        if isChecking { return lang("check.runningHint") }
        guard let problem else { return String(format: lang("check.successHint"), account.username) }
        return lang.advice(for: problem)
    }

    @ViewBuilder private var actions: some View {
        GlassEffectContainer(spacing: 12) {
            VStack(spacing: 12) {
                if let problem {
                    if problem == .certificate, account.verifyCertificate {
                        secondary(lang("check.trustAnyway")) {
                            var changed = account
                            changed.verifyCertificate = false
                            retryWith(changed)
                        }
                    }
                    if account.transport == .tls, problem == .unreachable || problem == .timeout {
                        secondary(lang("check.useUDP")) {
                            var changed = account
                            changed.transport = .udp
                            changed.port = nil
                            retryWith(changed)
                        }
                    }
                    secondary(lang("check.retry")) {
                        isChecking = true
                        attempt += 1
                    }
                    primary(lang("check.edit")) { dismiss() }
                } else {
                    if store.directoryAddress.isEmpty, link == nil {
                        secondary(lang("check.addDirectory")) { showDirectory = true }
                    }
                    primary(lang("common.done")) { closeSetup() }
                }
            }
        }
    }

    private func primary(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { Text(title).font(.headline).frame(maxWidth: .infinity) }
            .buttonStyle(.glassProminent)
    }

    private func secondary(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { Text(title).frame(maxWidth: .infinity) }
            .buttonStyle(.glass)
    }
}
