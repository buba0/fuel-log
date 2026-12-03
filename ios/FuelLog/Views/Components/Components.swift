import SwiftUI

/// A number that rolls to its new value.
struct RollingNumber: View {
    var value: Double?
    var format: (Double) -> String
    var font: Font = .title2.weight(.bold)

    var body: some View {
        Text(value.map(format) ?? "—")
            .font(font)
            .monospacedDigit()
            .contentTransition(.numericText(value: value ?? 0))
            .animation(.snappy(duration: 0.5), value: value)
    }
}

/// A statistic in a rounded tile.
struct StatTile: View {
    var title: String
    var value: Double?
    var unit: String
    var symbol: String
    var tint: Color
    var digits = 2
    var footnote: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                Image(systemName: symbol)
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(width: 24, height: 24)
                    .background(tint.gradient, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                Text(title).font(.caption.weight(.medium)).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
            }
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                RollingNumber(value: value, format: { Fmt.number($0, digits: digits) }, font: .title3.weight(.bold))
                    .lineLimit(1).minimumScaleFactor(0.6)
                if value != nil { Text(unit).font(.caption.weight(.semibold)).foregroundStyle(.secondary).lineLimit(1) }
            }
            if let footnote { Text(footnote).font(.caption2).foregroundStyle(.secondary).lineLimit(1) }
        }
        .card(padding: 14)
        .accessibilityElement(children: .combine)
    }
}

/// A horizontal row of selectable capsules with a sliding highlight.
struct ChipBar<Item: Hashable>: View {
    var items: [Item]
    @Binding var selection: Item
    var title: (Item) -> String
    var symbol: ((Item) -> String?)? = nil
    @Namespace private var namespace

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(items, id: \.self) { item in
                        let selected = item == selection
                        Button {
                            Haptics.selection()
                            withMotion(.spring(response: 0.38, dampingFraction: 0.8)) { selection = item }
                            withMotion(.easeInOut) { proxy.scrollTo(item, anchor: .center) }
                        } label: {
                            HStack(spacing: 5) {
                                if let name = symbol?(item) { Image(systemName: name).font(.caption.weight(.bold)) }
                                Text(title(item)).font(.subheadline.weight(.semibold)).lineLimit(1)
                            }
                            .padding(.horizontal, 14).padding(.vertical, 8)
                            .foregroundStyle(selected ? Color.white : Color.primary)
                            .background {
                                if selected {
                                    Capsule().fill(Theme.accentGradient).matchedGeometryEffect(id: "chip", in: namespace)
                                        .shadow(color: Theme.amber.opacity(0.35), radius: 8, y: 3)
                                } else {
                                    Capsule().fill(Color(uiColor: .tertiarySystemFill))
                                }
                            }
                        }
                        .buttonStyle(.plain)
                        .id(item)
                        .accessibilityAddTraits(selected ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 2)
            }
        }
    }
}

struct EmptyState: View {
    var symbol: String
    var title: String
    var message: String
    var action: (title: String, run: () -> Void)?
    @State private var bounce = 0

    var body: some View {
        VStack(spacing: 14) {
            ZStack {
                Circle().fill(Theme.accentGradient.opacity(0.15)).frame(width: 96, height: 96)
                Image(systemName: symbol)
                    .font(.system(size: 40, weight: .semibold))
                    .foregroundStyle(Theme.accentGradient)
                    .symbolEffect(.bounce, value: bounce)
            }
            Text(title).font(.title3.weight(.bold)).multilineTextAlignment(.center)
            Text(message).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            if let action {
                Button(action: action.run) {
                    Text(action.title).font(.headline).padding(.horizontal, 22).padding(.vertical, 12)
                        .foregroundStyle(.white).background(Theme.accentGradient, in: Capsule())
                }
                .pressable()
                .padding(.top, 4)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity)
        .onAppear { bounce += 1 }
    }
}

/// The toast banner that slides in from the top.
struct ToastBanner: View {
    var toast: Toast

    var tint: Color {
        switch toast.style {
        case .success: return Theme.mint
        case .error: return .red
        case .info: return Theme.sky
        }
    }

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: toast.symbol)
                .font(.headline)
                .foregroundStyle(tint)
                .symbolEffect(.bounce, value: toast.id)
            Text(toast.message).font(.subheadline.weight(.semibold)).multilineTextAlignment(.leading)
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
        .background(.regularMaterial, in: Capsule())
        .overlay(Capsule().strokeBorder(tint.opacity(0.35), lineWidth: 1))
        .shadow(color: .black.opacity(0.15), radius: 16, y: 6)
        .padding(.horizontal, 20)
        .accessibilityIdentifier("toast")
    }
}

/// A ring that fills to `progress` (0...1) with a spring.
struct ProgressRing: View {
    var progress: Double
    var tint: Color
    var lineWidth: CGFloat = 6
    @State private var shown = 0.0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            Circle().stroke(tint.opacity(0.18), lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: min(1, shown))
                .stroke(tint.gradient, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .rotationEffect(.degrees(-90))
        }
        .onAppear { animate() }
        .onChange(of: progress) { _, _ in animate() }
    }

    private func animate() {
        if reduceMotion { shown = progress; return }
        withAnimation(.spring(response: 0.9, dampingFraction: 0.85).delay(0.1)) { shown = progress }
    }
}

/// A tank gauge: drag along the arc or use the slider to set the level before filling.
struct FuelGauge: View {
    @Binding var percent: Double
    var capacityText: String?

    var body: some View {
        VStack(spacing: 4) {
            GeometryReader { proxy in
                let size = min(proxy.size.width, proxy.size.height * 2)
                ZStack {
                    Arc(start: 180, end: 360).stroke(Color(uiColor: .tertiarySystemFill), style: StrokeStyle(lineWidth: 16, lineCap: .round))
                    Arc(start: 180, end: 180 + 180 * percent / 100)
                        .stroke(AngularGradient(colors: [.red, .orange, Theme.amber, Theme.mint], center: .bottom, startAngle: .degrees(180), endAngle: .degrees(360)),
                                style: StrokeStyle(lineWidth: 16, lineCap: .round))
                    let length = size / 2 - 26
                    VStack(spacing: 0) {
                        Needle().fill(Color.primary).frame(width: 7, height: length)
                        Color.clear.frame(height: length)
                    }
                    .rotationEffect(.degrees(-90 + 180 * percent / 100))
                    .position(x: size / 2, y: size / 2)
                    Circle().fill(Color.primary).frame(width: 14, height: 14).position(x: size / 2, y: size / 2)
                    HStack {
                        Text("E").font(.caption.bold()).foregroundStyle(.red)
                        Spacer()
                        Text("F").font(.caption.bold()).foregroundStyle(Theme.mint)
                    }
                    .frame(maxHeight: .infinity, alignment: .bottom)
                    .padding(.horizontal, 2)
                }
                .frame(width: size, height: size / 2)
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0).onChanged { value in
                    let center = CGPoint(x: proxy.size.width / 2, y: size / 2)
                    var angle = atan2(center.y - value.location.y, value.location.x - center.x)
                    if angle < 0 { angle = value.location.x < center.x ? .pi : 0 }
                    let level = max(0, min(100, (1 - Double(angle) / .pi) * 100))
                    let rounded = (level / 5).rounded() * 5
                    if rounded != percent { Haptics.selection() }
                    withMotion(.interactiveSpring(response: 0.3, dampingFraction: 0.7)) { percent = rounded }
                })
            }
            .frame(height: 110)
            .animation(.spring(response: 0.45, dampingFraction: 0.65), value: percent)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text("\(Int(percent))%").font(.title2.weight(.bold)).monospacedDigit().contentTransition(.numericText(value: percent))
                if let capacityText { Text(capacityText).font(.footnote).foregroundStyle(.secondary) }
            }
            .animation(.snappy, value: percent)
        }
        .accessibilityElement()
        .accessibilityLabel(L("Tank level before filling"))
        .accessibilityValue("\(Int(percent))%")
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: percent = min(100, percent + 5)
            case .decrement: percent = max(0, percent - 5)
            @unknown default: break
            }
        }
    }

    struct Arc: Shape {
        var start: Double
        var end: Double
        var animatableData: AnimatablePair<Double, Double> {
            get { AnimatablePair(start, end) }
            set { start = newValue.first; end = newValue.second }
        }
        func path(in rect: CGRect) -> Path {
            var path = Path()
            let radius = min(rect.width / 2, rect.height) - 8
            path.addArc(center: CGPoint(x: rect.midX, y: rect.maxY), radius: radius, startAngle: .degrees(start), endAngle: .degrees(end), clockwise: false)
            return path
        }
    }

    struct Needle: Shape {
        func path(in rect: CGRect) -> Path {
            var path = Path()
            path.move(to: CGPoint(x: rect.midX, y: rect.minY))
            path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
            path.addLine(to: CGPoint(x: rect.minX, y: rect.maxY))
            path.closeSubpath()
            return path
        }
    }
}

/// A banner for a failed load with a retry button.
struct ErrorBanner: View {
    var message: String
    var retry: () -> Void

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: "wifi.exclamationmark").font(.title3).foregroundStyle(.red).symbolEffect(.pulse)
            VStack(alignment: .leading, spacing: 4) {
                Text(message).font(.subheadline.weight(.semibold))
                Text(L("Previously loaded values may be outdated.")).font(.caption).foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
            Button(L("Retry"), action: retry).font(.subheadline.weight(.bold)).buttonStyle(.bordered).tint(.red)
        }
        .card(padding: 14)
        .overlay(RoundedRectangle(cornerRadius: Theme.corner, style: .continuous).strokeBorder(.red.opacity(0.25)))
        .transition(.move(edge: .top).combined(with: .opacity))
    }
}

/// A floating round "add" button.
struct FloatingAddButton: View {
    var label: String
    var action: () -> Void
    @State private var tapped = 0

    var body: some View {
        Button {
            tapped += 1
            Haptics.tap()
            action()
        } label: {
            Image(systemName: "plus")
                .font(.title2.weight(.bold))
                .foregroundStyle(.white)
                .frame(width: 60, height: 60)
                .background(Theme.accentGradient, in: Circle())
                .shadow(color: Theme.flame.opacity(0.45), radius: 14, y: 6)
                .symbolEffect(.bounce, value: tapped)
        }
        .pressable()
        .accessibilityLabel(label)
        .accessibilityIdentifier("add-fillup")
        .padding(20)
    }
}

/// A label with a spinner while `busy`.
struct BusyLabel: View {
    var title: String
    var busy: Bool

    var body: some View {
        ZStack {
            Text(title).opacity(busy ? 0 : 1)
            if busy { ProgressView() }
        }
        .animation(.snappy, value: busy)
    }
}

/// Section title used on the scrolling screens.
struct SectionTitle: View {
    var title: String
    var trailing: AnyView?

    init(_ title: String, trailing: AnyView? = nil) {
        self.title = title
        self.trailing = trailing
    }

    var body: some View {
        HStack {
            Text(title).font(.title3.weight(.bold))
            Spacer()
            trailing
        }
        .padding(.top, 8)
    }
}

/// Text field for decimal numbers with a unit suffix.
struct NumberField: View {
    var title: String
    @Binding var text: String
    var unit: String
    var identifier: String? = nil

    var body: some View {
        HStack {
            Text(title)
            Spacer(minLength: 12)
            TextField("0", text: $text)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .monospacedDigit()
                .frame(maxWidth: 140)
                .accessibilityIdentifier(identifier ?? title)
            if !unit.isEmpty { Text(unit).foregroundStyle(.secondary).font(.callout) }
        }
    }
}
