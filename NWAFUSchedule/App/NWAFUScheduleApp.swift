import SwiftUI

@main
struct NWAFUScheduleApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @StateObject private var store = ScheduleStore()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(store)
                .environment(\.locale, Locale(identifier: "zh_CN")) // 日期选择器显示中文
        }
        .onChange(of: scenePhase) { phase in
            switch phase {
            case .active:
                // 每次回到前台刷新：日期变化后作息/周次/提醒自动更新
                store.objectWillChange.send()
                store.refreshReminders()
            case .background:
                AppDelegate.scheduleBackgroundRefresh()
            default:
                break
            }
        }
    }
}

struct ContentView: View {
    var body: some View {
        // 单页布局：今日、设置通过底部悬浮栏以弹窗打开
        ScheduleView()
    }
}
