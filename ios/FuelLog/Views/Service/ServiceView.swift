import SwiftUI

struct ServiceView: View {
    @Environment(AppModel.self) private var model
    @State private var creating = false
    @State private var carFilter: Int?

    private var tasks: [MaintenanceTask] {
        model.maintenance.tasks.filter { carFilter == nil || $0.carId == carFilter }.sorted { ($0.statusRank, $0.remainingDays ?? 1e9) < ($1.statusRank, $1.remainingDays ?? 1e9) }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    summary.appear(0)
                    if model.cars.count > 1 {
                        ChipBar(items: [nil] + model.cars.map { Optional($0.id) }, selection: $carFilter,
                                title: { id in id.flatMap { id in model.cars.first { $0.id == id }?.name } ?? L("All vehicles") })
                            .padding(.horizontal, -16)
                    }
                    if tasks.isEmpty {
                        EmptyState(symbol: "wrench.and.screwdriver", title: L("No maintenance tasks"),
                                   message: L("Track oil changes, inspections and other service by distance, time or both."),
                                   action: (title: L("Add task"), run: { creating = true }))
                            .card()
                    } else {
                        LazyVStack(spacing: 12) {
                            ForEach(Array(tasks.enumerated()), id: \.element.id) { index, task in
                                NavigationLink(value: task.id) { TaskCard(task: task) }
                                    .buttonStyle(PressableStyle())
                                    .appear(index + 1)
                                    .scrollFade()
                            }
                        }
                        .animation(.snappy, value: tasks.map(\.id))
                    }
                }
                .padding(16)
                .padding(.bottom, 40)
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L("Service"))
            .navigationDestination(for: Int.self) { id in TaskDetail(taskId: id) }
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button { creating = true } label: { Image(systemName: "plus.circle.fill").font(.title3) }
                        .accessibilityLabel(L("Add task"))
                        .accessibilityIdentifier("add-task")
                        .disabled(model.cars.isEmpty)
                }
            }
            .refreshable { await model.reloadMaintenance() }
            .sheet(isPresented: $creating) { TaskEditor(task: nil) }
        }
    }

    private var summary: some View {
        let all = model.maintenance.tasks
        let overdue = all.filter { $0.status == "overdue" }.count
        let soon = all.filter { $0.status == "soon" }.count
        let ok = all.filter { $0.status == "ok" }.count
        return HStack(spacing: 12) {
            summaryTile(L("Overdue"), overdue, .red, "exclamationmark.octagon.fill")
            summaryTile(L("Due soon"), soon, .orange, "clock.badge.exclamationmark.fill")
            summaryTile(L("On track"), ok, Theme.mint, "checkmark.seal.fill")
        }
    }

    private func summaryTile(_ title: String, _ count: Int, _ tint: Color, _ symbol: String) -> some View {
        VStack(spacing: 6) {
            Image(systemName: symbol).font(.title3).foregroundStyle(tint).symbolEffect(.bounce, value: count)
            Text("\(count)").font(.title2.weight(.heavy)).monospacedDigit().contentTransition(.numericText(value: Double(count)))
            Text(title).font(.caption.weight(.semibold)).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 14)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(count > 0 && tint != Theme.mint ? tint.opacity(0.35) : .clear))
        .animation(.snappy, value: count)
    }
}

/// Describes what remains until a task is due.
func remainingText(_ task: MaintenanceTask, _ units: UnitPrefs) -> String {
    var parts: [String] = []
    if let km = task.remainingKm {
        let value = Fmt.with(units.distance(abs(km)), units.distanceLabel, digits: 0)
        parts.append(km < 0 ? L("%@ overdue", value) : L("%@ left", value))
    }
    if let days = task.remainingDays {
        let n = Int(abs(days).rounded())
        parts.append(days < 0 ? L("%d days overdue", n) : L("%d days left", n))
    }
    return parts.isEmpty ? L("Not enough data yet") : parts.joined(separator: " · ")
}

func statusLabel(_ status: String) -> String {
    ["overdue": L("Overdue"), "soon": L("Due soon"), "ok": L("On track")][status] ?? L("Unknown")
}

struct TaskCard: View {
    @Environment(AppModel.self) private var model
    let task: MaintenanceTask
    @State private var pulse = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let tint = Theme.color(forStatus: task.status)
        HStack(spacing: 14) {
            ZStack {
                ProgressRing(progress: min(1, task.progress ?? 0), tint: tint, lineWidth: 6)
                Image(systemName: icon).font(.headline).foregroundStyle(tint)
            }
            .frame(width: 52, height: 52)
            .scaleEffect(task.status == "overdue" && pulse ? 1.06 : 1)
            VStack(alignment: .leading, spacing: 4) {
                Text(task.name).font(.headline).foregroundStyle(.primary)
                Text(task.carName).font(.caption).foregroundStyle(.secondary)
                Text(remainingText(task, model.units)).font(.caption.weight(.semibold)).foregroundStyle(tint)
            }
            Spacer(minLength: 0)
            Text(statusLabel(task.status)).font(.caption2.weight(.bold)).padding(.horizontal, 8).padding(.vertical, 4)
                .background(tint.opacity(0.15), in: Capsule()).foregroundStyle(tint)
        }
        .card(padding: 14)
        .onAppear {
            guard task.status == "overdue", !reduceMotion else { return }
            withAnimation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true)) { pulse = true }
        }
        .accessibilityElement(children: .combine)
    }

    private var icon: String {
        let name = task.name.lowercased()
        if name.contains("oil") || name.contains("olej") { return "drop.fill" }
        if name.contains("tyre") || name.contains("tire") || name.contains("opon") { return "circle.circle" }
        if name.contains("inspect") || name.contains("przegl") { return "checklist" }
        if name.contains("filter") || name.contains("filtr") { return "aqi.medium" }
        if name.contains("brake") || name.contains("hamul") { return "exclamationmark.brakesignal" }
        return "wrench.adjustable.fill"
    }
}

struct TaskDetail: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let taskId: Int
    @State private var editing = false
    @State private var markingDone = false
    @State private var confirmDelete = false
    @State private var deleteRecord: ServiceRecord?

    var body: some View {
        if let task = model.maintenance.tasks.first(where: { $0.id == taskId }) {
            content(task)
        } else {
            EmptyState(symbol: "wrench.and.screwdriver", title: L("Task not found"), message: L("It may have been deleted."))
        }
    }

    private func content(_ task: MaintenanceTask) -> some View {
        let tint = Theme.color(forStatus: task.status)
        let u = model.units
        return List {
            Section {
                VStack(spacing: 12) {
                    ZStack {
                        ProgressRing(progress: min(1, task.progress ?? 0), tint: tint, lineWidth: 12)
                        VStack(spacing: 2) {
                            Text(statusLabel(task.status)).font(.headline).foregroundStyle(tint)
                            if let progress = task.progress { Text(Fmt.number(min(progress, 9.99) * 100, digits: 0) + "%").font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                    .frame(width: 140, height: 140)
                    Text(task.name).font(.title2.weight(.bold))
                    Text(task.carName).foregroundStyle(.secondary)
                    Text(remainingText(task, u)).font(.subheadline.weight(.semibold)).foregroundStyle(tint)
                    Button { markingDone = true } label: {
                        Label(L("Mark as done"), systemImage: "checkmark.seal.fill").font(.headline).foregroundStyle(.white)
                            .frame(maxWidth: .infinity).padding(.vertical, 13)
                            .background(Theme.accentGradient, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(PressableStyle())
                    .accessibilityIdentifier("mark-done")
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
            }
            Section(L("Schedule")) {
                LabeledContent(L("Every"), value: intervalText(task))
                if let due = task.dueKm { LabeledContent(L("Due at"), value: Fmt.with(u.distance(due), u.distanceLabel, digits: 0)) }
                if let date = task.dueDate { LabeledContent(L("Due on"), value: Fmt.date(date) + " (" + Fmt.relative(date) + ")") }
                if let km = task.currentKm {
                    LabeledContent(L("Current reading"), value: Fmt.with(u.distance(km), u.distanceLabel, digits: 0) + (task.currentKmDate.map { " · " + Fmt.date($0, style: .short) } ?? ""))
                }
                if !task.notes.isEmpty { Text(task.notes).font(.callout).foregroundStyle(.secondary) }
            }
            Section(L("Service history")) {
                ForEach(task.history) { record in
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            Text(Fmt.date(record.doneAt)).font(.subheadline.weight(.semibold))
                            Spacer()
                            if let cost = record.cost { Text(Fmt.money(cost, model.currency)).font(.subheadline).monospacedDigit() }
                        }
                        if let km = record.odometerKm { Text(Fmt.with(u.distance(km), u.distanceLabel, digits: 0)).font(.caption).foregroundStyle(.secondary) }
                        if !record.notes.isEmpty { Text(record.notes).font(.caption).foregroundStyle(.secondary) }
                    }
                    .swipeActions {
                        Button(role: .destructive) { deleteRecord = record } label: { Label(L("Delete"), systemImage: "trash") }
                    }
                }
                if task.history.count == 1 {
                    Text(L("A task keeps at least one service record.")).font(.caption).foregroundStyle(.secondary)
                }
            }
            Section {
                Button(L("Delete task"), role: .destructive) { confirmDelete = true }
            }
        }
        .navigationTitle(task.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .primaryAction) { Button(L("Edit")) { editing = true } } }
        .sheet(isPresented: $editing) { TaskEditor(task: task) }
        .sheet(isPresented: $markingDone) { MarkDoneSheet(task: task) }
        .confirmationDialog(L("Delete this task and its history?"), isPresented: $confirmDelete, titleVisibility: .visible) {
            Button(L("Delete task"), role: .destructive) {
                Task {
                    do { try await model.deleteTask(task); dismiss() } catch { model.show(.error(error.localizedDescription)) }
                }
            }
        }
        .confirmationDialog(L("Delete this service record?"), isPresented: Binding(get: { deleteRecord != nil }, set: { if !$0 { deleteRecord = nil } }),
                            titleVisibility: .visible, presenting: deleteRecord) { record in
            Button(L("Delete"), role: .destructive) {
                Task {
                    do { try await model.deleteRecord(record) } catch { Haptics.error(); model.show(.error(error.localizedDescription)) }
                }
            }
        }
    }

    private func intervalText(_ task: MaintenanceTask) -> String {
        var parts: [String] = []
        if let km = task.intervalKm { parts.append(Fmt.with(model.units.distance(km), model.units.distanceLabel, digits: 0)) }
        if let months = task.intervalMonths { parts.append(months == 1 ? L("1 month") : L("%d months", months)) }
        return parts.joined(separator: " " + L("or") + " ")
    }
}

struct TaskEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let task: MaintenanceTask?
    @State private var carId = 0
    @State private var name = ""
    @State private var distance = ""
    @State private var months = ""
    @State private var notes = ""
    @State private var lastDone = Date()
    @State private var odometer = ""
    @State private var saving = false
    @State private var error: String?

    static let suggestions = ["Oil change", "Tyre rotation", "Inspection", "Brake fluid", "Air filter", "Timing belt"]

    var body: some View {
        NavigationStack {
            Form {
                Section(L("Task")) {
                    Picker(L("Vehicle"), selection: $carId) { ForEach(model.cars) { Text($0.name).tag($0.id) } }
                    TextField(L("Name"), text: $name).accessibilityIdentifier("task-name")
                    if task == nil && name.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack {
                                ForEach(Self.suggestions, id: \.self) { suggestion in
                                    Button(L(suggestion)) { withMotion(.snappy) { name = L(suggestion) } }
                                        .buttonStyle(.bordered).controlSize(.small)
                                }
                            }
                        }
                        .transition(.opacity)
                    }
                }
                Section {
                    NumberField(title: L("Every"), text: $distance, unit: model.units.distanceLabel, identifier: "task-distance")
                    NumberField(title: L("or every"), text: $months, unit: L("months"), identifier: "task-months")
                } header: {
                    Text(L("Interval"))
                } footer: {
                    Text(L("Fill in a distance, a time, or both. The task is due at whichever comes first."))
                }
                if task == nil {
                    Section(L("Last done")) {
                        DatePicker(L("Date"), selection: $lastDone, in: ...Date(), displayedComponents: .date)
                        NumberField(title: L("Odometer"), text: $odometer, unit: model.units.distanceLabel, identifier: "task-odometer")
                    }
                }
                Section(L("Notes")) { TextField(L("Optional"), text: $notes, axis: .vertical).lineLimit(2...5) }
                if let error { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline) }
            }
            .disabled(saving)
            .navigationTitle(task == nil ? L("New task") : L("Edit task"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button { save() } label: { BusyLabel(title: L("Save"), busy: saving).fontWeight(.bold) }.accessibilityIdentifier("save-task") }
            }
            .onAppear(perform: load)
        }
    }

    private func load() {
        if let task {
            carId = task.carId
            name = task.name
            distance = Fmt.field(model.units.distance(task.intervalKm), digits: 0)
            months = task.intervalMonths.map(String.init) ?? ""
            notes = task.notes
        } else {
            carId = model.carId ?? model.cars.first?.id ?? 0
            if let km = model.form?.history[carId]?.last?.km { odometer = Fmt.field(model.units.distance(km), digits: 0) }
        }
    }

    private func save() {
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else { return fail(L("Enter a task name.")) }
        let km = parseNumber(distance)
        let monthCount = Int(months.trimmingCharacters(in: .whitespaces))
        if !distance.isEmpty && (km ?? 0) <= 0 { return fail(L("Enter a positive distance interval.")) }
        if !months.isEmpty && monthCount == nil { return fail(L("Enter the time interval in whole months.")) }
        guard km != nil || monthCount != nil else { return fail(L("Enter a distance interval, a time interval, or both.")) }
        var fields: [String: Any?] = [
            "car_id": String(carId), "name": trimmed, "notes": notes,
            "interval_distance": km.map { apiNumber(model.units.kilometers($0)) } ?? "",
            "interval_months": monthCount.map(String.init) ?? "",
        ]
        if task == nil {
            fields["last_done_at"] = Day.string(lastDone)
            if let reading = parseNumber(odometer) { fields["odometer"] = apiNumber(model.units.kilometers(reading)) }
            else if km != nil { return fail(L("Enter the odometer reading for a task with a distance interval.")) }
        }
        saving = true
        Task {
            do {
                try await model.saveTask(id: task?.id, fields: fields)
                dismiss()
            } catch {
                fail(error.localizedDescription)
            }
            saving = false
        }
    }

    private func fail(_ message: String) {
        Haptics.error()
        withMotion(.snappy) { error = message }
    }
}

struct MarkDoneSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let task: MaintenanceTask
    @State private var date = Date()
    @State private var odometer = ""
    @State private var cost = ""
    @State private var notes = ""
    @State private var saving = false
    @State private var done = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    DatePicker(L("Date"), selection: $date, in: ...Date(), displayedComponents: .date)
                    NumberField(title: L("Odometer"), text: $odometer, unit: model.units.distanceLabel, identifier: "done-odometer")
                    NumberField(title: L("Cost (optional)"), text: $cost, unit: model.currency, identifier: "done-cost")
                    TextField(L("Notes (optional)"), text: $notes, axis: .vertical)
                } footer: {
                    if task.intervalKm != nil { Text(L("The odometer reading is required for a task with a distance interval.")) }
                }
                if let error { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.subheadline) }
            }
            .overlay {
                if done {
                    Image(systemName: "checkmark.seal.fill").font(.system(size: 90)).foregroundStyle(Theme.mint)
                        .symbolEffect(.bounce, value: done)
                        .transition(.scale(scale: 0.3).combined(with: .opacity))
                }
            }
            .disabled(saving)
            .navigationTitle(task.name)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button { save() } label: { BusyLabel(title: L("Save"), busy: saving).fontWeight(.bold) }.accessibilityIdentifier("save-done") }
            }
            .onAppear {
                if let km = task.currentKm { odometer = Fmt.field(model.units.distance(km), digits: 0) }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func save() {
        var fields: [String: Any?] = ["done_at": Day.string(date), "notes": notes]
        if let km = parseNumber(odometer) { fields["odometer"] = apiNumber(model.units.kilometers(km)) }
        else if task.intervalKm != nil { Haptics.error(); withMotion(.snappy) { error = L("Enter the odometer reading for a task with a distance interval.") }; return }
        if !cost.isEmpty {
            guard let value = parseNumber(cost), value >= 0 else { Haptics.error(); withMotion(.snappy) { error = L("Enter a valid cost or leave it empty.") }; return }
            fields["cost"] = apiNumber(value)
        }
        saving = true
        Task {
            do {
                try await model.markDone(task, fields: fields)
                withMotion(.spring(response: 0.4, dampingFraction: 0.6)) { done = true }
                try? await Task.sleep(nanoseconds: 700_000_000)
                dismiss()
            } catch {
                Haptics.error()
                withMotion(.snappy) { self.error = error.localizedDescription }
            }
            saving = false
        }
    }
}
