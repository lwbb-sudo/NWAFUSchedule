import SwiftUI

@main
struct NWAFUScheduleApp: App {
    @StateObject private var store = ScheduleStore()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(store)
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                // 每次回到前台刷新：日期变化后作息/周次/提醒自动更新
                store.objectWillChange.send()
                store.refreshReminders()
            }
        }
    }
}

struct ContentView: View {
    var body: some View {
        TabView {
            ScheduleView()
                .tabItem { Label("课表", systemImage: "calendar") }
            TodayView()
                .tabItem { Label("今日", systemImage: "clock") }
            SettingsView()
                .tabItem { Label("设置", systemImage: "gearshape") }
        }
    }
}
