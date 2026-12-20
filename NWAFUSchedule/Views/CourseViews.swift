import SwiftUI

struct CourseDetailView: View {
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss
    let courseIDs: [UUID]

    var body: some View {
        let list = courseIDs.compactMap { store.course(id: $0) }
        NavigationStack {
            List {
                if list.isEmpty {
                    Text("课程已删除").foregroundStyle(.secondary)
                }
                ForEach(list) { c in
                    Section {
                        if !c.teacher.isEmpty { LabeledContent("教师", value: c.teacher) }
                        if !c.location.isEmpty { LabeledContent("地点", value: c.location) }
                        LabeledContent("时间", value: "\(c.weekdayText) \(c.sectionText)")
                        LabeledContent("冬令作息", value: store.timeRangeText(c, season: .winter))
                        LabeledContent("夏令作息", value: store.timeRangeText(c, season: .summer))
                        LabeledContent("周次", value: c.weeksText)
                        if let orig = c.originalTimeText {
                            LabeledContent("已调课", value: "原定 \(orig)")
                            Button("撤销调课，恢复原时间") {
                                withAnimation { store.undoAdjustment(c) }
                                if list.count <= 1 { dismiss() }
                            }
                        }
                        NavigationLink("编辑") { CourseEditView(course: c, isNew: false) }
                        Button("删除", role: .destructive) {
                            store.delete(c)
                            if list.count <= 1 { dismiss() }
                        }
                    } header: {
                        HStack(spacing: 6) {
                            Circle().fill(c.color).frame(width: 10, height: 10)
                            Text(c.name).font(.headline).foregroundStyle(.primary)
                        }
                    }
                }
                if list.count > 1 {
                    Text("这些课程时间有重叠（可能是不同周次或冲突课程）。")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                Text("提示：在课表上长按课程块，可拖动到空白时间（老师临时调课时使用）。")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            .navigationTitle(list.count > 1 ? "\(list.count) 门课程" : "课程详情")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } }
            }
        }
    }
}

struct CourseEditView: View {
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss
    @State private var draft: Course
    let isNew: Bool

    init(course: Course, isNew: Bool) {
        _draft = State(initialValue: course)
        self.isNew = isNew
    }

    var body: some View {
        let maxS = NWAFUTimetable.sectionCount
        Form {
            Section("课程信息") {
                TextField("课程名称", text: $draft.name)
                TextField("教师", text: $draft.teacher)
                TextField("上课地点", text: $draft.location)
            }
            Section {
                Picker("星期", selection: $draft.weekday) {
                    ForEach(1...7, id: \.self) { Text(Weekday.name($0)).tag($0) }
                }
                Stepper("开始：第 \(draft.startSection) 节", value: $draft.startSection, in: 1...maxS)
                Stepper("结束：第 \(draft.endSection) 节", value: $draft.endSection, in: 1...maxS)
            } header: {
                Text("上课时间")
            } footer: {
                Text("冬令 \(store.timeRangeText(draft, season: .winter))　夏令 \(store.timeRangeText(draft, season: .summer))")
            }
            Section {
                WeekSelector(weeks: $draft.weeks, total: max(store.settings.totalWeeks, draft.weeks.max() ?? 0))
            } header: {
                Text("上课周次：\(draft.weeksText)")
            }
            Section {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 7), spacing: 12) {
                    ForEach(CoursePalette.colors.indices, id: \.self) { i in
                        Circle()
                            .fill(CoursePalette.color(i))
                            .frame(width: 32, height: 32)
                            .overlay {
                                if draft.customColorHex == nil && draft.colorIndex % CoursePalette.colors.count == i {
                                    Image(systemName: "checkmark").font(.caption.bold()).foregroundStyle(.white)
                                }
                            }
                            .onTapGesture {
                                draft.colorIndex = i
                                draft.customColorHex = nil
                            }
                    }
                }
                .padding(.vertical, 4)
                ColorPicker(selection: Binding(
                    get: { draft.color },
                    set: { draft.customColorHex = $0.hexString }
                ), supportsOpacity: false) {
                    HStack {
                        Text("调色盘自选颜色")
                        if draft.customColorHex != nil {
                            Image(systemName: "checkmark.circle.fill").foregroundStyle(draft.color)
                        }
                    }
                }
            } header: {
                Text("颜色")
            } footer: {
                Text("保存后，同名课程会使用同一个颜色。")
            }
        }
        .onChange(of: draft.startSection) { v in
            if draft.endSection < v { draft.endSection = v }
        }
        .onChange(of: draft.endSection) { v in
            if draft.startSection > v { draft.startSection = v }
        }
        .navigationTitle(isNew ? "添加课程" : "编辑课程")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if isNew {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
            }
            ToolbarItem(placement: .confirmationAction) {
                Button("保存") {
                    draft.name = draft.name.trimmingCharacters(in: .whitespaces)
                    store.upsert(draft)
                    store.applyColor(from: draft)
                    dismiss()
                }
                .disabled(draft.name.trimmingCharacters(in: .whitespaces).isEmpty || draft.weeks.isEmpty)
            }
        }
    }
}

struct WeekSelector: View {
    @Binding var weeks: [Int]
    let total: Int

    var body: some View {
        VStack(spacing: 10) {
            HStack {
                quick("全部") { weeks = Array(1...max(1, total)) }
                quick("单周") { weeks = stride(from: 1, through: total, by: 2).map { $0 } }
                quick("双周") { weeks = stride(from: 2, through: total, by: 2).map { $0 } }
                quick("清空") { weeks = [] }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 6), spacing: 6) {
                ForEach(1...max(1, total), id: \.self) { w in
                    let on = weeks.contains(w)
                    Text("\(w)")
                        .font(.callout)
                        .frame(maxWidth: .infinity, minHeight: 32)
                        .background(RoundedRectangle(cornerRadius: 6).fill(on ? Color.accentColor : Color.secondary.opacity(0.12)))
                        .foregroundStyle(on ? Color.white : Color.primary)
                        .onTapGesture {
                            if on { weeks.removeAll { $0 == w } } else { weeks = (weeks + [w]).sorted() }
                        }
                }
            }
        }
        .padding(.vertical, 4)
    }

    private func quick(_ title: String, action: @escaping () -> Void) -> some View {
        Button(title, action: action)
            .buttonStyle(.bordered)
            .font(.caption)
            .frame(maxWidth: .infinity)
    }
}
