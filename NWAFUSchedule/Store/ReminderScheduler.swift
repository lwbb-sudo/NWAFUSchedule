import Foundation
import UserNotifications

/// 上课提醒（锁屏通知）：按每天实际执行的冬/夏令作息计算提醒时间
@MainActor
enum ReminderScheduler {
    /// iOS 最多保留 64 条待发送的本地通知
    private static let maxPending = 62
    private static let lookAheadDays = 14

    static func requestAuthorization() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
    }

    static func reschedule(store: ScheduleStore) async {
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()
        let settings = store.settings
        guard settings.remindersEnabled || settings.seasonSwitchNotice else { return }
        let status = await center.notificationSettings().authorizationStatus
        guard status == .authorized || status == .provisional else { return }

        var requests: [UNNotificationRequest] = []
        let cal = store.calendar

        // 作息切换提醒
        if settings.seasonSwitchNotice, let next = store.nextSeasonSwitch,
           let fire = cal.date(bySettingHour: 7, minute: 0, second: 0, of: next.date), fire > Date() {
            let content = UNMutableNotificationContent()
            content.title = "今日起执行\(next.season.title)"
            let s5 = NWAFUTimetable.section(5, season: next.season)?.startText ?? ""
            let s9 = NWAFUTimetable.section(9, season: next.season)?.startText ?? ""
            content.body = "下午第5节 \(s5) 上课，晚上第9节 \(s9) 上课，课表时间已自动调整。"
            content.sound = .default
            requests.append(request("season-switch", content, fire, cal))
        }

        // 每节课的提前提醒
        if settings.remindersEnabled {
            let lead = TimeInterval(settings.reminderMinutesBefore * 60)
            let now = Date()
            let upcoming = store.occurrences(from: now, days: lookAheadDays)
                .filter { $0.start.addingTimeInterval(-lead) > now }
            var lastFire: Date?
            for o in upcoming {
                if requests.count >= maxPending { break }
                let fire = o.start.addingTimeInterval(-lead)
                requests.append(request("course-\(o.id)", courseContent(o, minutes: settings.reminderMinutesBefore), fire, cal))
                lastFire = fire
            }
            // 提醒额度快用完时，提示用户打开 App 刷新（后台刷新不一定每次都能运行）
            if upcoming.count > requests.count, let last = lastFire {
                let content = UNMutableNotificationContent()
                content.title = "西农课表"
                content.body = "上课提醒即将用完，打开一下 App 即可继续接收后续提醒。"
                requests.append(request("refresh-nudge", content, last.addingTimeInterval(30 * 60), cal))
            }
        }

        for r in requests { try? await center.add(r) }
    }

    /// 立即（5 秒后）发一条测试通知，方便锁屏查看效果
    static func sendTest(store: ScheduleStore) async -> Bool {
        guard await requestAuthorization() else { return false }
        let now = Date()
        let sample = store.occurrences(from: now, days: 7).first { $0.start > now }
        let content: UNMutableNotificationContent
        if let o = sample {
            content = courseContent(o, minutes: store.settings.reminderMinutesBefore)
        } else {
            content = UNMutableNotificationContent()
            content.title = "📚 高等数学A2 · \(store.settings.reminderMinutesBefore)分钟后上课"
            content.body = "08:00-09:40 · 教三南403 · 第1-2节（示例）"
            content.sound = .default
        }
        let req = UNNotificationRequest(identifier: "test-\(UUID().uuidString)", content: content,
                                        trigger: UNTimeIntervalNotificationTrigger(timeInterval: 5, repeats: false))
        try? await UNUserNotificationCenter.current().add(req)
        return true
    }

    private static func courseContent(_ o: Occurrence, minutes: Int) -> UNMutableNotificationContent {
        let fmt = DateFormatter()
        fmt.dateFormat = "HH:mm"
        let c = o.course
        let content = UNMutableNotificationContent()
        content.title = "📚 \(c.name) · \(minutes)分钟后上课"
        var parts = ["\(fmt.string(from: o.start))-\(fmt.string(from: o.end))"]
        if !c.location.isEmpty { parts.append(c.location) }
        if !c.teacher.isEmpty { parts.append(c.teacher) }
        content.body = parts.joined(separator: " · ") + "\n\(c.sectionText)（\(o.season.title)）"
        content.sound = .default
        content.threadIdentifier = "course-reminder"
        if #available(iOS 15.0, *) {
            content.interruptionLevel = .timeSensitive // 有权限时可穿透专注模式，无权限时按普通通知处理
            content.relevanceScore = 1
        }
        return content
    }

    private static func request(_ id: String, _ content: UNNotificationContent, _ fire: Date, _ cal: Calendar) -> UNNotificationRequest {
        let comps = cal.dateComponents([.year, .month, .day, .hour, .minute], from: fire)
        return UNNotificationRequest(identifier: id, content: content,
                                     trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false))
    }
}
