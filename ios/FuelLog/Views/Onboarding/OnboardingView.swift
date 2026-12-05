import SwiftUI
import UIKit

/// Welcome and connection screen.
struct OnboardingView: View {
    @Environment(AppModel.self) private var model
    @State private var showForm = false
    @State private var server = ""
    @State private var token = ""
    @State private var busy = false
    @State private var error: String?
    @State private var shake = 0
    @State private var connected = false
    @State private var appeared = false
    @FocusState private var focus: Field?

    enum Field { case server, token }

    var body: some View {
        ZStack {
            AnimatedBackdrop()
            ScrollView {
                VStack(spacing: 28) {
                    Spacer(minLength: showForm ? 20 : 70)
                    logo
                    if showForm { form.transition(.move(edge: .bottom).combined(with: .opacity)) } else { features.transition(.opacity) }
                    buttons
                    Spacer(minLength: 20)
                }
                .padding(.horizontal, 24)
                .frame(maxWidth: 520)
                .frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .preferredColorScheme(.dark)
        .onAppear {
            server = model.address
            withMotion(.spring(response: 0.8, dampingFraction: 0.8)) { appeared = true }
        }
    }

    private var logo: some View {
        VStack(spacing: 14) {
            ZStack {
                RoundedRectangle(cornerRadius: 30, style: .continuous)
                    .fill(Theme.accentGradient)
                    .frame(width: 104, height: 104)
                    .shadow(color: Theme.amber.opacity(0.55), radius: appeared ? 28 : 0, y: 10)
                Image(systemName: connected ? "checkmark" : "fuelpump.fill")
                    .font(.system(size: 48, weight: .bold))
                    .foregroundStyle(.white)
                    .contentTransition(.symbolEffect(.replace))
                    .symbolEffect(.bounce, value: appeared)
            }
            .scaleEffect(appeared ? 1 : 0.6)
            .rotationEffect(.degrees(appeared ? 0 : -12))
            Text("Fuel Log").font(.system(size: 38, weight: .heavy, design: .rounded)).foregroundStyle(.white)
            Text(L("Every fill-up, every trip, every cost — beautifully tracked."))
                .font(.callout).foregroundStyle(.white.opacity(0.7)).multilineTextAlignment(.center)
        }
        .opacity(appeared ? 1 : 0)
    }

    private var features: some View {
        VStack(spacing: 12) {
            feature("chart.xyaxis.line", L("Economy, spending and price trends"), Theme.amber, 0)
            feature("fuelpump.fill", L("Log fill-ups in seconds with smart defaults"), Theme.flame, 1)
            feature("wrench.and.screwdriver.fill", L("Service reminders before they are due"), Theme.mint, 2)
            feature("bell.badge.fill", L("Alerts when a fill-up looks unusual"), Theme.violet, 3)
        }
    }

    private func feature(_ symbol: String, _ text: String, _ tint: Color, _ index: Int) -> some View {
        HStack(spacing: 14) {
            Image(systemName: symbol).font(.headline).foregroundStyle(tint).frame(width: 40, height: 40)
                .background(tint.opacity(0.16), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            Text(text).font(.subheadline.weight(.semibold)).foregroundStyle(.white)
            Spacer()
        }
        .padding(12)
        .background(.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .appear(index + 2, offset: 30)
    }

    private var form: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(L("Connect your server")).font(.title3.weight(.bold)).foregroundStyle(.white)
            VStack(alignment: .leading, spacing: 6) {
                Label(L("Server address"), systemImage: "server.rack").font(.caption.weight(.semibold)).foregroundStyle(.white.opacity(0.7))
                TextField("https://fuel.example.com/", text: $server)
                    .keyboardType(.URL).textContentType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .focused($focus, equals: .server).submitLabel(.next).onSubmit { focus = .token }
                    .padding(14).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .accessibilityIdentifier("server-field")
            }
            VStack(alignment: .leading, spacing: 6) {
                Label(L("API token"), systemImage: "key.fill").font(.caption.weight(.semibold)).foregroundStyle(.white.opacity(0.7))
                HStack {
                    SecureField(L("Paste API token"), text: $token)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .focused($focus, equals: .token).submitLabel(.go).onSubmit(connect)
                        .accessibilityIdentifier("token-field")
                    Button {
                        if let text = UIPasteboard.general.string { token = text.trimmingCharacters(in: .whitespacesAndNewlines); Haptics.tap() }
                    } label: { Image(systemName: "doc.on.clipboard").font(.headline) }
                        .accessibilityLabel(L("Paste"))
                }
                .padding(14).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            Text(L("Create a personal API token in Fuel Log’s web Preferences → API access. The token is kept in this device's Keychain. HTTPS is required except for local hostnames and private IPv4 addresses."))
                .font(.caption).foregroundStyle(.white.opacity(0.6))
            if let error {
                Label(error, systemImage: "exclamationmark.triangle.fill")
                    .font(.footnote.weight(.semibold)).foregroundStyle(.red)
                    .transition(.scale(scale: 0.9).combined(with: .opacity))
                    .accessibilityIdentifier("connect-error")
            }
        }
        .padding(20)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 26, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).strokeBorder(.white.opacity(0.12)))
        .modifier(Shake(amount: CGFloat(shake)))
        .disabled(busy)
    }

    private var buttons: some View {
        VStack(spacing: 12) {
            Button {
                if showForm { connect() } else {
                    withMotion(.spring(response: 0.55, dampingFraction: 0.82)) { showForm = true }
                    focus = server.isEmpty ? .server : .token
                }
            } label: {
                HStack {
                    if busy { ProgressView().tint(.white) }
                    Text(showForm ? (busy ? L("Connecting…") : L("Connect")) : L("Connect your server"))
                }
                .font(.headline).foregroundStyle(.white)
                .frame(maxWidth: .infinity).padding(.vertical, 16)
                .background(Theme.accentGradient, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .shadow(color: Theme.flame.opacity(0.4), radius: 14, y: 6)
            }
            .pressable()
            .disabled(busy)
            .accessibilityIdentifier("connect-button")

            if showForm {
                Button(L("Back")) { withMotion(.spring(response: 0.5, dampingFraction: 0.85)) { showForm = false; error = nil }; focus = nil }
                    .font(.subheadline.weight(.semibold)).foregroundStyle(.white.opacity(0.8))
            } else {
                Button {
                    Haptics.tap()
                    model.startDemo()
                } label: {
                    Label(L("Explore the demo"), systemImage: "sparkles")
                        .font(.subheadline.weight(.semibold)).foregroundStyle(.white)
                        .frame(maxWidth: .infinity).padding(.vertical, 14)
                        .background(.white.opacity(0.1), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
                .pressable()
                .accessibilityIdentifier("demo-button")
                Text(L("The demo uses sample data on this device and never contacts a server."))
                    .font(.caption).foregroundStyle(.white.opacity(0.55)).multilineTextAlignment(.center)
            }
        }
        .appear(6)
    }

    private func connect() {
        focus = nil
        withMotion(.snappy) { error = nil; busy = true }
        Task {
            do {
                try await model.connect(address: server, token: token)
                Haptics.success()
                withMotion(.spring) { connected = true }
            } catch {
                Haptics.error()
                withMotion(.spring(response: 0.3, dampingFraction: 0.5)) { self.error = error.localizedDescription; shake += 1 }
            }
            withMotion(.snappy) { busy = false }
        }
    }
}

/// A horizontal shake for invalid input.
struct Shake: GeometryEffect {
    var amount: CGFloat
    var animatableData: CGFloat {
        get { amount }
        set { amount = newValue }
    }
    func effectValue(size: CGSize) -> ProjectionTransform {
        ProjectionTransform(CGAffineTransform(translationX: 10 * sin(amount * .pi * 4), y: 0))
    }
}

/// Slowly drifting glows behind the welcome screen.
struct AnimatedBackdrop: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: reduceMotion)) { context in
            let t = reduceMotion ? 0 : context.date.timeIntervalSinceReferenceDate
            GeometryReader { proxy in
                let w = proxy.size.width, h = proxy.size.height
                ZStack {
                    Theme.night
                    blob(Theme.flame, size: w * 0.9).position(x: w * (0.2 + 0.1 * sin(t / 5)), y: h * (0.18 + 0.05 * cos(t / 4)))
                    blob(Theme.amber, size: w * 0.8).position(x: w * (0.85 + 0.08 * cos(t / 6)), y: h * (0.45 + 0.06 * sin(t / 5)))
                    blob(Theme.violet, size: w * 1.0).position(x: w * (0.3 + 0.1 * cos(t / 7)), y: h * (0.88 + 0.04 * sin(t / 6)))
                }
            }
        }
        .ignoresSafeArea()
    }

    private func blob(_ color: Color, size: CGFloat) -> some View {
        Circle().fill(color.opacity(0.42)).frame(width: size, height: size).blur(radius: 90)
    }
}
