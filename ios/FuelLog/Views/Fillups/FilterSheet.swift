import SwiftUI
import UIKit

/// Fill-up filters: timeframe, vehicle, station, fuel type, kind and ranges (in display units).
struct FilterSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var draft = FillupFilter()
    @State private var range: [String: (min: String, max: String)] = [:]
    @State private var carId: Int?
    @State private var customFrom = Date().addingTimeInterval(-30 * 86400)
    @State private var customTo = Date()
    @State private var useCustom = false
    @State private var error: String?

    static func fuelLabel(_ code: String) -> String {
        ["petrol": L("Petrol"), "diesel": L("Diesel"), "lpg": "LPG", "hybrid": L("Hybrid"), "electric": L("Electric"), "other": L("Other")][code] ?? code
    }

    static func flagLabel(_ code: String) -> String {
        ["alert": L("With an alert"), "estimated": L("With estimated values"), "gifted": L("Gifted fuel (zero price)"), "paid": L("Paid fuel")][code] ?? code
    }

    var body: some View {
        NavigationStack {
            Form {
                Section(L("Timeframe")) {
                    Toggle(L("Custom dates"), isOn: $useCustom.animation(.snappy))
                    if useCustom {
                        DatePicker(L("From"), selection: $customFrom, in: ...customTo, displayedComponents: .date)
                        DatePicker(L("To"), selection: $customTo, in: customFrom..., displayedComponents: .date)
                    } else {
                        Text(L("Choose a preset with the chips above the list, or turn on custom dates.")).font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Section(L("Vehicle and station")) {
                    Picker(L("Vehicle"), selection: $carId) {
                        Text(L("All vehicles")).tag(Int?.none)
                        ForEach(model.cars) { Text($0.name).tag(Int?.some($0.id)) }
                    }
                    Picker(L("Station"), selection: $draft.stationId) {
                        Text(L("All stations")).tag(Int?.none)
                        ForEach(model.stations) { Text($0.title).tag(Int?.some($0.id)) }
                    }
                    Picker(L("Fuel type"), selection: $draft.fuelType) {
                        Text(L("All fuel types")).tag(String?.none)
                        ForEach(FillupFilter.fuelTypes, id: \.self) { Text(Self.fuelLabel($0)).tag(String?.some($0)) }
                    }
                }
                Section(L("Kind of fill-up")) {
                    Picker(L("Kind"), selection: $draft.flag) {
                        Text(L("All fill-ups")).tag(String?.none)
                        ForEach(FillupFilter.flags, id: \.self) { Text(Self.flagLabel($0)).tag(String?.some($0)) }
                    }
                    .pickerStyle(.inline)
                    .labelsHidden()
                }
                Section {
                    rangeRow(L("Fuel added"), "volume", model.units.volumeLabel)
                    rangeRow(L("Price per unit"), "price", model.currency + "/" + model.units.priceLabel)
                    rangeRow(L("Total paid"), "total", model.currency)
                } header: {
                    Text(L("Ranges"))
                } footer: {
                    Text(L("Leave a field empty for no limit. Values compare as the history shows them, rounded."))
                }
                if let error {
                    Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline)
                }
            }
            .navigationTitle(L("Filters"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(L("Apply")) { apply() }.fontWeight(.bold).accessibilityIdentifier("apply-filters") }
                ToolbarItem(placement: .bottomBar) {
                    Button(L("Clear all"), role: .destructive) { clear() }.disabled(!hasAnything)
                }
            }
            .onAppear(perform: load)
        }
        .presentationDetents([.large])
    }

    private var hasAnything: Bool {
        draft.stationId != nil || draft.fuelType != nil || draft.flag != nil || carId != nil || useCustom || range.values.contains { !$0.min.isEmpty || !$0.max.isEmpty }
    }

    private func rangeRow(_ title: String, _ key: String, _ unit: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(title)
                Spacer()
                Text(unit).font(.caption).foregroundStyle(.secondary)
            }
            HStack {
                TextField(L("Min"), text: Binding(get: { range[key]?.min ?? "" }, set: { range[key, default: ("", "")].min = $0 }))
                    .keyboardType(.decimalPad).textFieldStyle(.roundedBorder)
                    .accessibilityIdentifier("min-\(key)")
                Text("–").foregroundStyle(.secondary)
                TextField(L("Max"), text: Binding(get: { range[key]?.max ?? "" }, set: { range[key, default: ("", "")].max = $0 }))
                    .keyboardType(.decimalPad).textFieldStyle(.roundedBorder)
                    .accessibilityIdentifier("max-\(key)")
            }
        }
    }

    private func load() {
        draft = model.filter
        carId = model.carId
        for key in FillupFilter.ranges {
            let b = model.filter.bounds(key)
            range[key] = (Fmt.field(b.min, digits: 3), Fmt.field(b.max, digits: 3))
        }
        if case .custom(let from, let to) = model.period {
            useCustom = true
            customFrom = Day.local(from) ?? customFrom
            customTo = Day.local(to) ?? customTo
        }
    }

    private func clear() {
        withMotion(.snappy) {
            draft = FillupFilter()
            range = [:]
            carId = nil
            useCustom = false
            error = nil
        }
    }

    private func apply() {
        var next = draft
        func value(_ text: String?) -> (Double?, Bool) {
            let raw = (text ?? "").trimmingCharacters(in: .whitespaces)
            if raw.isEmpty { return (nil, true) }
            guard let number = parseNumber(raw) else { return (nil, false) }
            return (number, true)
        }
        var ok = true
        let pairs: [(String, WritableKeyPath<FillupFilter, Double?>, WritableKeyPath<FillupFilter, Double?>)] = [
            ("volume", \.minVolume, \.maxVolume), ("price", \.minPrice, \.maxPrice), ("total", \.minTotal, \.maxTotal),
        ]
        for (key, low, high) in pairs {
            let a = value(range[key]?.min), b = value(range[key]?.max)
            ok = ok && a.1 && b.1
            next[keyPath: low] = a.0
            next[keyPath: high] = b.0
        }
        if !ok { return fail("Enter zero or a positive number for each range.") }
        if let problem = next.problem { return fail(problem) }
        model.filter = next
        model.carId = carId
        if useCustom {
            model.period = .custom(from: Day.string(customFrom), to: Day.string(customTo))
        } else if model.period.isCustom {
            model.period = .lifetime
        }
        Haptics.success()
        dismiss()
    }

    private func fail(_ message: String) {
        Haptics.error()
        withMotion(.snappy) { error = L(message) }
    }
}

/// Download the current history view as a file and share it.
struct ExportSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var format = "csv"
    @State private var language = AppLanguage.isPolish ? "pl" : "en"
    @State private var busy = false
    @State private var file: URL?
    @State private var error: String?

    static var formats: [(code: String, title: String, symbol: String)] { [
        ("csv", "CSV", "tablecells"), ("xlsx", "Excel", "tablecells.fill"), ("json", "JSON", "curlybraces"),
        ("txt", L("Text"), "doc.plaintext"), ("docx", "Word", "doc.richtext"),
    ] }

    var body: some View {
        NavigationStack {
            Form {
                Section(L("Format")) {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 90), spacing: 10)], spacing: 10) {
                        ForEach(Self.formats, id: \.code) { item in
                            let selected = item.code == format
                            Button {
                                Haptics.selection()
                                withMotion(.spring(response: 0.35, dampingFraction: 0.7)) { format = item.code; file = nil }
                            } label: {
                                VStack(spacing: 6) {
                                    Image(systemName: item.symbol).font(.title2).symbolEffect(.bounce, value: selected)
                                    Text(item.title).font(.caption.weight(.semibold))
                                }
                                .frame(maxWidth: .infinity).padding(.vertical, 14)
                                .foregroundStyle(selected ? .white : .primary)
                                .background(selected ? AnyShapeStyle(Theme.accentGradient) : AnyShapeStyle(Color(uiColor: .tertiarySystemFill)),
                                            in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                .scaleEffect(selected ? 1.04 : 1)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }
                Section(L("Column headings")) {
                    Picker(L("Language"), selection: $language) {
                        Text("English").tag("en")
                        Text("Polski").tag("pl")
                    }
                    .pickerStyle(.segmented)
                    .onChange(of: language) { _, _ in file = nil }
                }
                Section {
                    LabeledContent(L("Timeframe"), value: model.period.title)
                    LabeledContent(L("Vehicle"), value: model.selectedCar?.name ?? L("All vehicles"))
                    LabeledContent(L("Filters"), value: model.filter.isActive ? String(model.filter.count) : L("None"))
                    LabeledContent(L("Order"), value: model.sort.title)
                } header: {
                    Text(L("Included"))
                } footer: {
                    Text(L("The file matches the current Fill-ups view and uses your account's units and currency."))
                }
            }
            .safeAreaInset(edge: .bottom) {
                VStack(spacing: 8) {
                    if let error { Text(error).foregroundStyle(.red).font(.footnote).multilineTextAlignment(.center) }
                    Group {
                        if let file {
                            ShareLink(item: file) {
                                Label(L("Share %@", file.lastPathComponent), systemImage: "square.and.arrow.up.fill")
                                    .lineLimit(1)
                                    .frame(maxWidth: .infinity)
                            }
                            .accessibilityIdentifier("share-export")
                            .transition(.scale(scale: 0.9).combined(with: .opacity))
                        } else {
                            Button { download() } label: {
                                HStack {
                                    if busy { ProgressView().tint(.white) }
                                    Label(busy ? L("Preparing…") : L("Prepare file"), systemImage: "arrow.down.doc.fill")
                                }
                                .frame(maxWidth: .infinity)
                            }
                            .disabled(busy)
                            .accessibilityIdentifier("prepare-export")
                        }
                    }
                    .font(.headline)
                    .foregroundStyle(.white)
                    .padding(.vertical, 15)
                    .background(Theme.accentGradient, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .buttonStyle(PressableStyle())
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
                .background(.bar)
            }
            .navigationTitle(L("Export fill-ups"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(L("Done")) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }

    private func download() {
        busy = true
        error = nil
        Task {
            do {
                let url = try await model.export(format: format, language: language)
                Haptics.success()
                withMotion(.spring(response: 0.4, dampingFraction: 0.75)) { file = url }
            } catch {
                Haptics.error()
                self.error = error.localizedDescription
            }
            busy = false
        }
    }
}
