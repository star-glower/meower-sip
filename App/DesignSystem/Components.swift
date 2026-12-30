import MeowerCore
import SwiftUI
import UIKit

/// Initials on a warm colour that is always the same for the same number.
struct Avatar: View {
    var name: String?
    var number: String
    var size: CGFloat = 44
    /// Shows what the extension is doing, where that helps deciding whether to call.
    var line: LineState?

    private static let colors: [(Color, Color)] = [
        (Color(red: 0.93, green: 0.55, blue: 0.22), Color(red: 0.77, green: 0.34, blue: 0.12)),
        (Color(red: 0.86, green: 0.38, blue: 0.35), Color(red: 0.64, green: 0.20, blue: 0.28)),
        (Color(red: 0.20, green: 0.62, blue: 0.57), Color(red: 0.08, green: 0.42, blue: 0.45)),
        (Color(red: 0.45, green: 0.47, blue: 0.82), Color(red: 0.28, green: 0.28, blue: 0.62)),
        (Color(red: 0.55, green: 0.63, blue: 0.26), Color(red: 0.34, green: 0.45, blue: 0.14)),
        (Color(red: 0.66, green: 0.40, blue: 0.66), Color(red: 0.45, green: 0.23, blue: 0.48)),
    ]

    private var initials: String {
        let words = (name ?? "").split(separator: " ").prefix(2)
        return words.compactMap(\.first).map(String.init).joined().uppercased()
    }

    var body: some View {
        let pick = Self.colors[number.unicodeScalars.reduce(0) { $0 &+ Int($1.value) } % Self.colors.count]
        Circle()
            .fill(LinearGradient(colors: [pick.0, pick.1], startPoint: .topLeading, endPoint: .bottomTrailing))
            .frame(width: size, height: size)
            .overlay {
                if initials.isEmpty {
                    Image(systemName: "person.fill").font(.system(size: size * 0.42))
                } else {
                    Text(initials).font(.system(size: size * 0.38, weight: .semibold, design: .rounded))
                }
            }
            .foregroundStyle(.white)
            .overlay(alignment: .bottomTrailing) {
                if let line {
                    LineBadge(state: line, size: max(12, size * 0.32))
                        .offset(x: size * 0.04, y: size * 0.04)
                }
            }
            .accessibilityHidden(true)
    }
}

/// Free, ringing, busy or offline. The shape says it too, not only the colour.
struct LineBadge: View {
    var state: LineState
    var size: CGFloat = 14
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Circle()
            .fill(state == .offline ? Color(.systemBackground) : color)
            .overlay { mark }
            .overlay { Circle().strokeBorder(Color(.systemBackground), lineWidth: 1.5) }
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }

    @ViewBuilder private var mark: some View {
        switch state {
        case .free:
            EmptyView()
        case .busy:
            Capsule().fill(.white).frame(width: size * 0.45, height: size * 0.14)
        case .ringing:
            Image(systemName: "bell.fill")
                .font(.system(size: size * 0.5))
                .foregroundStyle(.white)
                .symbolEffect(.wiggle, options: .repeat(.continuous), isActive: !reduceMotion)
        case .offline:
            Circle().strokeBorder(Color.gray, lineWidth: size * 0.16).padding(size * 0.14)
        }
    }

    private var color: Color {
        switch state {
        case .free: .green
        case .ringing: .orange
        case .busy: .red
        case .offline: .gray
        }
    }
}

/// The app's mark: a paw with a ringing wave on each side.
struct PawMark: View {
    var size: CGFloat = 120
    var rings = true
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            if rings {
                Image(systemName: "wave.3.left")
                    .offset(x: -size * 0.66)
                Image(systemName: "wave.3.right")
                    .offset(x: size * 0.66)
            }
            Image(systemName: "pawprint.fill")
                .font(.system(size: size * 0.66))
        }
        .font(.system(size: size * 0.3, weight: .semibold))
        .foregroundStyle(.tint)
        .symbolEffect(.variableColor.iterative, options: .repeat(.continuous), isActive: rings && !reduceMotion)
        .frame(width: size * 1.7, height: size)
        .accessibilityHidden(true)
    }
}

/// Whether calls can be made right now, in one line.
struct StatusPill: View {
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang

    var body: some View {
        HStack(spacing: 6) {
            Circle().fill(color).frame(width: 8, height: 8)
            Text(text).font(.footnote.weight(.medium)).lineLimit(1)
        }
        // Without this the toolbar squeezes it into a circle that reads "...".
        .fixedSize()
        .padding(.horizontal, 4)
        .accessibilityElement(children: .combine)
    }

    private var color: Color {
        switch phone.status {
        case .ready: .green
        case .connecting: .orange
        case .off: .gray
        case .failed: .red
        }
    }

    private var text: String {
        switch phone.status {
        case .ready:
            store.isDemo ? lang("status.demo") : String(format: lang("status.ready"), store.account?.username ?? "")
        case .connecting: lang("status.connecting")
        case .off: lang("status.off")
        case .failed: lang("status.failed")
        }
    }
}

extension AppLanguage {
    func title(for problem: RegistrationProblem) -> String {
        let lang = self
        return switch problem {
        case .credentials: lang("problem.credentials.title")
        case .unknownExtension: lang("problem.extension.title")
        case .certificate: lang("problem.certificate.title")
        case .unreachable: lang("problem.unreachable.title")
        case .timeout: lang("problem.timeout.title")
        case .other: lang("problem.other.title")
        }
    }

    func advice(for problem: RegistrationProblem) -> String {
        let lang = self
        return switch problem {
        case .credentials: lang("problem.credentials.advice")
        case .unknownExtension: lang("problem.extension.advice")
        case .certificate: lang("problem.certificate.advice")
        case .unreachable: lang("problem.unreachable.advice")
        case .timeout: lang("problem.timeout.advice")
        case .other: lang("problem.other.advice")
        }
    }

    func text(for line: LineState) -> String {
        let lang = self
        return switch line {
        case .free: lang("line.free")
        case .ringing: lang("line.ringing")
        case .busy: lang("line.busy")
        case .offline: lang("line.offline")
        }
    }

    func text(for failure: CallFailure?) -> String {
        let lang = self
        return switch failure {
        case nil: lang("call.ended")
        case .busy: lang("call.failed.busy")
        case .declined: lang("call.failed.declined")
        case .notFound: lang("call.failed.notFound")
        case .unavailable: lang("call.failed.unavailable")
        case .noAnswer: lang("call.failed.noAnswer")
        case .incompatible: lang("call.failed.incompatible")
        case .forbidden: lang("call.failed.forbidden")
        case .server: lang("call.failed.server")
        case .network: lang("call.failed.network")
        }
    }

    func text(for failure: DirectorySync.Failure) -> String {
        let lang = self
        return switch failure {
        case .address: lang("directory.error.address")
        case .token: lang("directory.error.token")
        case .notFound: lang("directory.error.notFound")
        case .certificate: lang("directory.error.certificate")
        case .unreachable: lang("directory.error.unreachable")
        case .response: lang("directory.error.response")
        }
    }

    /// The same trouble, worded for the message list.
    func voicemailText(for failure: DirectorySync.Failure) -> String {
        let lang = self
        return switch failure {
        case .notFound: lang("voicemail.error.notFound")
        case .response: lang("voicemail.error.response")
        case .address, .token, .certificate, .unreachable: lang.text(for: failure)
        }
    }
}

/// Keeps lists and forms at a comfortable width on a tablet, still scrolling edge to edge.
private struct ReadableWidth: ViewModifier {
    @State private var width: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .contentMargins(.horizontal, width > 760 ? (width - 720) / 2 : nil, for: .scrollContent)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
    }
}

private struct PhoneAlerts: ViewModifier {
    var active: Bool
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang
    @Environment(\.openURL) private var openURL

    func body(content: Content) -> some View {
        content.alert(
            title,
            isPresented: Binding(
                get: { active && phone.notice != nil },
                set: { if !$0 { phone.notice = nil } }
            ),
            presenting: phone.notice
        ) { notice in
            if notice == .microphone, let settings = URL(string: UIApplication.openSettingsURLString) {
                Button(lang("alert.openSettings")) { openURL(settings) }
            }
            Button(lang("common.ok"), role: .cancel) {}
        }
    }

    private var title: String {
        switch phone.notice {
        case .microphone: lang("alert.microphone")
        case .notConnected: lang("alert.notConnected")
        case .transferFailed: lang("alert.transferFailed")
        case .colleagueUnavailable: lang("alert.colleague")
        case .askReasonFailed: lang("alert.askReason")
        case nil: ""
        }
    }
}

/// On an iPad the bar at the top already names the tab, and a large title would not line up with
/// the narrower content.
private struct TabTitle: ViewModifier {
    @Environment(\.horizontalSizeClass) private var sizeClass
    let title: String

    func body(content: Content) -> some View {
        content
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(sizeClass == .regular ? .inline : .automatic)
    }
}

extension View {
    func tabTitle(_ title: String) -> some View {
        modifier(TabTitle(title: title))
    }

    func readableWidth() -> some View {
        modifier(ReadableWidth())
    }

    func phoneAlerts(active: Bool) -> some View {
        modifier(PhoneAlerts(active: active))
    }
}
