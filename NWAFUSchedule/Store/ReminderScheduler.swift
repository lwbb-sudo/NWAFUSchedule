import Foundation
import UserNotifications

/// 上课提醒：按每天实际执行的冬/夏令作息计算提醒时间
@MainActor
enum ReminderScheduler {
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
            let comps = cal.dateComponents([.year, .month, .day, .hour, .minute], from: fire)
            requests.append(UNNotificationRequest(identifier: "season-switch", content: content,
                                                  trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)))
        }

        // 课程提醒（iOS 最多 64 条待发送通知，这里取最近 7 天内的前 60 条）
        if settings.remindersEnabled {
            let lead = TimeInterval(settings.reminderMinutesBefore * 60)
            let now = Date()
            let fmt = DateFormatter()
            fmt.dateFormat = "HH:mm"
            for o in store.occurrences(from: now, days: 7) where o.start.addingTimeInterval(-lead) > now {
                if requests.count >= 60 { break }
                let content = UNMutableNotificationContent()
                content.title = o.course.name
                var body = "\(fmt.string(from: o.start)) 上课（\(o.course.sectionText)，\(o.season.title)）"
                if !o.course.location.isEmpty { body += " · \(o.course.location)" }
                content.body = body
                content.sound = .default
                let fire = o.start.addingTimeInterval(-lead)
                let comps = cal.dateComponents([.year, .month, .day, .hour, .minute], from: fire)
                requests.append(UNNotificationRequest(identifier: "course-\(o.id)", content: content,
                                                      trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)))
            }
        }

        for r in requests { try? await center.add(r) }
    }
}
