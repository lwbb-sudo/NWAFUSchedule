import SwiftUI

/// 周次校准：选择「第几周 + 星期几」以及它对应的日期，
/// 例如「第16周 星期一 = 12月21日」，自动推算第一周周一。
/// 星期与日期联动：改日期会同步星期，改星期会把日期移到同一周的那一天。
struct WeekCalibrator: View {
    @Binding var semesterStart: Date
    var maxWeeks: Int = 30

    @State private var week = 1
    @State private var date = Date()
    @State private var ready = false
    private let cal = Calendar.nwafu

    var body: some View {
        Group {
            Picker("第几周", selection: $week) {
                ForEach(1...max(1, maxWeeks), id: \.self) { Text("第\($0)周").tag($0) }
            }
            Picker("星期几", selection: weekdayBinding) {
                ForEach(1...7, id: \.self) { Text(Weekday.longName($0)).tag($0) }
            }
            DatePicker("对应日期", selection: $date, displayedComponents: .date)
            LabeledContent("推算出第一周周一", value: Self.format(cal.mondayOfWeek(semesterStart)))
        }
        .onAppear(perform: syncFromStart)
        .onChange(of: week) { _ in apply() }
        .onChange(of: date) { _ in apply() }
    }

    private var weekdayBinding: Binding<Int> {
        Binding(
            get: { cal.isoWeekday(date) },
            set: { wd in
                date = cal.date(byAdding: .day, value: wd - cal.isoWeekday(date), to: date) ?? date
            }
        )
    }

    /// 打开时显示「今天是第几周星期几」
    private func syncFromStart() {
        ready = false
        let start = cal.mondayOfWeek(semesterStart)
        let today = cal.startOfDay(for: Date())
        let days = cal.dateComponents([.day], from: start, to: today).day ?? 0
        let w = Int(floor(Double(days) / 7.0)) + 1
        if (1...max(1, maxWeeks)).contains(w) {
            week = w
            date = today
        } else {
            week = 1
            date = start
        }
        DispatchQueue.main.async { ready = true }
    }

    private func apply() {
        guard ready else { return }
        let monday = cal.mondayOfWeek(date)
        semesterStart = cal.date(byAdding: .day, value: -(week - 1) * 7, to: monday) ?? monday
    }

    static func format(_ d: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "yyyy年M月d日"
        return f.string(from: d)
    }
}
