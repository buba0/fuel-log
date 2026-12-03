import SwiftUI
import UIKit

enum Theme {
    static let amber = Color(red: 1.0, green: 0.62, blue: 0.18)
    static let flame = Color(red: 1.0, green: 0.38, blue: 0.25)
    static let plum = Color(red: 0.16, green: 0.10, blue: 0.24)
    static let night = Color(red: 0.09, green: 0.06, blue: 0.13)
    static let mint = Color(red: 0.20, green: 0.78, blue: 0.55)
    static let sky = Color(red: 0.25, green: 0.56, blue: 1.0)
    static let violet = Color(red: 0.55, green: 0.40, blue: 0.95)

    static let accentGradient = LinearGradient(colors: [amber, flame], startPoint: .topLeading, endPoint: .bottomTrailing)
    static let heroGradient = LinearGradient(colors: [plum, night], startPoint: .topLeading, endPoint: .bottomTrailing)

    static let palette: [Color] = [amber, sky, mint, violet, flame, .pink, .teal, .indigo]

    static func color(forStatus status: String) -> Color {
        switch status {
        case "overdue": return .red
        case "soon": return .orange
        case "ok": return mint
        default: return .secondary
        }
    }

    static let corner: CGFloat = 22
}

/// Runs a change with an animation unless the user turned on Reduce Motion.
func withMotion<Result>(_ animation: Animation? = .default, _ body: () throws -> Result) rethrows -> Result {
    if UIAccessibility.isReduceMotionEnabled { return try body() }
    return try withAnimation(animation, body)
}

enum Haptics {
    static func success() { UINotificationFeedbackGenerator().notificationOccurred(.success) }
    static func error() { UINotificationFeedbackGenerator().notificationOccurred(.error) }
    static func tap() { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
    static func selection() { UISelectionFeedbackGenerator().selectionChanged() }
}

extension View {
    /// A rounded card on the grouped background.
    func card(padding: CGFloat = 16) -> some View {
        self.padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: Theme.corner, style: .continuous))
    }

    /// Fades and slides the view in when it first appears, delayed by its position in a list.
    func appear(_ index: Int = 0, offset: CGFloat = 18) -> some View { modifier(AppearModifier(index: index, offset: offset)) }

    /// Scales and fades views as they scroll in and out at the edges.
    func scrollFade() -> some View {
        scrollTransition(.interactive, axis: .vertical) { content, phase in
            content.opacity(phase.isIdentity ? 1 : 0.55).scaleEffect(phase.isIdentity ? 1 : 0.94)
        }
    }

    /// A press effect for custom buttons.
    func pressable() -> some View { buttonStyle(PressableStyle()) }

    func shimmer(_ active: Bool = true) -> some View { modifier(ShimmerModifier(active: active)) }
}

struct AppearModifier: ViewModifier {
    let index: Int
    let offset: CGFloat
    @State private var visible = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content
            .opacity(visible || reduceMotion ? 1 : 0)
            .offset(y: visible || reduceMotion ? 0 : offset)
            .scaleEffect(visible || reduceMotion ? 1 : 0.97)
            .onAppear {
                guard !visible else { return }
                withAnimation(.spring(response: 0.55, dampingFraction: 0.82).delay(Double(min(index, 10)) * 0.05)) { visible = true }
            }
    }
}

struct PressableStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.96 : 1)
            .opacity(configuration.isPressed ? 0.85 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.7), value: configuration.isPressed)
    }
}

struct ShimmerModifier: ViewModifier {
    let active: Bool
    @State private var phase: CGFloat = -1
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        if active {
            content
                .redacted(reason: .placeholder)
                .overlay {
                    GeometryReader { proxy in
                        LinearGradient(colors: [.clear, .white.opacity(0.35), .clear], startPoint: .leading, endPoint: .trailing)
                            .frame(width: proxy.size.width * 0.6)
                            .offset(x: phase * proxy.size.width * 1.4)
                            .blendMode(.plusLighter)
                    }
                    .mask(content.redacted(reason: .placeholder))
                    .allowsHitTesting(false)
                }
                .onAppear {
                    guard !reduceMotion else { return }
                    withAnimation(.linear(duration: 1.3).repeatForever(autoreverses: false)) { phase = 1 }
                }
        } else {
            content
        }
    }
}
