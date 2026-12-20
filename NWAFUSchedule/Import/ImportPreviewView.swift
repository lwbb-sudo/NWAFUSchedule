import SwiftUI

struct ImportPreviewView: View {
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss

    let candidates: [ImportCandidate]
    var onFinish: () -> Void

    @State private var selection = 0
    @State private var semesterStart: Date
    @State private var totalWeeks: Int
    @State private var enableReminders = true

    init(candidates: [ImportCandidate], initialStart: Date, initialWeeks: Int, onFinish: @escaping () -> Void) {
        self.candidates = candidates
        self.onFinish = onFinish
        _semesterStart = State(initialValue: initialStart)
        _totalWeeks = State(initialValue: initialWeeks)
    }

    private var current: [Course] {
        candidates.indices.contains(selection) ? candidates[selection].courses : []
    }

    var body: some View {
        NavigationStack {
            List {
                if candidates.count > 1 {
                    Section {
                        Picker("数据来源", selection: $selection) {
                            ForEach(candidates.indices, id: \.self) { i in
                                Text("\(candidates[i].source)（\(candidates[i].courses.count)条）").tag(i)
                            }
                        }
                    } footer: {
                        Text("页面上识别到多份课表数据，默认选中最新加载的一份。")
                    }
                }

                Section {
                    WeekCalibrator(semesterStart: $semesterStart, maxWeeks: 30)
                    Stepper("本学期共 \(totalWeeks) 周", value: $totalWeeks, in: 1...30)
                    Toggle("开启上课前锁屏提醒", isOn: $enableReminders)
                } header: {
                    Text("学期与周次")
                } footer: {
                    Text("教务课表不包含开学日期，请按校历校准：例如 第16周、星期一、12月21日。")
                }

                Section("共 \(current.count) 条上课安排") {
                    ForEach(current) { c in
                        VStack(alignment: .leading, spacing: 3) {
                            Text(c.name).font(.headline)
                            Text("\(c.weekdayText) \(c.sectionText) · \(c.weeks.isEmpty ? "周次未知（将视为每周）" : c.weeksText)")
                                .font(.subheadline)
                            if !c.location.isEmpty || !c.teacher.isEmpty {
                                Text([c.location, c.teacher].filter { !$0.isEmpty }.joined(separator: " · "))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                }
            }
            .navigationTitle("确认导入")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Menu("导入") {
                        Button("替换现有课表") { apply(replace: true) }
                        Button("追加到现有课表") { apply(replace: false) }
                    }
                    .disabled(current.isEmpty)
                }
            }
        }
    }

    private func apply(replace: Bool) {
        var s = store.settings
        s.semesterStart = Calendar.nwafu.mondayOfWeek(semesterStart)
        s.totalWeeks = max(totalWeeks, current.flatMap(\.weeks).max() ?? 0)
        store.settings = s
        let all = Array(1...s.totalWeeks)
        let prepared = current.map { c -> Course in
            var c = c
            c.id = UUID()
            if c.weeks.isEmpty { c.weeks = all }
            return c
        }
        store.importCourses(prepared, replace: replace)
        if enableReminders {
            let store = self.store
            Task {
                if await ReminderScheduler.requestAuthorization() {
                    store.settings.remindersEnabled = true
                }
            }
        }
        onFinish()
    }
}
