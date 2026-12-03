import SwiftUI

struct FillupDetail: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let fill: Fillup
    @State private var editing = false
    @State private var confirming = false
    @State private var deleting = false
    @State private var reviewing: FuelAlert?

    /// The latest copy after edits.
    private var current: Fillup { model.snapshot.fillups.first { $0.id == fill.id } ?? fill }

    var body: some View {
        let fill = current
        let u = model.units
        let alert = model.alerts.first { $0.fillId == fill.id }
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    header(fill)
                    if let alert {
                        Button { reviewing = alert } label: {
                            HStack(spacing: 12) {
                                Image(systemName: "bell.badge.fill").font(.title3).foregroundStyle(Theme.violet).symbolEffect(.bounce, options: .nonRepeating, value: alert.fillId)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(L("Unusual fuel economy")).font(.subheadline.weight(.bold))
                                    Text(L("Review the alert for this fill-up.")).font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                Image(systemName: "chevron.right").foregroundStyle(.tertiary)
                            }
                            .card(padding: 14)
                        }
                        .buttonStyle(PressableStyle())
                        .appear(1)
                    }
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                        StatTile(title: L("Fuel added"), value: u.volume(fill.liters), unit: u.volumeLabel, symbol: "drop.fill", tint: .teal)
                        StatTile(title: L("Price"), value: u.price(fill.pricePerLiter), unit: model.currency + "/" + u.priceLabel, symbol: "tag.fill", tint: Theme.mint, digits: 3,
                                 footnote: fill.gifted ? L("Gifted fuel") : nil)
                        StatTile(title: L("Odometer"), value: u.distance(fill.odometerKm), unit: u.distanceLabel, symbol: "speedometer", tint: Theme.sky, digits: 1,
                                 footnote: fill.estimatedOdometer ? L("Estimated") : nil)
                        StatTile(title: L("Distance"), value: u.distance(fill.distanceKm), unit: u.distanceLabel, symbol: "road.lanes", tint: Theme.violet, digits: 1)
                        StatTile(title: L("Days since previous"), value: fill.intervalDays, unit: L("days"), symbol: "clock.fill", tint: .indigo, digits: 1)
                        StatTile(title: L("Fuel before filling"), value: u.volume(fill.tankBeforeLiters), unit: u.volumeLabel, symbol: "gauge.with.dots.needle.33percent", tint: .orange, digits: 1,
                                 footnote: fill.tankBeforePercent.map { Fmt.number($0, digits: 0) + "%" + (fill.estimatedTank ? " · " + L("Estimated") : "") })
                    }
                    .appear(2)
                    EconomyComparison(fill: fill).appear(3)
                    actions(fill).appear(4)
                }
                .padding(16)
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L("Fill-up details"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button(L("Done")) { dismiss() } }
                ToolbarItem(placement: .primaryAction) { Button(L("Edit")) { editing = true }.accessibilityIdentifier("edit-fillup") }
            }
            .sheet(isPresented: $editing) { FillupEditor(fill: fill) }
            .sheet(item: $reviewing) { alert in NavigationStack { AlertReviewCard(alert: alert, standalone: true).padding().navigationTitle(L("Review alert")).navigationBarTitleDisplayMode(.inline) }.presentationDetents([.medium, .large]) }
            .confirmationDialog(L("Delete this fill-up?"), isPresented: $confirming, titleVisibility: .visible) {
                Button(L("Delete fill-up"), role: .destructive) { delete() }
                Button(L("Cancel"), role: .cancel) {}
            } message: { Text(L("This permanently deletes the fill-up and recalculates your statistics. This cannot be undone.")) }
            .disabled(deleting)
            .interactiveDismissDisabled(deleting)
        }
        .presentationDragIndicator(.visible)
    }

    private func header(_ fill: Fillup) -> some View {
        let index = model.cars.firstIndex { $0.id == fill.carId } ?? 0
        let tint = Theme.palette[index % Theme.palette.count]
        return VStack(spacing: 10) {
            Image(systemName: model.cars.first { $0.id == fill.carId }?.symbol ?? "car.fill")
                .font(.system(size: 30, weight: .bold)).foregroundStyle(.white)
                .frame(width: 72, height: 72)
                .background(tint.gradient, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                .shadow(color: tint.opacity(0.45), radius: 14, y: 6)
                .appear(0, offset: -12)
            Text(fill.carName).font(.title2.weight(.bold))
            Text(fill.stationName + " · " + Fmt.date(fill.filledAt, style: .long)).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                RollingNumber(value: fill.totalPaid, format: { Fmt.number($0, digits: 2, minDigits: 2) }, font: .system(size: 40, weight: .heavy, design: .rounded))
                Text(model.currency).font(.title3.weight(.bold)).foregroundStyle(Theme.amber)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
    }

    private func actions(_ fill: Fillup) -> some View {
        VStack(spacing: 0) {
            actionRow(L("Edit fill-up"), "pencil", Theme.sky) { editing = true }
            Divider().padding(.leading, 52)
            actionRow(L("Show only this vehicle"), "car.fill", Theme.amber) {
                withMotion(.snappy) { model.carId = fill.carId }
                dismiss()
            }
            Divider().padding(.leading, 52)
            actionRow(deleting ? L("Deleting…") : L("Delete fill-up"), "trash", .red) { confirming = true }
                .accessibilityIdentifier("delete-fillup")
        }
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: Theme.corner, style: .continuous))
    }

    private func actionRow(_ title: String, _ symbol: String, _ tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Image(systemName: symbol).foregroundStyle(tint).frame(width: 24)
                Text(title).foregroundStyle(tint == .red ? .red : .primary)
                Spacer()
            }
            .padding(14)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func delete() {
        deleting = true
        Task {
            do {
                try await model.deleteFill(current)
                dismiss()
            } catch {
                Haptics.error()
                model.show(.error(error.localizedDescription))
            }
            deleting = false
        }
    }
}

/// Compares a fill-up's economy with the period average and the vehicle-reported value.
struct EconomyComparison: View {
    @Environment(AppModel.self) private var model
    let fill: Fillup
    @State private var filled = false

    var body: some View {
        let u = model.units
        let average = model.snapshot.statistics.avgConsumption
        VStack(alignment: .leading, spacing: 12) {
            Label(L("Fuel economy"), systemImage: "gauge.with.needle.fill").font(.headline)
            if let economy = fill.economy {
                let values = [economy, average, fill.reportedConsumption].compactMap { $0 }
                let top = (values.max() ?? 1) * 1.15
                bar(L("This fill-up"), economy, top, Theme.accentGradient)
                if let average { bar(L("Average"), average, top, LinearGradient(colors: [Theme.sky, Theme.violet], startPoint: .leading, endPoint: .trailing)) }
                if let reported = fill.reportedConsumption { bar(L("Vehicle-reported"), reported, top, LinearGradient(colors: [Theme.mint, .teal], startPoint: .leading, endPoint: .trailing)) }
                if let average, average > 0 {
                    let change = (economy - average) / average * 100
                    let better = change < 0
                    Label(abs(change) < 1 ? L("Right on your average") : L(better ? "%@%% better than average" : "%@%% worse than average", Fmt.number(abs(change), digits: 0)),
                          systemImage: better ? "arrow.down.right.circle.fill" : "arrow.up.right.circle.fill")
                        .font(.subheadline.weight(.semibold)).foregroundStyle(better ? .green : .orange)
                }
                Text(L("Economy is calculated from the distance and fuel used since the previous fill-up of this vehicle.") + " " + u.economyLabel)
                    .font(.caption).foregroundStyle(.secondary)
            } else {
                Text(L("Economy needs a previous fill-up of this vehicle with an odometer reading and tank level.")).font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .card()
        .onAppear { withMotion(.spring(response: 0.9, dampingFraction: 0.8).delay(0.25)) { filled = true } }
    }

    private func bar(_ title: String, _ l100: Double, _ top: Double, _ style: LinearGradient) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title).font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                Spacer()
                Text(Fmt.with(model.units.economy(l100), model.units.economyLabel, digits: 1)).font(.caption.weight(.bold)).monospacedDigit()
            }
            GeometryReader { proxy in
                ZStack(alignment: .leading) {
                    Capsule().fill(Color(uiColor: .tertiarySystemFill))
                    Capsule().fill(style).frame(width: filled ? proxy.size.width * min(1, l100 / top) : 0)
                }
            }
            .frame(height: 10)
        }
    }
}
