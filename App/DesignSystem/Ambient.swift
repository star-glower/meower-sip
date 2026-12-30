import SwiftUI

/// The warm light behind every screen: a glow in the corner with rings spreading from it like a
/// ringing phone. It also gives the glass something to bend. The Android and desktop apps draw the same.
struct AmbientBackground: View {
    /// The call screen is always dark, like the system's.
    var isCall = false
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let isDark = isCall || colorScheme == .dark
        let glow = isCall ? Color(red: 0.91, green: 0.50, blue: 0.24)
            : isDark ? Color(red: 0.84, green: 0.36, blue: 0.16) : Color(red: 0.97, green: 0.63, blue: 0.30)
        let cool = isDark ? Color(red: 0.17, green: 0.44, blue: 0.42) : Color(red: 0.50, green: 0.77, blue: 0.74)
        let window = isDark ? Color(red: 0.08, green: 0.06, blue: 0.05) : Color(red: 1.00, green: 0.97, blue: 0.95)
        let ring = isDark ? Color(red: 0.97, green: 0.63, blue: 0.30) : Color(red: 0.73, green: 0.35, blue: 0.11)
        let strength = isDark ? 0.34 : 0.42

        Canvas(opaque: true) { context, size in
            let all = Path(CGRect(origin: .zero, size: size))
            let reach = max(size.width, size.height)
            func light(_ color: Color, _ alpha: Double, _ x: Double, _ y: Double, _ radius: Double) {
                context.fill(all, with: .radialGradient(
                    Gradient(colors: [color.opacity(alpha), color.opacity(0)]),
                    center: CGPoint(x: size.width * x, y: size.height * y), startRadius: 0, endRadius: reach * radius
                ))
            }
            context.fill(all, with: .color(window))
            light(glow, strength, 1.02, -0.02, 0.55)
            light(cool, strength * 0.55, -0.1, 0.62, 0.42)
            light(glow, strength * 0.7, 0.8, 1.05, 0.45)
            for index in 1...9 {
                let radius = Double(index) * 74
                let center = CGPoint(x: size.width * 0.96, y: size.height * 0.02)
                context.stroke(
                    Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2)),
                    with: .color(ring.opacity(0.13 - Double(index) * 0.011)), lineWidth: 5 - Double(index) * 0.35
                )
            }
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}

/// A list row for doing or opening something: the symbol in the app's colour, the words easy to read.
struct ActionLabel: View {
    var title: String
    var icon: String

    init(_ title: String, _ icon: String) {
        self.title = title
        self.icon = icon
    }

    var body: some View {
        Label {
            Text(title).foregroundStyle(Color.primary)
        } icon: {
            Image(systemName: icon).foregroundStyle(.tint)
        }
    }
}

/// The same for something that opens in the browser.
struct WebRow: View {
    var title: String
    var icon: String
    var address: String

    var body: some View {
        Link(destination: URL(string: address)!) {
            HStack {
                ActionLabel(title, icon)
                Spacer()
                Image(systemName: "arrow.up.right")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(.tertiary)
                    .accessibilityHidden(true)
            }
        }
    }
}

extension View {
    /// Puts the warm light behind a screen, lists and forms included.
    func ambient() -> some View {
        scrollContentBackground(.hidden)
            .background { AmbientBackground() }
    }
}
