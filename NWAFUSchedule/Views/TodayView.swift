import SwiftUI

struct TodayView: View {
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss
    @State private var now = Date()
    private let timer = Timer.publish(every: 30, on: .main, in: .common).autoconnect()

    var body: some View {
        let cal = store.calendar
        let season = store.season(on: now)
        let todayList = store.occurrences(from: now, days: 1)
        let tomorrow = cal.date(byAdding: .day, value: 1, to: now) ?? now
        let tomorrowList = store.occurrences(from: tomorrow, days: 1)
        let week = store.week(of: now)

        NavigationStack {
            List {
                Section {
                    HStack(spacing: 14) {
                        Image(systemName: season.symbol)
                            .font(.title)
                            .foregroundStyle(season == .summer ? Color.orange : Color.cyan)
                            .frame(width: 40)
                        VStack(alignment: .leading, spacing: 4) {
                            Text("当前执行：\(season.title)").font(.headline)
                            Text(seasonDetail).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    .padding(.vertical, 4)
                    LabeledContent("今天", value: "\(dateText(now)) \(Weekday.name(cal.isoWeekday(now)))")
                    LabeledContent("教学周", value: weekText(week))
                }

                Section("今天的课") {
                    if todayList.isEmpty {
                        Text("今天没有课 🎉").foregroundStyle(.secondary)
                    } else {
                        ForEach(todayList) { o in OccurrenceRow(occurrence: o, now: now) }
                    }
                }

                Section("明天的课（\(store.season(on: tomorrow).title)）") {
                    if tomorrowList.isEmpty {
                        Text("明天没有课").foregroundStyle(.secondary)
                    } else {
                        ForEach(tomorrowList) { o in OccurrenceRow(occurrence: o, now: now) }
                    }
                }
            }
            .navigationTitle("今日")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } }
            }
            .onReceive(timer) { now = $0 }
            .onAppear { now = Date() }
        }
    }

    private var seasonDetail: String {
        let s = store.settings
        switch s.seasonMode {
        case .auto:
            var text = "夏令 \(s.summerStartMonth)月\(s.summerStartDay)日起，冬令 \(s.winterStartMonth)月\(s.winterStartDay)日起"
            if let next = store.nextSeasonSwitch {
                text += "\n下次切换：\(dateText(next.date, withYear: true)) → \(next.season.title)"
            }
            return text
        case .summer, .winter:
            return "已在设置中固定作息，不会自动切换"
        }
    }

    private func weekText(_ w: Int) -> String {
        if w < 1 { return "未开学（距第1周还有 \(1 - w) 周）" }
        if w > store.settings.totalWeeks { return "第\(w)周（已超出本学期）" }
        return "第\(w)周 / 共\(store.settings.totalWeeks)周"
    }

    private func dateText(_ d: Date, withYear: Bool = false) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = withYear ? "yyyy年M月d日" : "M月d日"
        return f.string(from: d)
    }
}

struct OccurrenceRow: View {
    let occurrence: Occurrence
    let now: Date

    var body: some View {
        let c = occurrence.course
        HStack(alignment: .top, spacing: 12) {
            RoundedRectangle(cornerRadius: 3).fill(c.color).frame(width: 5)
            VStack(alignment: .leading, spacing: 3) {
                HStack {
                    Text(c.name).font(.headline)
                    Spacer()
                    Text(status).font(.caption.weight(.semibold)).foregroundStyle(statusColor)
                }
                Text("\(time(occurrence.start))-\(time(occurrence.end)) · \(c.sectionText)")
                    .font(.subheadline)
                if !c.location.isEmpty || !c.teacher.isEmpty {
                    Text([c.location, c.teacher].filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .padding(.vertical, 2)
    }

    private var status: String {
        if now >= occurrence.end { return "已结束" }
        if now >= occurrence.start { return "上课中" }
        let mins = Int(occurrence.start.timeIntervalSince(now) / 60)
        if mins < 60 { return "\(mins)分钟后" }
        if Calendar.nwafu.isDate(now, inSameDayAs: occurrence.start) { return "\(mins / 60)小时后" }
        return ""
    }

    private var statusColor: Color {
        if now >= occurrence.end { return .secondary }
        if now >= occurrence.start { return .green }
        return .orange
    }

    private func time(_ d: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        return f.string(from: d)
    }
}
