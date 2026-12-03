import SwiftUI

/// Add (fill nil) or edit a fill-up. Values are entered in the account's display units.
struct FillupEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let fill: Fillup?

    @State private var carId = 0
    @State private var stationId = 0
    @State private var date = Date()
    @State private var volume = ""
    @State private var price = ""
    @State private var odometer = ""
    @State private var tank = 0.0
    @State private var reported = ""
    @State private var estimatedOdometer = false
    @State private var loaded = false
    @State private var saving = false
    @State private var error: String?
    @State private var shake = 0
    @State private var estimateNote: String?
    @FocusState private var focus: String?

    private var units: UnitPrefs { model.units }
    private var cars: [Car] { model.form?.cars.isEmpty == false ? model.form!.cars : model.cars }
    private var stations: [Station] { model.form?.stations.isEmpty == false ? model.form!.stations : model.stations }
    private var car: Car? { cars.first { $0.id == carId } ?? model.cars.first { $0.id == carId } }
    private var day: String { Day.string(date) }
    private var history: [OdometerReading] { (model.form?.history[carId] ?? []).filter { fill == nil || !($0.date == fill!.filledAt && $0.km == fill!.odometerKm) } }

    private var total: Double? {
        guard let v = parseNumber(volume), let p = parseNumber(price), v > 0, p >= 0 else { return nil }
        return (units.liters(v) * units.perLiter(p) * 100).rounded() / 100
    }

    private var problem: String? {
        if carId == 0 || stationId == 0 { return L("Choose a vehicle and a station.") }
        guard let v = parseNumber(volume), v > 0 else { return L("Enter the amount of fuel added.") }
        if let capacity = car?.capacityLiters, units.liters(v) > capacity * 1.05 {
            return L("That is more than the tank holds (%@).", Fmt.with(units.volume(capacity), units.volumeLabel, digits: 1))
        }
        guard let p = parseNumber(price), p >= 0 else { return L("Enter the price per unit (zero for gifted fuel).") }
        _ = p
        guard let o = parseNumber(odometer), o >= 0 else { return L("Enter the odometer reading.") }
        _ = o
        if car?.fuelMetering == true, !reported.isEmpty, (parseNumber(reported) ?? 0) <= 0 { return L("Enter a positive vehicle-reported economy or leave it empty.") }
        return nil
    }

    var body: some View {
        NavigationStack {
            Form {
                if !loaded && model.form == nil {
                    HStack { ProgressView(); Text(L("Loading vehicles and stations…")).foregroundStyle(.secondary) }
                } else if cars.isEmpty || stations.isEmpty {
                    Section {
                        Label(L("Add a vehicle and a station in the Garage tab first."), systemImage: "car.badge.gearshape")
                            .foregroundStyle(.secondary)
                    }
                }
                visit
                fuel
                odometerSection
                tankSection
                if let error {
                    Section {
                        Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline)
                            .accessibilityIdentifier("editor-error")
                    }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .modifier(Shake(amount: CGFloat(shake)))
            .scrollDismissesKeyboard(.interactively)
            .disabled(saving)
            .navigationTitle(fill == nil ? L("New fill-up") : L("Edit fill-up"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("Cancel")) { dismiss() }.disabled(saving) }
                ToolbarItem(placement: .confirmationAction) {
                    Button { save() } label: { BusyLabel(title: L("Save"), busy: saving).fontWeight(.bold) }
                        .disabled(saving || cars.isEmpty)
                        .accessibilityIdentifier("save-fillup")
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button(L("Done")) { focus = nil }
                }
            }
            .interactiveDismissDisabled(saving)
            .task { await load() }
            .onChange(of: carId) { old, _ in if old != 0 && fill == nil { reported = ""; estimateNote = nil } }
        }
    }

    // MARK: Sections

    private var visit: some View {
        Section(L("Visit")) {
            Picker(selection: $carId) {
                if carId == 0 { Text(L("Choose vehicle")).tag(0) }
                ForEach(cars) { car in Label(car.name, systemImage: car.symbol).tag(car.id) }
            } label: { Label(L("Vehicle"), systemImage: "car.fill") }
                .accessibilityIdentifier("vehicle-picker")
            Picker(selection: $stationId) {
                if stationId == 0 { Text(L("Choose station")).tag(0) }
                ForEach(stations) { station in Text(station.title).tag(station.id) }
            } label: { Label(L("Station"), systemImage: "mappin.and.ellipse") }
            DatePicker(selection: $date, in: ...Date().addingTimeInterval(86400), displayedComponents: .date) {
                Label(L("Date"), systemImage: "calendar")
            }
        }
    }

    private var fuel: some View {
        Section {
            NumberField(title: L("Fuel added"), text: $volume, unit: units.volumeLabel, identifier: "volume-field").focused($focus, equals: "volume")
            NumberField(title: L("Price per unit"), text: $price, unit: model.currency + "/" + units.priceLabel, identifier: "price-field").focused($focus, equals: "price")
            HStack {
                Text(L("Total paid")).fontWeight(.semibold)
                Spacer()
                RollingNumber(value: total, format: { Fmt.number($0, digits: 2, minDigits: 2) }, font: .headline)
                Text(model.currency).foregroundStyle(.secondary)
            }
        } header: {
            Text(L("Fuel and cost"))
        } footer: {
            Text(L("Enter zero price for gifted fuel. The server calculates the total from the amount and price."))
        }
    }

    private var odometerSection: some View {
        Section {
            NumberField(title: L("Odometer"), text: Binding(get: { odometer }, set: { odometer = $0; estimatedOdometer = false; estimateNote = nil }),
                        unit: units.distanceLabel, identifier: "odometer-field").focused($focus, equals: "odometer")
            Button {
                estimate()
            } label: {
                Label(L("Estimate from driving history"), systemImage: "wand.and.stars")
                    .symbolEffect(.bounce, value: estimatedOdometer)
            }
            if estimatedOdometer || estimateNote != nil {
                Label(estimateNote ?? L("Marked as an estimated reading."), systemImage: estimatedOdometer ? "sparkles" : "info.circle")
                    .font(.footnote).foregroundStyle(estimatedOdometer ? Theme.amber : .secondary)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
        } header: {
            Text(L("Odometer"))
        } footer: {
            if let previous = Insights.previousReading(history: history, before: day) {
                Text(L("Previous reading: %@ on %@", Fmt.with(units.distance(previous.km), units.distanceLabel, digits: 1), Fmt.date(previous.date)))
            }
        }
    }

    private var tankSection: some View {
        Section {
            FuelGauge(percent: $tank, capacityText: car?.capacityLiters.map { capacity in
                "≈ " + Fmt.with(units.volume(capacity * tank / 100), units.volumeLabel, digits: 1) + " " + L("left before filling")
            })
            .padding(.vertical, 6)
            Slider(value: $tank, in: 0...100, step: 1) { Text(L("Tank level before filling")) }
                .accessibilityHidden(true)
            if car?.fuelMetering == true {
                NumberField(title: L("Vehicle-reported economy"), text: $reported, unit: units.economyLabel, identifier: "reported-field")
                    .focused($focus, equals: "reported")
                    .transition(.opacity)
            }
        } header: {
            Text(L("Tank before filling"))
        } footer: {
            Text(L("Drag the gauge to the level shown before you started filling. Fuel economy is calculated between consecutive fill-ups."))
        }
    }

    // MARK: Actions

    private func load() async {
        if model.form == nil, let form = try? await model.client?.fillForm() { model.form = form }
        guard !loaded else { return }
        let form = model.form
        if let fill {
            carId = fill.carId
            stationId = fill.stationId
            date = Day.local(fill.filledAt) ?? Date()
            volume = Fmt.field(units.volume(fill.liters), digits: 2)
            price = Fmt.field(units.price(fill.pricePerLiter), digits: 3)
            odometer = Fmt.field(units.distance(fill.odometerKm), digits: 1)
            tank = fill.tankBeforePercent ?? 0
            reported = Fmt.field(units.economy(fill.reportedConsumption), digits: 2)
            estimatedOdometer = fill.estimatedOdometer
        } else {
            let preferredCar = model.carId ?? form?.defaultCarId
            carId = cars.contains { $0.id == preferredCar } ? preferredCar! : cars.first?.id ?? 0
            stationId = stations.contains { $0.id == form?.defaultStationId } ? form!.defaultStationId! : stations.first?.id ?? 0
            if let last = form?.lastPrice, last > 0 { price = Fmt.field(units.price(last), digits: 3) }
            focus = "volume"
        }
        withMotion(.snappy) { loaded = true }
    }

    private func estimate() {
        Haptics.tap()
        if let km = Insights.estimateOdometer(history: history, day: day), let value = units.distance(km) {
            withMotion(.snappy) {
                odometer = Fmt.field((value * 10).rounded() / 10, digits: 1)
                estimatedOdometer = true
                estimateNote = nil
            }
        } else {
            withMotion(.snappy) { estimateNote = L("At least two earlier fill-ups on different days are needed.") }
        }
    }

    private func save() {
        focus = nil
        if let problem {
            Haptics.error()
            withMotion(.spring(response: 0.3, dampingFraction: 0.5)) { error = problem; shake += 1 }
            return
        }
        guard let v = parseNumber(volume), let p = parseNumber(price), let o = parseNumber(odometer) else { return }
        let draft = FillDraft(carId: carId, stationId: stationId, filledAt: day, liters: units.liters(v), pricePerLiter: units.perLiter(p),
                              odometerKm: units.kilometers(o), tankLevel: tank,
                              reportedConsumption: car?.fuelMetering == true ? parseNumber(reported).flatMap { units.litersPer100($0) } : nil,
                              estimatedOdometer: estimatedOdometer)
        withMotion(.snappy) { saving = true; error = nil }
        Task {
            do {
                try await model.saveFill(draft, id: fill?.id)
                dismiss()
            } catch {
                Haptics.error()
                withMotion(.spring(response: 0.3, dampingFraction: 0.5)) { self.error = error.localizedDescription; shake += 1 }
            }
            withMotion(.snappy) { saving = false }
        }
    }
}
