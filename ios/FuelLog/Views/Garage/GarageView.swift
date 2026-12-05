import SwiftUI

struct GarageView: View {
    @Environment(AppModel.self) private var model
    @State private var segment = 0
    @State private var editingCar: Car?
    @State private var editingStation: Station?
    @Namespace private var namespace

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    segmentPicker
                    if segment == 0 { vehicles.transition(.asymmetric(insertion: .move(edge: .leading).combined(with: .opacity), removal: .move(edge: .leading).combined(with: .opacity))) }
                    else { stations.transition(.asymmetric(insertion: .move(edge: .trailing).combined(with: .opacity), removal: .move(edge: .trailing).combined(with: .opacity))) }
                }
                .padding(16)
                .padding(.bottom, 40)
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L("Garage"))
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        Haptics.tap()
                        if segment == 0 { editingCar = Car() } else { editingStation = Station() }
                    } label: { Image(systemName: "plus.circle.fill").font(.title3) }
                        .accessibilityLabel(segment == 0 ? L("Add vehicle") : L("Add station"))
                        .accessibilityIdentifier("garage-add")
                }
            }
            .refreshable { await model.reloadDirectory() }
            .sheet(item: $editingCar) { car in CarEditor(car: car) }
            .sheet(item: $editingStation) { station in StationEditor(station: station) }
        }
    }

    private var segmentPicker: some View {
        HStack(spacing: 4) {
            ForEach(0..<2, id: \.self) { index in
                let title = index == 0 ? L("Vehicles") : L("Stations")
                let symbol = index == 0 ? "car.fill" : "fuelpump.fill"
                Button {
                    Haptics.selection()
                    withMotion(.spring(response: 0.4, dampingFraction: 0.82)) { segment = index }
                } label: {
                    Label(title, systemImage: symbol).font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity).padding(.vertical, 10)
                        .foregroundStyle(segment == index ? .white : .primary)
                        .background {
                            if segment == index { Capsule().fill(Theme.accentGradient).matchedGeometryEffect(id: "segment", in: namespace) }
                        }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier(index == 0 ? "segment-vehicles" : "segment-stations")
            }
        }
        .padding(4)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: Capsule())
    }

    @ViewBuilder private var vehicles: some View {
        if model.cars.isEmpty {
            EmptyState(symbol: "car.side", title: L("No vehicles yet"), message: L("Add your first vehicle to start logging fill-ups."),
                       action: (title: L("Add vehicle"), run: { editingCar = Car() }))
                .card()
        } else {
            LazyVStack(spacing: 12) {
                ForEach(Array(model.cars.enumerated()), id: \.element.id) { index, car in
                    Button { editingCar = car } label: { VehicleCard(car: car, index: index) }
                        .buttonStyle(PressableStyle())
                        .contextMenu {
                            Button { editingCar = car } label: { Label(L("Edit"), systemImage: "pencil") }
                            Button { makeDefault(car: car.id) } label: { Label(L("Use as default vehicle"), systemImage: "star") }
                            Button { model.carId = car.id } label: { Label(L("Show only this vehicle"), systemImage: "line.3.horizontal.decrease.circle") }
                        }
                        .appear(index)
                        .scrollFade()
                }
            }
            Text(L("Vehicles cannot be deleted, so their history stays intact."))
                .font(.caption).foregroundStyle(.secondary).frame(maxWidth: .infinity)
        }
    }

    @ViewBuilder private var stations: some View {
        if model.stations.isEmpty {
            EmptyState(symbol: "fuelpump", title: L("No stations yet"), message: L("Add the stations where you usually fill up."),
                       action: (title: L("Add station"), run: { editingStation = Station() }))
                .card()
        } else {
            let prices = Insights.prices(model.snapshot.fillups).byStation
            let cheapest = prices.first?.id
            LazyVStack(spacing: 0) {
                ForEach(Array(model.stations.enumerated()), id: \.element.id) { index, station in
                    Button { editingStation = station } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "fuelpump.fill").foregroundStyle(.white).frame(width: 38, height: 38)
                                .background(Theme.palette[index % Theme.palette.count].gradient, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 6) {
                                    Text(station.name).font(.subheadline.weight(.semibold))
                                    if model.preferences?.defaultStationId == station.id { Image(systemName: "star.fill").font(.caption2).foregroundStyle(Theme.amber) }
                                    if cheapest == String(station.id) && prices.count > 1 {
                                        Text(L("Cheapest")).font(.caption2.weight(.bold)).padding(.horizontal, 6).padding(.vertical, 2)
                                            .background(Theme.mint.opacity(0.2), in: Capsule()).foregroundStyle(Theme.mint)
                                    }
                                }
                                if !station.location.isEmpty { Text(station.location).font(.caption).foregroundStyle(.secondary) }
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 2) {
                                if let group = prices.first(where: { $0.id == String(station.id) }) {
                                    Text(Fmt.number(model.units.price(group.pricePerLiter), digits: 3) + " " + model.currency).font(.subheadline.weight(.semibold)).monospacedDigit()
                                }
                                Text(L("%d fill-ups", station.fillCount)).font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        .padding(14)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .contextMenu {
                        Button { editingStation = station } label: { Label(L("Edit"), systemImage: "pencil") }
                        Button { makeDefault(station: station.id) } label: { Label(L("Use as default station"), systemImage: "star") }
                    }
                    if index < model.stations.count - 1 { Divider().padding(.leading, 64) }
                }
            }
            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: Theme.corner, style: .continuous))
            .appear(0)
            Text(L("Stations cannot be deleted, so their history stays intact."))
                .font(.caption).foregroundStyle(.secondary).frame(maxWidth: .infinity)
        }
    }

    private func makeDefault(car: Int? = nil, station: Int? = nil) {
        guard var preferences = model.preferences else { return }
        if let car { preferences.defaultCarId = car }
        if let station { preferences.defaultStationId = station }
        Task {
            do { try await model.savePreferences(preferences) } catch { model.show(.error(error.localizedDescription)) }
        }
    }
}

struct VehicleCard: View {
    @Environment(AppModel.self) private var model
    let car: Car
    let index: Int

    var body: some View {
        let tint = Theme.palette[index % Theme.palette.count]
        let u = model.units
        HStack(spacing: 14) {
            Image(systemName: car.symbol)
                .font(.title2.weight(.bold)).foregroundStyle(.white)
                .frame(width: 56, height: 56)
                .background(tint.gradient, in: RoundedRectangle(cornerRadius: 17, style: .continuous))
                .shadow(color: tint.opacity(0.4), radius: 8, y: 4)
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text(car.name).font(.headline).foregroundStyle(.primary)
                    if model.preferences?.defaultCarId == car.id { Image(systemName: "star.fill").font(.caption).foregroundStyle(Theme.amber) }
                }
                if !car.subtitle.isEmpty { Text(car.subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                HStack(spacing: 6) {
                    chip(FilterSheet.fuelLabel(car.fuelType), tint)
                    if let capacity = car.capacityLiters { chip(Fmt.with(u.volume(capacity), u.volumeLabel, digits: 1), .secondary) }
                    if car.fuelMetering { chip(L("Reports economy"), Theme.mint) }
                }
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 2) {
                Text("\(car.fillCount)").font(.title3.weight(.bold)).monospacedDigit().foregroundStyle(.primary)
                Text(L("fill-ups")).font(.caption2).foregroundStyle(.secondary)
            }
        }
        .card(padding: 14)
    }

    private func chip(_ text: String, _ color: Color) -> some View {
        Text(text).font(.caption2.weight(.bold)).padding(.horizontal, 7).padding(.vertical, 3)
            .background(color.opacity(0.15), in: Capsule()).foregroundStyle(color == .secondary ? Color.secondary : color)
    }
}

struct CarEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var car: Car
    @State private var capacity = ""
    @State private var year = ""
    @State private var saving = false
    @State private var error: String?
    @State private var shake = 0

    static func typeLabel(_ code: String) -> String {
        ["car": L("Car"), "moped": L("Moped"), "motorcycle": L("Motorcycle"), "truck": L("Truck"), "van": L("Van"), "other": L("Other")][code] ?? code
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack {
                        Spacer()
                        Image(systemName: car.symbol)
                            .font(.system(size: 38, weight: .bold)).foregroundStyle(.white)
                            .frame(width: 84, height: 84)
                            .background(Theme.accentGradient, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
                            .contentTransition(.symbolEffect(.replace))
                            .animation(.snappy, value: car.symbol)
                        Spacer()
                    }
                    .listRowBackground(Color.clear)
                }
                Section(L("Vehicle")) {
                    TextField(L("Name"), text: $car.name).accessibilityIdentifier("car-name")
                    Picker(L("Type"), selection: $car.vehicleType) { ForEach(Car.vehicleTypes, id: \.self) { Text(Self.typeLabel($0)).tag($0) } }
                    Picker(L("Fuel type"), selection: $car.fuelType) { ForEach(Car.fuelTypes, id: \.self) { Text(FilterSheet.fuelLabel($0)).tag($0) } }
                    NumberField(title: L("Tank capacity"), text: $capacity, unit: model.units.volumeLabel, identifier: "car-capacity")
                }
                Section(L("Details (optional)")) {
                    TextField(L("Make"), text: $car.make)
                    TextField(L("Model"), text: $car.model)
                    TextField(L("Model year"), text: $year).keyboardType(.numberPad)
                    TextField(L("Engine"), text: $car.engine)
                    TextField(L("Registration"), text: $car.registration).textInputAutocapitalization(.characters)
                }
                Section {
                    Toggle(L("Vehicle reports its own fuel economy"), isOn: $car.fuelMetering)
                } footer: {
                    Text(L("Turn this on to record the economy shown by the vehicle's trip computer with each fill-up."))
                }
                if let error { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline) }
            }
            .modifier(Shake(amount: CGFloat(shake)))
            .disabled(saving)
            .navigationTitle(car.id == 0 ? L("New vehicle") : L("Edit vehicle"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button { save() } label: { BusyLabel(title: L("Save"), busy: saving).fontWeight(.bold) }.accessibilityIdentifier("save-car")
                }
            }
            .onAppear {
                capacity = Fmt.field(model.units.volume(car.capacityLiters), digits: 2)
                year = car.modelYear.map(String.init) ?? ""
            }
        }
    }

    private func save() {
        var value = car
        value.name = value.name.trimmingCharacters(in: .whitespaces)
        guard !value.name.isEmpty else { return fail(L("Enter a vehicle name.")) }
        guard let litres = parseNumber(capacity), litres > 0 else { return fail(L("Enter the tank capacity.")) }
        value.capacityLiters = model.units.liters(litres)
        if year.trimmingCharacters(in: .whitespaces).isEmpty { value.modelYear = nil }
        else if let number = Int(year), (1886...2100).contains(number) { value.modelYear = number }
        else { return fail(L("Enter a valid model year.")) }
        saving = true
        Task {
            do {
                try await model.saveCar(value)
                dismiss()
            } catch {
                fail(error.localizedDescription)
            }
            saving = false
        }
    }

    private func fail(_ message: String) {
        Haptics.error()
        withMotion(.spring(response: 0.3, dampingFraction: 0.5)) { error = message; shake += 1 }
    }
}

struct StationEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var station: Station
    @State private var saving = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section(L("Station")) {
                    TextField(L("Name"), text: $station.name).accessibilityIdentifier("station-name")
                    TextField(L("Location (optional)"), text: $station.location)
                }
                if let error { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline) }
            }
            .disabled(saving)
            .navigationTitle(station.id == 0 ? L("New station") : L("Edit station"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button { save() } label: { BusyLabel(title: L("Save"), busy: saving).fontWeight(.bold) }.accessibilityIdentifier("save-station")
                }
            }
        }
        .presentationDetents([.medium])
    }

    private func save() {
        var value = station
        value.name = value.name.trimmingCharacters(in: .whitespaces)
        value.location = value.location.trimmingCharacters(in: .whitespaces)
        guard !value.name.isEmpty else { Haptics.error(); withMotion(.snappy) { error = L("Enter a station name.") }; return }
        saving = true
        Task {
            do {
                try await model.saveStation(value)
                dismiss()
            } catch {
                Haptics.error()
                withMotion(.snappy) { self.error = error.localizedDescription }
            }
            saving = false
        }
    }
}
