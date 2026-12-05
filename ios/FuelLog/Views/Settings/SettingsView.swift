import SwiftUI
import UIKit

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @AppStorage(AppLanguage.key) private var language = "system"
    @State private var confirmDisconnect = false
    @State private var exporting = false
    @State private var reconnecting = false
    @State private var online = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack(spacing: 14) {
                        Text(initials).font(.title2.weight(.heavy)).foregroundStyle(.white)
                            .frame(width: 58, height: 58).background(Theme.accentGradient, in: Circle())
                        VStack(alignment: .leading, spacing: 3) {
                            Text(model.snapshot.user.isEmpty ? L("Fuel Log account") : model.snapshot.user).font(.headline)
                            Text(model.isDemo ? L("Demo data on this device") : model.address).font(.caption).foregroundStyle(.secondary).lineLimit(1).textSelection(.enabled)
                            HStack(spacing: 6) {
                                Circle().fill(model.error == nil ? Theme.mint : .red).frame(width: 8, height: 8)
                                    .scaleEffect(online ? 1.25 : 0.85).opacity(online ? 1 : 0.6)
                                Text(model.error == nil ? L("Connected") : L("Connection problem")).font(.caption2.weight(.semibold)).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .padding(.vertical, 4)
                    .onAppear { withMotion(.easeInOut(duration: 1.2).repeatForever(autoreverses: true)) { online = true } }
                }

                Section {
                    Picker(selection: $language) {
                        Text(L("System")).tag("system")
                        Text("English").tag("en")
                        Text("Polski").tag("pl")
                    } label: { settingLabel(L("App language"), "globe", Theme.sky) }
                        .accessibilityIdentifier("language-picker")
                } header: {
                    Text(L("This device"))
                } footer: {
                    Text(L("The app language is separate from the account language used by the website and downloads."))
                }

                Section(L("Account")) {
                    NavigationLink { PreferencesView() } label: { settingLabel(L("Preferences"), "slider.horizontal.3", Theme.amber, detail: unitsSummary) }
                        .accessibilityIdentifier("preferences-link")
                    NavigationLink { TokensView() } label: { settingLabel(L("API tokens"), "key.fill", Theme.violet) }
                        .accessibilityIdentifier("tokens-link")
                }

                Section(L("Data")) {
                    Button { exporting = true } label: { settingLabel(L("Export fill-ups"), "square.and.arrow.up.fill", Theme.mint) }
                    NavigationLink { AlertsView() } label: {
                        settingLabel(L("Fuel economy alerts"), "bell.badge.fill", .pink, detail: model.alerts.isEmpty ? nil : "\(model.alerts.count)")
                    }
                    NavigationLink { PricesView() } label: { settingLabel(L("Fuel prices"), "chart.line.uptrend.xyaxis", .teal) }
                }

                Section(L("Connection")) {
                    if !model.isDemo {
                        Button { reconnecting = true } label: { settingLabel(L("Change server or token"), "server.rack", .gray) }
                    }
                    Button(role: .destructive) { confirmDisconnect = true } label: {
                        settingLabel(model.isDemo ? L("Leave the demo") : L("Disconnect"), "rectangle.portrait.and.arrow.right", .red)
                    }
                    .accessibilityIdentifier("disconnect")
                }

                Section {
                    LabeledContent(L("Version"), value: (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "") + " (" + (Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "") + ")")
                } footer: {
                    Text(L("Fuel Log is open source under the MIT license. The token is stored only in this device's Keychain; redirects are refused so it is never sent elsewhere."))
                }
            }
            .navigationTitle(L("Settings"))
            .sheet(isPresented: $exporting) { ExportSheet() }
            .sheet(isPresented: $reconnecting) { ReconnectSheet() }
            .confirmationDialog(model.isDemo ? L("Leave the demo?") : L("Disconnect from this server?"), isPresented: $confirmDisconnect, titleVisibility: .visible) {
                Button(model.isDemo ? L("Leave the demo") : L("Disconnect"), role: .destructive) { withMotion(.spring) { model.disconnect() } }
            } message: {
                Text(model.isDemo ? L("Changes made in the demo are discarded.") : L("The token is removed from this device. Your data stays on the server."))
            }
        }
    }

    private var initials: String {
        let name = model.snapshot.user.isEmpty ? "FL" : model.snapshot.user
        return String(name.prefix(2)).uppercased()
    }

    private var unitsSummary: String {
        let u = model.units
        return [u.distanceLabel, u.volumeLabel, u.economyLabel].joined(separator: " · ")
    }

    private func settingLabel(_ title: String, _ symbol: String, _ tint: Color, detail: String? = nil) -> some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).font(.subheadline.weight(.semibold)).foregroundStyle(.white)
                .frame(width: 30, height: 30).background(tint.gradient, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
            Text(title).foregroundStyle(tint == .red ? Color.red : Color.primary)
            Spacer()
            if let detail { Text(detail).font(.subheadline).foregroundStyle(.secondary).lineLimit(1) }
        }
    }
}

/// Account preferences stored on the server: currency, account language, theme, units and defaults.
struct PreferencesView: View {
    @Environment(AppModel.self) private var model
    @State private var draft = Preferences()
    @State private var preset = "metric"
    @State private var loaded = false
    @State private var saving = false
    @State private var error: String?

    var body: some View {
        Form {
            if !loaded {
                HStack { ProgressView(); Text(L("Loading preferences…")).foregroundStyle(.secondary) }
            }
            Section {
                Picker(L("Preset"), selection: $preset) {
                    Text(L("Metric")).tag("metric")
                    Text(L("US")).tag("us")
                    Text(L("UK")).tag("uk")
                    Text(L("Custom")).tag("custom")
                }
                .pickerStyle(.segmented)
                .onChange(of: preset) { _, value in
                    if let match = UnitPrefs.presets.first(where: { $0.id == value }) { withMotion(.snappy) { draft.units = match.units } }
                }
                if preset == "custom" {
                    unitPicker(L("Distance"), "distance", \.distance)
                    unitPicker(L("Volume"), "volume", \.volume)
                    unitPicker(L("Fuel economy"), "economy", \.economy)
                    unitPicker(L("Price per"), "price", \.price)
                }
                UnitPreview(units: draft.units, currency: draft.currency)
            } header: {
                Text(L("Units"))
            } footer: {
                Text(L("Units apply to the app, the website and downloads. Stored values are not changed."))
            }
            Section(L("Account")) {
                HStack {
                    Text(L("Currency"))
                    Spacer()
                    TextField("PLN", text: $draft.currency).textInputAutocapitalization(.characters).autocorrectionDisabled()
                        .multilineTextAlignment(.trailing).frame(width: 80)
                        .onChange(of: draft.currency) { _, value in
                            let clean = String(value.uppercased().filter(\.isLetter).prefix(3))
                            if clean != value { draft.currency = clean }
                        }
                }
                Picker(L("Account language"), selection: $draft.language) {
                    Text("English").tag("en")
                    Text("Polski").tag("pl")
                }
                Picker(L("Theme"), selection: $draft.theme) {
                    Text(L("System")).tag("system")
                    Text(L("Light")).tag("light")
                    Text(L("Dark")).tag("dark")
                }
            }
            Section {
                Picker(L("Default vehicle"), selection: $draft.defaultCarId) {
                    Text(L("Use last fill-up")).tag(Int?.none)
                    ForEach(model.cars) { Text($0.name).tag(Int?.some($0.id)) }
                }
                Picker(L("Default station"), selection: $draft.defaultStationId) {
                    Text(L("Use last fill-up")).tag(Int?.none)
                    ForEach(model.stations) { Text($0.title).tag(Int?.some($0.id)) }
                }
            } header: {
                Text(L("New fill-ups"))
            } footer: {
                Text(L("The account language is used by the website and downloads; the theme also applies to this app."))
            }
            if let error { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline) }
        }
        .disabled(saving || !loaded)
        .navigationTitle(L("Preferences"))
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button { save() } label: { BusyLabel(title: L("Save"), busy: saving).fontWeight(.bold) }
                    .disabled(!loaded || draft == model.preferences)
                    .accessibilityIdentifier("save-preferences")
            }
        }
        .task {
            if let fresh = try? await model.client?.preferences() { model.preferences = fresh }
            if let current = model.preferences {
                draft = current
                preset = current.units.preset
                withMotion(.snappy) { loaded = true }
            } else {
                error = L("Could not load preferences. Pull to refresh on the Overview and try again.")
            }
        }
    }

    private func unitPicker(_ title: String, _ dimension: String, _ path: WritableKeyPath<UnitPrefs, String>) -> some View {
        Picker(title, selection: Binding(get: { draft.units[keyPath: path] }, set: { draft.units[keyPath: path] = $0 })) {
            ForEach(UnitPrefs.options[dimension] ?? [], id: \.code) { Text($0.label).tag($0.code) }
        }
    }

    private func save() {
        draft.currency = draft.currency.uppercased()
        guard draft.currency.count == 3 else { error = L("Enter a three-letter currency code."); Haptics.error(); return }
        if preset != "custom", let match = UnitPrefs.presets.first(where: { $0.id == preset }) { draft.units = match.units }
        saving = true
        error = nil
        Task {
            do { try await model.savePreferences(draft) } catch { Haptics.error(); self.error = error.localizedDescription }
            saving = false
        }
    }
}

/// A live example of the selected units.
struct UnitPreview: View {
    let units: UnitPrefs
    let currency: String

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(L("Example")).font(.caption.weight(.semibold)).foregroundStyle(.secondary)
            HStack(spacing: 14) {
                sample("road.lanes", Fmt.with(units.distance(500), units.distanceLabel, digits: 0))
                sample("drop.fill", Fmt.with(units.volume(40), units.volumeLabel, digits: 1))
                sample("gauge.with.needle.fill", Fmt.with(units.economy(6.5), units.economyLabel, digits: 1))
                sample("tag.fill", Fmt.with(units.price(6.5), currency + "/" + units.priceLabel, digits: 2))
            }
            .font(.caption.weight(.semibold))
            .animation(.snappy, value: units)
        }
        .padding(.vertical, 4)
    }

    private func sample(_ symbol: String, _ text: String) -> some View {
        VStack(spacing: 4) {
            Image(systemName: symbol).foregroundStyle(Theme.amber)
            Text(text).monospacedDigit().contentTransition(.numericText()).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity)
    }
}

struct TokensView: View {
    @Environment(AppModel.self) private var model
    @State private var name = ""
    @State private var creating = false
    @State private var newToken: String?
    @State private var copied = false
    @State private var revoke: APIToken?
    @State private var error: String?

    var body: some View {
        List {
            if let newToken {
                Section {
                    VStack(alignment: .leading, spacing: 10) {
                        Label(L("Copy your new token now"), systemImage: "key.fill").font(.headline).foregroundStyle(Theme.amber)
                        Text(newToken).font(.system(.footnote, design: .monospaced)).textSelection(.enabled)
                            .padding(10).frame(maxWidth: .infinity, alignment: .leading)
                            .background(Color(uiColor: .tertiarySystemFill), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                            .accessibilityIdentifier("new-token")
                        Button {
                            UIPasteboard.general.setItems([[UIPasteboard.typeAutomatic: newToken]], options: [.localOnly: true, .expirationDate: Date().addingTimeInterval(120)])
                            Haptics.success()
                            withMotion(.snappy) { copied = true }
                        } label: {
                            Label(copied ? L("Copied") : L("Copy token"), systemImage: copied ? "checkmark" : "doc.on.doc")
                                .contentTransition(.symbolEffect(.replace))
                        }
                        .buttonStyle(.borderedProminent)
                        Text(L("It is shown only once. The clipboard copy expires after two minutes.")).font(.caption).foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 4)
                }
                .transition(.move(edge: .top).combined(with: .opacity))
            }
            Section {
                HStack {
                    TextField(L("Token name, e.g. Laptop"), text: $name).accessibilityIdentifier("token-name")
                    Button { create() } label: { BusyLabel(title: L("Create"), busy: creating) }
                        .buttonStyle(.bordered)
                        .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || creating)
                        .accessibilityIdentifier("create-token")
                }
            } header: {
                Text(L("New token"))
            } footer: {
                Text(L("Personal tokens can read and change this account's data. Give each device or integration its own token."))
            }
            Section(L("Active tokens")) {
                if let tokens = model.tokens {
                    ForEach(tokens.tokens) { token in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 6) {
                                    Text(token.name.isEmpty ? L("Unnamed token") : token.name).font(.subheadline.weight(.semibold))
                                    if token.current {
                                        Text(L("This device")).font(.caption2.weight(.bold)).padding(.horizontal, 6).padding(.vertical, 2)
                                            .background(Theme.mint.opacity(0.2), in: Capsule()).foregroundStyle(Theme.mint)
                                    }
                                }
                                Text(L("Created %@", String(token.createdAt.prefix(10)))).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Button(L("Revoke"), role: .destructive) { revoke = token }.buttonStyle(.borderless)
                        }
                        .transition(.slide.combined(with: .opacity))
                    }
                    if tokens.legacy {
                        HStack {
                            Text(L("Existing API token")).font(.subheadline.weight(.semibold))
                            Spacer()
                            Button(L("Revoke"), role: .destructive) { revoke = APIToken(id: "legacy", name: L("Existing API token"), createdAt: "", current: tokens.legacyCurrent) }
                                .buttonStyle(.borderless)
                        }
                    }
                    if tokens.tokens.isEmpty && !tokens.legacy { Text(L("No tokens")).foregroundStyle(.secondary) }
                } else {
                    ForEach(0..<2, id: \.self) { _ in Text("Token name placeholder").shimmer() }
                }
            }
            if let error { Text(error).foregroundStyle(.red).font(.footnote) }
        }
        .animation(.snappy, value: model.tokens?.tokens.map(\.id))
        .navigationTitle(L("API tokens"))
        .task { await load() }
        .refreshable { await load() }
        .confirmationDialog(L("Revoke this token?"), isPresented: Binding(get: { revoke != nil }, set: { if !$0 { revoke = nil } }), titleVisibility: .visible, presenting: revoke) { token in
            Button(L("Revoke"), role: .destructive) {
                Task {
                    do { try await model.revokeToken(token) } catch { Haptics.error(); self.error = error.localizedDescription }
                }
            }
        } message: { token in
            Text(token.current ? L("This is the token this app uses. Revoking it disconnects the app.") : L("Apps using this token lose access immediately."))
        }
    }

    private func load() async {
        do { try await model.reloadTokens(); error = nil } catch { self.error = error.localizedDescription }
    }

    private func create() {
        creating = true
        error = nil
        Task {
            do {
                let token = try await model.createToken(name: name.trimmingCharacters(in: .whitespaces))
                withMotion(.spring(response: 0.45, dampingFraction: 0.8)) { newToken = token; copied = false; name = "" }
            } catch {
                Haptics.error()
                self.error = error.localizedDescription
            }
            creating = false
        }
    }
}

/// Replaces the server address or token after checking them.
struct ReconnectSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var server = ""
    @State private var token = ""
    @State private var busy = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section(L("Server address")) {
                    TextField("https://fuel.example.com/", text: $server).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                }
                Section {
                    SecureField(L("Paste API token"), text: $token).textInputAutocapitalization(.never).autocorrectionDisabled()
                } header: {
                    Text(L("API token"))
                } footer: {
                    Text(L("The connection is checked before anything is saved. HTTPS is required except for local hostnames and private IPv4 addresses."))
                }
                if let error { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline) }
            }
            .disabled(busy)
            .navigationTitle(L("Connection"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        busy = true
                        Task {
                            do { try await model.connect(address: server, token: token); dismiss() } catch { Haptics.error(); self.error = error.localizedDescription }
                            busy = false
                        }
                    } label: { BusyLabel(title: L("Connect"), busy: busy).fontWeight(.bold) }
                }
            }
            .onAppear { server = model.address }
        }
    }
}
