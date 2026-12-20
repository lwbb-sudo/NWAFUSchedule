import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss
    @State private var showImport = false
    @State private var pasteCandidates: [ImportCandidate] = []
    @State private var showPastePreview = false
    @State private var message: String?
    @State private var confirmClear = false

    var body: some View {
        NavigationStack {
            Form {
                semesterSection
                seasonSection
                displaySection
                reminderSection
                dataSection
                Section {
                    LabeledContent("适配学校", value: "西北农林科技大学")
                    LabeledContent("版本", value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0")
                } footer: {
                    Text("作息时间依据西北农林科技大学教务处公布的《作息时间表》。如学校调整，可在「作息切换」中修改切换日期。")
                }
            }
            .navigationTitle("设置")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } }
            }
            .sheet(isPresented: $showImport) { JWImportView() }
            .sheet(isPresented: $showPastePreview) {
                ImportPreviewView(candidates: pasteCandidates,
                                  initialStart: store.settings.semesterStart,
                                  initialWeeks: store.settings.totalWeeks) { showPastePreview = false }
            }
            .alert("提示", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("好", role: .cancel) {}
            } message: {
                Text(message ?? "")
            }
            .confirmationDialog("确定清空所有课程吗？", isPresented: $confirmClear, titleVisibility: .visible) {
                Button("清空课表", role: .destructive) { store.removeAll() }
            }
        }
    }

    // MARK: - 学期

    private var semesterSection: some View {
        Section {
            WeekCalibrator(semesterStart: Binding(
                get: { store.settings.semesterStart },
                set: { store.settings.semesterStart = store.calendar.mondayOfWeek($0) }
            ), maxWeeks: max(store.settings.totalWeeks, 30))
            Stepper("学期总周数：\(store.settings.totalWeeks)", value: $store.settings.totalWeeks, in: 1...30)
        } header: {
            Text("学期与周次")
        } footer: {
            Text("按校历填写任意一天即可，例如：第16周、星期一、12月21日。改日期时星期会自动跟着变。")
        }
    }

    // MARK: - 作息

    private var seasonSection: some View {
        Section {
            Picker("作息模式", selection: $store.settings.seasonMode) {
                ForEach(SeasonMode.allCases) { Text($0.title).tag($0) }
            }
            if store.settings.seasonMode == .auto {
                MonthDayPicker(title: "夏令作息开始",
                               month: $store.settings.summerStartMonth,
                               day: $store.settings.summerStartDay)
                MonthDayPicker(title: "冬令作息开始",
                               month: $store.settings.winterStartMonth,
                               day: $store.settings.winterStartDay)
                Button("恢复学校默认（5月1日 / 10月1日）") {
                    store.settings.summerStartMonth = 5
                    store.settings.summerStartDay = 1
                    store.settings.winterStartMonth = 10
                    store.settings.winterStartDay = 1
                }
            }
            LabeledContent("今天执行", value: store.season(on: Date()).title)
            NavigationLink("查看作息时间表") { TimetableView() }
        } header: {
            Text("作息切换")
        } footer: {
            Text("自动模式下，课表、今日页和上课提醒都会按当天日期使用对应作息：夏令作息下午、晚上的课比冬令晚 30 分钟。")
        }
    }

    // MARK: - 显示

    private var displaySection: some View {
        Section {
            Toggle("显示周六、周日", isOn: $store.settings.showWeekend)
            Toggle("显示非本周课程", isOn: $store.settings.showOtherWeekCourses)
            if store.settings.showOtherWeekCourses {
                VStack(alignment: .leading, spacing: 6) {
                    Text("非本周课程不透明度：\(Int(store.settings.otherWeekOpacity * 100))%")
                    Slider(value: $store.settings.otherWeekOpacity, in: 0.1...0.9, step: 0.05)
                }
            }
            Stepper("课程字号：\(Int(store.settings.courseFontSize))", value: $store.settings.courseFontSize, in: 10...18, step: 1)
            HStack(spacing: 20) {
                Spacer()
                previewBlock(active: true)
                previewBlock(active: false)
                Spacer()
            }
            .padding(.vertical, 4)
            Button("重新分配课程配色") { store.reassignColors() }
        } header: {
            Text("显示")
        } footer: {
            Text("课程块里教室显示在最上面，放不下的文字会省略，点开课程可查看完整信息。单门课的颜色可在课程编辑页用调色盘自选。")
        }
    }

    private static let previewCourse = Course(name: "高等数学A2", location: "教三南403", weekday: 1,
                                              startSection: 1, endSection: 2, weeks: [1], colorIndex: 0)

    private func previewBlock(active: Bool) -> some View {
        VStack(spacing: 4) {
            CourseBlockView(
                block: CourseBlock(id: active ? "p1" : "p2", course: Self.previewCourse, start: 1, end: 2,
                                   isCurrentWeek: active, all: [Self.previewCourse]),
                fontSize: CGFloat(store.settings.courseFontSize),
                otherWeekOpacity: store.settings.otherWeekOpacity)
                .frame(width: 52, height: 2 * GridMetrics.rowHeight - GridMetrics.blockGap)
            Text(active ? "本周" : "非本周").font(.caption2).foregroundStyle(.secondary)
        }
    }

    // MARK: - 提醒

    private var reminderSection: some View {
        Section {
            Toggle("上课前锁屏提醒", isOn: Binding(
                get: { store.settings.remindersEnabled },
                set: { newValue in
                    if newValue {
                        Task {
                            if await ReminderScheduler.requestAuthorization() {
                                store.settings.remindersEnabled = true
                            } else {
                                message = "请在系统「设置」→「通知」中允许本 App 发送通知。"
                            }
                        }
                    } else {
                        store.settings.remindersEnabled = false
                    }
                }
            ))
            if store.settings.remindersEnabled {
                Stepper("提前 \(store.settings.reminderMinutesBefore) 分钟", value: $store.settings.reminderMinutesBefore, in: 5...60, step: 5)
                Button {
                    Task {
                        if await ReminderScheduler.sendTest(store: store) {
                            message = "5 秒后会收到一条测试通知，现在可以锁屏查看效果。"
                        } else {
                            message = "通知权限未开启，请在系统「设置」→「通知」中允许本 App 发送通知。"
                        }
                    }
                } label: {
                    Label("发送测试通知（5 秒后）", systemImage: "bell.badge")
                }
            }
            Toggle("作息切换当天提醒", isOn: Binding(
                get: { store.settings.seasonSwitchNotice },
                set: { newValue in
                    store.settings.seasonSwitchNotice = newValue
                    if newValue { Task { _ = await ReminderScheduler.requestAuthorization(); store.refreshReminders() } }
                }
            ))
        } header: {
            Text("通知")
        } footer: {
            Text("每节课开始前推送通知，显示在锁屏和通知中心（课程名、时间、教室）。提醒时间按冬令/夏令作息自动计算，App 会自动排好未来两周的提醒，并在后台续排。\n如锁屏看不到，请到系统「设置」→「通知」→「西农课表」打开「锁定屏幕」显示。")
        }
    }

    // MARK: - 数据

    private var dataSection: some View {
        Section {
            Button { showImport = true } label: { Label("从教务系统导入", systemImage: "square.and.arrow.down") }
            Button { importFromClipboard() } label: { Label("从剪贴板导入（JSON）", systemImage: "doc.on.clipboard") }
            Button {
                UIPasteboard.general.string = store.exportJSON()
                message = "已复制 \(store.courses.count) 条课程到剪贴板，可在另一台设备用「从剪贴板导入」恢复。"
            } label: { Label("导出课表到剪贴板", systemImage: "square.and.arrow.up") }
            Button(role: .destructive) { confirmClear = true } label: { Label("清空课表", systemImage: "trash") }
        } header: {
            Text("数据")
        } footer: {
            Text("共 \(store.courses.count) 条上课安排。课表只保存在本机。")
        }
    }

    private func importFromClipboard() {
        guard let text = UIPasteboard.general.string, !text.isEmpty else {
            message = "剪贴板是空的。"
            return
        }
        if let data = text.data(using: .utf8), let list = try? JSONDecoder().decode([Course].self, from: data), !list.isEmpty {
            pasteCandidates = [ImportCandidate(source: "本 App 导出的课表", courses: list)]
        } else {
            let list = CourseImportParser.parseJSONText(text)
            pasteCandidates = list.isEmpty ? [] : [ImportCandidate(source: "剪贴板 JSON", courses: list)]
        }
        if pasteCandidates.isEmpty {
            message = "没有在剪贴板内容中识别到课程。"
        } else {
            showPastePreview = true
        }
    }
}

struct MonthDayPicker: View {
    let title: String
    @Binding var month: Int
    @Binding var day: Int

    var body: some View {
        HStack {
            Text(title)
            Spacer()
            Picker("月", selection: $month) {
                ForEach(1...12, id: \.self) { Text("\($0)月").tag($0) }
            }
            .labelsHidden()
            .pickerStyle(.menu)
            Picker("日", selection: $day) {
                ForEach(1...31, id: \.self) { Text("\($0)日").tag($0) }
            }
            .labelsHidden()
            .pickerStyle(.menu)
        }
    }
}

struct TimetableView: View {
    @EnvironmentObject private var store: ScheduleStore

    var body: some View {
        let current = store.season(on: Date())
        List {
            Section {
                HStack {
                    Text("节次").frame(width: 50, alignment: .leading)
                    Spacer()
                    header(.winter, current: current)
                    Spacer()
                    header(.summer, current: current)
                }
                .font(.subheadline.weight(.semibold))
                ForEach(1...NWAFUTimetable.sectionCount, id: \.self) { i in
                    HStack {
                        Text("第\(i)节").frame(width: 50, alignment: .leading)
                        Spacer()
                        cell(NWAFUTimetable.section(i, season: .winter), highlight: current == .winter)
                        Spacer()
                        cell(NWAFUTimetable.section(i, season: .summer), highlight: current == .summer)
                    }
                    .font(.system(.subheadline, design: .monospaced))
                }
            } footer: {
                Text("冬令：午休 11:50-13:50；夏令：午休 11:50-14:20。上午 1-4 节两套作息相同。")
            }
        }
        .navigationTitle("作息时间表")
    }

    private func header(_ s: Season, current: Season) -> some View {
        Label(s.title, systemImage: s.symbol)
            .foregroundStyle(s == current ? Color.accentColor : Color.primary)
            .frame(width: 120)
    }

    private func cell(_ t: SectionTime?, highlight: Bool) -> some View {
        Text(t?.rangeText ?? "-")
            .foregroundStyle(highlight ? Color.primary : Color.secondary)
            .frame(width: 120)
    }
}
