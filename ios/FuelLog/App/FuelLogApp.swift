import SwiftUI

@main
struct FuelLogApp: App {
    @State private var model = AppModel()
    @AppStorage(AppLanguage.key) private var language = "system"

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                // Rebuild the interface when the app language changes, so every L() string updates.
                .id(language)
                .environment(\.locale, AppLanguage.locale)
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var model

    var colorScheme: ColorScheme? {
        switch model.preferences?.theme {
        case "light": return .light
        case "dark": return .dark
        default: return nil
        }
    }

    var body: some View {
        ZStack(alignment: .top) {
            if model.isConnected {
                MainTabs()
                    .transition(.asymmetric(insertion: .scale(scale: 1.04).combined(with: .opacity), removal: .opacity))
            } else {
                OnboardingView()
                    .transition(.asymmetric(insertion: .opacity, removal: .scale(scale: 0.92).combined(with: .opacity)))
            }
            if let toast = model.toast {
                ToastBanner(toast: toast)
                    .padding(.top, 6)
                    .transition(.move(edge: .top).combined(with: .opacity).combined(with: .scale(scale: 0.9)))
                    .zIndex(10)
                    .onTapGesture { withMotion(.snappy) { model.toast = nil } }
            }
        }
        .animation(.spring(response: 0.6, dampingFraction: 0.85), value: model.isConnected)
        .tint(Theme.amber)
        .preferredColorScheme(colorScheme)
    }
}

struct MainTabs: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        TabView(selection: $model.tab) {
            DashboardView(switchTab: { model.tab = $0 })
                .tabItem { Label(L("Overview"), systemImage: "gauge.with.dots.needle.67percent") }
                .tag("overview")
            FillupsView()
                .tabItem { Label(L("Fill-ups"), systemImage: "fuelpump.fill") }
                .badge(model.alerts.count)
                .tag("fillups")
            GarageView()
                .tabItem { Label(L("Garage"), systemImage: "car.2.fill") }
                .tag("garage")
            ServiceView()
                .tabItem { Label(L("Service"), systemImage: "wrench.and.screwdriver.fill") }
                .badge(model.dueServiceCount)
                .tag("service")
            SettingsView()
                .tabItem { Label(L("Settings"), systemImage: "gearshape.fill") }
                .tag("settings")
        }
        .task { if !model.loadedOnce { await model.refreshAll() } }
        .sensoryFeedback(.selection, trigger: model.tab)
    }
}
