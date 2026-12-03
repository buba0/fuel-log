import SwiftUI

/// Fuel economy alerts: fill-ups whose economy differs a lot from the vehicle's usual value.
struct AlertsView: View {
    @Environment(AppModel.self) private var model
    @State private var recalculating = false

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                Text(L("An alert means a fill-up's economy differs a lot from the vehicle's usual value, often because a fill-up is missing or the tank level was wrong."))
                    .font(.footnote).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading)
                if model.alerts.isEmpty {
                    EmptyState(symbol: "checkmark.shield", title: L("All clear"), message: L("No fill-ups need review right now.")).card()
                        .transition(.scale(scale: 0.9).combined(with: .opacity))
                }
                ForEach(model.alerts) { alert in
                    AlertReviewCard(alert: alert)
                        .transition(.asymmetric(insertion: .opacity, removal: .move(edge: .trailing).combined(with: .opacity).combined(with: .scale(scale: 0.9))))
                }
                Button {
                    recalculating = true
                    Task {
                        do { try await model.recalculateAlerts() } catch { model.show(.error(error.localizedDescription)) }
                        recalculating = false
                    }
                } label: {
                    Label(recalculating ? L("Recalculating…") : L("Recalculate alerts"), systemImage: "arrow.triangle.2.circlepath")
                        .symbolEffect(.pulse, isActive: recalculating)
                }
                .buttonStyle(.bordered)
                .disabled(recalculating)
                Text(L("Recalculating shows dismissed alerts again.")).font(.caption).foregroundStyle(.secondary)
            }
            .padding(16)
            .animation(.spring(response: 0.5, dampingFraction: 0.85), value: model.alerts.map(\.id))
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .navigationTitle(L("Alerts"))
        .refreshable { await model.reloadAlerts() }
    }
}

struct AlertReviewCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let alert: FuelAlert
    var standalone = false
    @State private var busy: String?

    var body: some View {
        let u = model.units
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                Image(systemName: "exclamationmark.triangle.fill").font(.title3).foregroundStyle(.white)
                    .frame(width: 42, height: 42).background(Theme.violet.gradient, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(alert.carName).font(.headline)
                    Text(alert.stationName + " · " + Fmt.date(alert.filledAt)).font(.caption).foregroundStyle(.secondary)
                }
            }
            HStack(spacing: 10) {
                metric(L("This interval"), Fmt.with(u.economy(alert.currentEconomy), u.economyLabel, digits: 1), Theme.flame)
                metric(L("Usual"), Fmt.with(u.economy(alert.avgEconomy), u.economyLabel, digits: 1), Theme.mint)
            }
            HStack(spacing: 10) {
                metric(L("Days since previous"), Fmt.number(alert.intervalDays, digits: 0), .secondary)
                metric(L("Usual interval"), Fmt.number(alert.avgDays, digits: 0), .secondary)
            }
            if alert.suspectedMissing {
                Label(L("The interval is much longer than usual — a fill-up may be missing."), systemImage: "questionmark.circle.fill")
                    .font(.footnote.weight(.semibold)).foregroundStyle(.orange)
            }
            if let percent = alert.suggestedPercent {
                Label(L("Suggested tank level before this fill-up: %@%%", Fmt.number(percent, digits: 0)) +
                      (alert.suggestedLiters.map { " (" + Fmt.with(u.volume($0), u.volumeLabel, digits: 1) + ")" } ?? ""), systemImage: "wand.and.stars")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            HStack {
                Button { act("dismiss") } label: { BusyLabel(title: L("Dismiss"), busy: busy == "dismiss").frame(maxWidth: .infinity) }
                    .buttonStyle(.bordered)
                    .accessibilityIdentifier("dismiss-alert")
                if alert.suggestedPercent != nil {
                    Button { act("apply") } label: { BusyLabel(title: L("Apply suggestion"), busy: busy == "apply").frame(maxWidth: .infinity) }
                        .buttonStyle(.borderedProminent)
                }
            }
            .disabled(busy != nil)
        }
        .card()
    }

    private func metric(_ title: String, _ value: String, _ tint: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.caption2.weight(.semibold)).foregroundStyle(.secondary)
            Text(value).font(.subheadline.weight(.bold)).foregroundStyle(tint == .secondary ? .primary : tint).monospacedDigit()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(Color(uiColor: .tertiarySystemFill), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func act(_ action: String) {
        busy = action
        Task {
            do {
                try await model.review(alert, action: action)
                if standalone { dismiss() }
            } catch {
                Haptics.error()
                model.show(.error(error.localizedDescription))
            }
            busy = nil
        }
    }
}
