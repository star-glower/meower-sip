import MeowerCore
import SwiftUI

/// Who made the app, and the software inside it with the licences it asks us to show.
struct AboutView: View {
    @Environment(\.appLanguage) private var lang

    static let project = "https://github.com/star-glower/meower-sip"

    static var version: String {
        let info = Bundle.main.infoDictionary
        let short = info?["CFBundleShortVersionString"] as? String ?? "?"
        let build = info?["CFBundleVersion"] as? String ?? "?"
        return "\(short) (\(build))"
    }

    private var components: [Component] {
        [
            Component(name: "baresip", role: lang("about.role.sip"), license: "BSD-3-Clause", file: "license-baresip"),
            Component(name: "libre", role: lang("about.role.network"), license: "BSD-3-Clause", file: "license-libre"),
            Component(name: "OpenSSL", role: lang("about.role.encryption"), license: "Apache-2.0", file: "license-openssl"),
            Component(name: "Opus", role: lang("about.role.opus"), license: "BSD-3-Clause", file: "license-opus"),
            Component(name: "libg722", role: lang("about.role.g722"), license: "BSD-2-Clause", file: "license-libg722"),
            Component(name: "Mozilla CA", role: lang("about.role.certificates"), license: "MPL-2.0",
                      file: "license-certificates"),
        ]
    }

    var body: some View {
        List {
            Section {
                VStack(spacing: 10) {
                    PawMark(size: 76, rings: false)
                    Text("Meower SIP")
                        .font(.system(.title, design: .rounded).weight(.bold))
                    Text("\(lang("settings.version")) \(Self.version)")
                        .font(.footnote.monospacedDigit())
                        .foregroundStyle(.secondary)
                    Text(lang("about.tagline"))
                        .multilineTextAlignment(.center)
                    Text(lang("about.privacy"))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }

            Section(lang("about.madeBy")) {
                Link(destination: URL(string: "https://github.com/star-glower")!) {
                    HStack(spacing: 12) {
                        Image("Creator")
                            .renderingMode(.original)
                            .resizable()
                            .scaledToFill()
                            .frame(width: 44, height: 44)
                            .clipShape(.circle)
                            .accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("star-glower").font(.headline).foregroundStyle(.primary)
                            Text(lang("about.creator")).font(.footnote).foregroundStyle(.secondary)
                        }
                        Spacer()
                        Image(systemName: "arrow.up.right")
                            .font(.footnote.weight(.semibold))
                            .foregroundStyle(.tertiary)
                    }
                }
                .tint(.primary)
            }

            Section(lang("about.project")) {
                Link(destination: URL(string: Self.project)!) {
                    Label(lang("settings.source"), systemImage: "chevron.left.forwardslash.chevron.right")
                }
                Link(destination: URL(string: Self.project + "/issues")!) {
                    Label(lang("about.report"), systemImage: "exclamationmark.bubble")
                }
                NavigationLink {
                    LicenseView(name: "Meower SIP", file: "license-meower")
                } label: {
                    LabeledContent {
                        Text("Apache-2.0")
                    } label: {
                        Label(lang("about.licence"), systemImage: "doc.text")
                    }
                }
            }

            Section {
                ForEach(components) { component in
                    NavigationLink {
                        LicenseView(name: component.name, file: component.file)
                    } label: {
                        LabeledContent {
                            Text(component.license).font(.footnote)
                        } label: {
                            Text(component.name)
                            Text(component.role)
                        }
                    }
                }
            } header: {
                Text(lang("about.builtWith"))
            } footer: {
                Text(lang("about.footer"))
            }
        }
        .readableWidth()
        .navigationTitle(lang("about.title"))
        .navigationBarTitleDisplayMode(.inline)
    }

    private struct Component: Identifiable {
        let name: String
        let role: String
        let license: String
        let file: String

        var id: String { file }
    }
}

/// One licence, in the original English as it has to be.
private struct LicenseView: View {
    let name: String
    let file: String

    @State private var text = ""

    var body: some View {
        ScrollView {
            Text(text)
                .font(.footnote)
                .textSelection(.enabled)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
        }
        .navigationTitle(name)
        .navigationBarTitleDisplayMode(.inline)
        .task {
            guard let url = Bundle.main.url(forResource: file, withExtension: "txt"),
                  let contents = try? String(contentsOf: url, encoding: .utf8)
            else { return }
            text = LicenseText.reflow(contents)
        }
    }
}
