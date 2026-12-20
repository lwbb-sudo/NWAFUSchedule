import SwiftUI

enum GridMetrics {
    static let timeColumnWidth: CGFloat = 40
    static let rowHeight: CGFloat = 64
}

struct DetailPayload: Identifiable {
    let id = UUID()
    let courses: [Course]
}

struct ScheduleView: View {
    @EnvironmentObject private var store: ScheduleStore
    @State private var week = 1
    @State private var didInit = false
    @State private var showImport = false
    @State private var editorCourse: Course?
    @State private var detail: DetailPayload?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                WeekdayHeader(week: week)
                Divider()
                ScrollView {
                    ScheduleGrid(week: week) { list in detail = DetailPayload(courses: list) }
                        .padding(.bottom, 24)
                }
                .overlay {
                    if store.courses.isEmpty {
                        EmptyScheduleView(onImport: { showImport = true }, onAdd: { editorCourse = blankCourse() })
                    }
                }
            }
            .contentShape(Rectangle())
            .simultaneousGesture(
                DragGesture(minimumDistance: 40).onEnded { v in
                    guard abs(v.translation.width) > abs(v.translation.height) * 1.5 else { return }
                    withAnimation(.easeInOut(duration: 0.2)) { changeWeek(v.translation.width < 0 ? 1 : -1) }
                }
            )
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button { changeWeek(-1) } label: { Image(systemName: "chevron.left") }
                        .disabled(week <= 1)
                }
                ToolbarItem(placement: .principal) { title }
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Button { changeWeek(1) } label: { Image(systemName: "chevron.right") }
                        .disabled(week >= store.settings.totalWeeks)
                    Menu {
                        Button { showImport = true } label: { Label("从教务导入", systemImage: "square.and.arrow.down") }
                        Button { editorCourse = blankCourse() } label: { Label("手动添加课程", systemImage: "plus") }
                        Button { week = store.clampedCurrentWeek } label: { Label("回到本周", systemImage: "arrow.uturn.backward") }
                    } label: {
                        Image(systemName: "plus.circle")
                    }
                }
            }
            .onAppear {
                if !didInit {
                    week = store.clampedCurrentWeek
                    didInit = true
                }
            }
            .sheet(isPresented: $showImport) {
                JWImportView()
            }
            .sheet(item: $detail) { p in
                CourseDetailView(courseIDs: p.courses.map(\.id))
            }
            .sheet(item: $editorCourse) { c in
                NavigationStack { CourseEditView(course: c, isNew: !store.contains(c)) }
            }
        }
    }

    private var title: some View {
        let isCurrent = week == store.currentWeek
        return Menu {
            Picker("选择周次", selection: $week) {
                ForEach(1...max(1, store.settings.totalWeeks), id: \.self) { w in
                    Text(w == store.currentWeek ? "第\(w)周（本周）" : "第\(w)周").tag(w)
                }
            }
        } label: {
            VStack(spacing: 0) {
                Text("第\(week)周").font(.headline).foregroundStyle(.primary)
                Text("\(isCurrent ? "本周" : "非本周") · \(store.season(forWeek: week).title)")
                    .font(.caption2)
                    .foregroundStyle(isCurrent ? Color.accentColor : .secondary)
            }
        }
    }

    private func changeWeek(_ delta: Int) {
        week = min(max(1, week + delta), max(1, store.settings.totalWeeks))
    }

    private func blankCourse() -> Course {
        Course(name: "", weekday: 1, startSection: 1, endSection: 2,
               weeks: Array(1...max(1, store.settings.totalWeeks)), colorIndex: store.courses.count)
    }
}

struct WeekdayHeader: View {
    @EnvironmentObject private var store: ScheduleStore
    let week: Int

    var body: some View {
        let days = store.visibleWeekdays
        let cal = store.calendar
        let monday = store.date(week: week, weekday: 1)
        HStack(spacing: 0) {
            Text("\(cal.component(.month, from: monday))\n月")
                .font(.caption2)
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
                .frame(width: GridMetrics.timeColumnWidth)
            ForEach(days, id: \.self) { d in
                let date = store.date(week: week, weekday: d)
                let isToday = cal.isDateInToday(date)
                VStack(spacing: 2) {
                    Text(Weekday.name(d)).font(.caption.weight(.semibold))
                    Text("\(cal.component(.month, from: date))/\(cal.component(.day, from: date))")
                        .font(.caption2)
                }
                .foregroundStyle(isToday ? Color.white : Color.primary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 6).fill(isToday ? Color.accentColor : Color.clear))
                .padding(.horizontal, 1)
            }
        }
        .padding(.vertical, 4)
    }
}

struct ScheduleGrid: View {
    @EnvironmentObject private var store: ScheduleStore
    let week: Int
    let onSelect: ([Course]) -> Void

    var body: some View {
        let days = store.visibleWeekdays
        let times = store.sectionTimes(forWeek: week)
        let blocks = store.blocks(forWeek: week).filter { days.contains($0.course.weekday) }
        let rowH = GridMetrics.rowHeight
        let timeW = GridMetrics.timeColumnWidth
        let count = NWAFUTimetable.sectionCount

        GeometryReader { geo in
            let colW = (geo.size.width - timeW) / CGFloat(days.count)
            ZStack(alignment: .topLeading) {
                ForEach(0..<count, id: \.self) { i in
                    Rectangle()
                        .fill(i % 2 == 0 ? Color.clear : Color.secondary.opacity(0.06))
                        .frame(width: geo.size.width, height: rowH)
                        .offset(y: CGFloat(i) * rowH)
                }
                // 午休、晚饭分隔线
                ForEach([4, 8], id: \.self) { i in
                    Rectangle()
                        .fill(Color.secondary.opacity(0.3))
                        .frame(width: geo.size.width, height: 1)
                        .offset(y: CGFloat(i) * rowH)
                }
                ForEach(times, id: \.index) { s in
                    VStack(spacing: 1) {
                        Text("\(s.index)").font(.system(size: 13, weight: .semibold))
                        Text(s.startText).font(.system(size: 9))
                        Text(s.endText).font(.system(size: 9))
                    }
                    .foregroundStyle(.secondary)
                    .frame(width: timeW, height: rowH)
                    .offset(y: CGFloat(s.index - 1) * rowH)
                }
                ForEach(blocks) { b in
                    if let col = days.firstIndex(of: b.course.weekday) {
                        CourseBlockView(block: b)
                            .frame(width: colW - 3, height: CGFloat(b.end - b.start + 1) * rowH - 3)
                            .offset(x: timeW + CGFloat(col) * colW + 1.5, y: CGFloat(b.start - 1) * rowH + 1.5)
                            .onTapGesture { onSelect(b.all) }
                    }
                }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
        }
        .frame(height: rowH * CGFloat(count))
    }
}

struct CourseBlockView: View {
    let block: CourseBlock

    var body: some View {
        let c = block.course
        let active = block.isCurrentWeek
        VStack(alignment: .leading, spacing: 2) {
            Text(c.name)
                .font(.system(size: 11, weight: .semibold))
                .lineLimit(4)
            if !c.location.isEmpty {
                Text("@\(c.location)")
                    .font(.system(size: 10))
                    .lineLimit(3)
            }
            if !active {
                Text("[非本周]").font(.system(size: 9))
            }
            Spacer(minLength: 0)
        }
        .foregroundStyle(active ? Color.white : Color.secondary)
        .padding(4)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(
            RoundedRectangle(cornerRadius: 6)
                .fill(active ? c.color : Color.secondary.opacity(0.12))
        )
        .overlay(alignment: .bottomTrailing) {
            if block.all.count > 1 {
                Text("+\(block.all.count - 1)")
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 4)
                    .background(Capsule().fill(Color.red))
                    .padding(3)
            }
        }
        .contentShape(Rectangle())
    }
}

struct EmptyScheduleView: View {
    let onImport: () -> Void
    let onAdd: () -> Void

    var body: some View {
        VStack(spacing: 14) {
            Image(systemName: "calendar.badge.plus")
                .font(.system(size: 44))
                .foregroundStyle(.secondary)
            Text("还没有课程").font(.headline)
            Text("登录西农教务系统一键导入，\n或手动添加课程").font(.subheadline)
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            Button(action: onImport) {
                Label("从教务导入", systemImage: "square.and.arrow.down")
                    .frame(maxWidth: 220)
            }
            .buttonStyle(.borderedProminent)
            Button("手动添加", action: onAdd)
        }
        .padding(24)
        .background(RoundedRectangle(cornerRadius: 16).fill(.regularMaterial))
    }
}
