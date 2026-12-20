import SwiftUI

enum GridMetrics {
    static let timeColumnWidth: CGFloat = 34
    static let rowHeight: CGFloat = 66
    static let blockGap: CGFloat = 4
}

struct DetailPayload: Identifiable {
    let id = UUID()
    let courses: [Course]
}

/// 主界面：大日期标题 + 周次胶囊按钮 + 课表网格 + 底部悬浮胶囊栏（添加 / 今日 / 设置）
struct ScheduleView: View {
    @EnvironmentObject private var store: ScheduleStore
    @State private var week = 1
    @State private var didInit = false
    @State private var now = Date()
    @State private var showImport = false
    @State private var showToday = false
    @State private var showSettings = false
    @State private var editorCourse: Course?
    @State private var detail: DetailPayload?
    @State private var isDraggingCourse = false

    var body: some View {
        VStack(spacing: 0) {
            topBar
            WeekdayHeader(week: week)
                .padding(.top, 6)
            ScrollView(showsIndicators: false) {
                ScheduleGrid(week: week, isDraggingCourse: $isDraggingCourse) { list in detail = DetailPayload(courses: list) }
                    .padding(.top, 4)
                    .padding(.bottom, 90) // 给底部悬浮栏留空间
            }
            .scrollDisabled(isDraggingCourse)
            .overlay {
                if store.courses.isEmpty {
                    EmptyScheduleView(onImport: { showImport = true }, onAdd: { editorCourse = blankCourse() })
                        .padding(.bottom, 60)
                }
            }
        }
        .padding(.horizontal, 8)
        .background(Color(.systemBackground).ignoresSafeArea())
        .overlay(alignment: .bottom) { floatingBar.padding(.bottom, 8) }
        .contentShape(Rectangle())
        .simultaneousGesture(
            DragGesture(minimumDistance: 40).onEnded { v in
                guard !isDraggingCourse else { return } // 拖动课程时不切换周次
                guard abs(v.translation.width) > abs(v.translation.height) * 1.5 else { return }
                withAnimation(.easeInOut(duration: 0.2)) { changeWeek(v.translation.width < 0 ? 1 : -1) }
            }
        )
        .onAppear {
            now = Date()
            if !didInit {
                week = store.clampedCurrentWeek
                didInit = true
                if ProcessInfo.processInfo.arguments.contains("-openImport") { showImport = true }
                if ProcessInfo.processInfo.arguments.contains("-openSettings") { showSettings = true }
            }
        }
        .sheet(isPresented: $showImport) { JWImportView() }
        .sheet(isPresented: $showToday) { TodayView() }
        .sheet(isPresented: $showSettings) { SettingsView() }
        .sheet(item: $detail) { p in
            CourseDetailView(courseIDs: p.courses.map(\.id))
        }
        .sheet(item: $editorCourse) { c in
            NavigationStack { CourseEditView(course: c, isNew: !store.contains(c)) }
        }
    }

    // MARK: - 顶部

    private var topBar: some View {
        let cal = store.calendar
        return HStack(alignment: .center) {
            Text("\(cal.component(.month, from: now))月\(cal.component(.day, from: now))日")
                .font(.system(size: 26, weight: .bold))
                .padding(.leading, 6)
            Spacer()
            Button {
                withAnimation { week = store.clampedCurrentWeek }
            } label: {
                Text("回到今天")
                    .font(.system(size: 14, weight: .medium))
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(Capsule().fill(Color(.secondarySystemFill)))
            }
            .foregroundStyle(.primary)

            Menu {
                Picker("选择周次", selection: $week) {
                    ForEach(1...max(1, store.settings.totalWeeks), id: \.self) { w in
                        Text(w == store.currentWeek ? "第\(String(format: "%02d", w))周（本周）" : "第\(String(format: "%02d", w))周").tag(w)
                    }
                }
            } label: {
                HStack(spacing: 4) {
                    Text("第\(String(format: "%02d", week))周")
                    Image(systemName: "chevron.down").font(.system(size: 11, weight: .semibold))
                }
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(week == store.currentWeek ? Color.primary : Color.orange)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(Capsule().fill(Color(.secondarySystemFill)))
            }
        }
        .padding(.top, 4)
    }

    // MARK: - 底部悬浮栏

    private var floatingBar: some View {
        HStack(spacing: 0) {
            Menu {
                Button { showImport = true } label: { Label("从教务导入", systemImage: "square.and.arrow.down") }
                Button { editorCourse = blankCourse() } label: { Label("手动添加课程", systemImage: "plus") }
            } label: {
                barLabel("添加")
            }
            Button { showToday = true } label: { barLabel("今日") }
            Button { showSettings = true } label: { barLabel("设置") }
        }
        .foregroundStyle(.primary)
        .padding(.horizontal, 6)
        .background(.ultraThinMaterial, in: Capsule())
        .overlay(Capsule().stroke(Color.primary.opacity(0.06), lineWidth: 0.5))
        .shadow(color: .black.opacity(0.12), radius: 12, y: 4)
    }

    private func barLabel(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 15, weight: .medium))
            .padding(.horizontal, 16)
            .padding(.vertical, 11)
            .contentShape(Rectangle())
    }

    private func changeWeek(_ delta: Int) {
        week = min(max(1, week + delta), max(1, store.settings.totalWeeks))
    }

    private func blankCourse() -> Course {
        Course(name: "", weekday: 1, startSection: 1, endSection: 2,
               weeks: Array(1...max(1, store.settings.totalWeeks)), colorIndex: store.courses.count)
    }
}

// MARK: - 星期表头

struct WeekdayHeader: View {
    @EnvironmentObject private var store: ScheduleStore
    let week: Int
    private let chars = ["", "一", "二", "三", "四", "五", "六", "日"]

    var body: some View {
        let days = store.visibleWeekdays
        let cal = store.calendar
        HStack(spacing: 0) {
            Color.clear.frame(width: GridMetrics.timeColumnWidth, height: 1)
            ForEach(days, id: \.self) { d in
                let date = store.date(week: week, weekday: d)
                let isToday = cal.isDateInToday(date)
                VStack(spacing: 3) {
                    Text(chars[d])
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                    Text("\(cal.component(.day, from: date))")
                        .font(.system(size: 15, weight: isToday ? .bold : .medium))
                        .foregroundStyle(isToday ? Color.white : Color.primary)
                        .frame(maxWidth: .infinity)
                        .frame(height: 26)
                        .background(
                            RoundedRectangle(cornerRadius: 7)
                                .fill(isToday ? Color(red: 0.93, green: 0.33, blue: 0.24) : Color(.secondarySystemFill))
                        )
                        .padding(.horizontal, GridMetrics.blockGap / 2)
                }
                .frame(maxWidth: .infinity)
            }
        }
    }
}

// MARK: - 网格

/// 长按课程块可拖动到空闲时间（用于老师临时调课）
struct ScheduleGrid: View {
    @EnvironmentObject private var store: ScheduleStore
    let week: Int
    @Binding var isDraggingCourse: Bool
    let onSelect: ([Course]) -> Void

    @State private var dragID: String?
    @State private var dragOffset: CGSize = .zero
    @State private var lastTargetKey = ""
    @State private var pendingMove: PendingMove?
    @State private var conflictMessage: String?

    struct PendingMove: Identifiable {
        let id = UUID()
        let course: Course
        let weekday: Int
        let start: Int
    }

    struct DropTarget {
        let col: Int
        let weekday: Int
        let start: Int
        let end: Int
        let valid: Bool
    }

    let rowH = GridMetrics.rowHeight
    let timeW = GridMetrics.timeColumnWidth
    let gap = GridMetrics.blockGap
    let count = NWAFUTimetable.sectionCount

    var body: some View {
        let days = store.visibleWeekdays
        let times = store.sectionTimes(forWeek: week)
        let blocks = store.blocks(forWeek: week).filter { days.contains($0.course.weekday) }

        GeometryReader { geo in
            let colW = (geo.size.width - timeW) / CGFloat(days.count)
            ZStack(alignment: .topLeading) {
                ForEach(times, id: \.index) { s in
                    VStack(spacing: 2) {
                        Text("\(s.index)")
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(.secondary)
                        VStack(spacing: 0) {
                            Text(s.startText)
                            Text(s.endText)
                        }
                        .font(.system(size: 8))
                        .foregroundStyle(.tertiary)
                    }
                    .frame(width: timeW, height: rowH)
                    .offset(y: CGFloat(s.index - 1) * rowH)
                }

                // 拖动时显示目标位置（虚线框，红色表示有冲突）
                if let id = dragID, let b = blocks.first(where: { $0.id == id }),
                   let t = target(for: b, translation: dragOffset, days: days, colW: colW) {
                    let tint = t.valid ? b.course.color : Color.red
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(tint.opacity(0.15))
                        .overlay(
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .strokeBorder(tint, style: StrokeStyle(lineWidth: 2, dash: [6, 4]))
                        )
                        .frame(width: colW - gap, height: CGFloat(t.end - t.start + 1) * rowH - gap)
                        .offset(x: timeW + CGFloat(t.col) * colW + gap / 2,
                                y: CGFloat(t.start - 1) * rowH + gap / 2)
                }

                ForEach(blocks) { b in
                    if let col = days.firstIndex(of: b.course.weekday) {
                        let dragging = dragID == b.id
                        CourseBlockView(block: b,
                                        fontSize: CGFloat(store.settings.courseFontSize),
                                        otherWeekOpacity: store.settings.otherWeekOpacity)
                            .frame(width: colW - gap, height: CGFloat(b.end - b.start + 1) * rowH - gap)
                            .scaleEffect(dragging ? 1.06 : 1)
                            .shadow(color: .black.opacity(dragging ? 0.3 : 0), radius: 10, y: 5)
                            .offset(x: timeW + CGFloat(col) * colW + gap / 2,
                                    y: CGFloat(b.start - 1) * rowH + gap / 2)
                            .offset(dragging ? dragOffset : .zero)
                            .zIndex(dragging ? 10 : 0)
                            .onTapGesture { onSelect(b.all) }
                            .gesture(dragGesture(b, days: days, colW: colW),
                                     including: b.isCurrentWeek ? .all : .subviews)
                    }
                }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
        }
        .frame(height: rowH * CGFloat(count))
        .confirmationDialog(
            pendingMove.map { "将「\($0.course.name)」调到 \(Weekday.name($0.weekday)) 第\($0.start)-\($0.start + $0.course.endSection - $0.course.startSection)节" } ?? "",
            isPresented: Binding(get: { pendingMove != nil }, set: { if !$0 { pendingMove = nil } }),
            titleVisibility: .visible,
            presenting: pendingMove
        ) { m in
            if m.course.weeks.count > 1 {
                Button("仅第\(week)周（临时调课）") { commit(m, .thisWeek) }
                if m.course.weeks.contains(where: { $0 > week }) {
                    Button("第\(week)周及以后") { commit(m, .fromThisWeek) }
                }
                Button("所有周（永久调整）") { commit(m, .allWeeks) }
            } else {
                Button("调到这里") { commit(m, .thisWeek) }
            }
            Button("取消", role: .cancel) {}
        } message: { _ in
            Text("调课只修改本机课表，可在课程详情里「撤销调课」恢复原时间。")
        }
        .alert("无法调到这里", isPresented: Binding(get: { conflictMessage != nil }, set: { if !$0 { conflictMessage = nil } })) {
            Button("好", role: .cancel) {}
        } message: {
            Text(conflictMessage ?? "")
        }
    }

    // MARK: - 拖动

    private func dragGesture(_ b: CourseBlock, days: [Int], colW: CGFloat) -> some Gesture {
        LongPressGesture(minimumDuration: 0.35)
            .sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .local))
            .onChanged { value in
                guard case .second(true, let drag) = value else { return }
                if dragID != b.id {
                    dragID = b.id
                    isDraggingCourse = true
                    lastTargetKey = ""
                    Haptics.impact(.medium)
                }
                dragOffset = drag?.translation ?? .zero
                if let t = target(for: b, translation: dragOffset, days: days, colW: colW) {
                    let key = "\(t.col)-\(t.start)"
                    if key != lastTargetKey {
                        if !lastTargetKey.isEmpty { Haptics.selection() }
                        lastTargetKey = key
                    }
                }
            }
            .onEnded { value in
                guard case .second(true, let drag) = value else { endDrag(); return }
                let t = target(for: b, translation: drag?.translation ?? .zero, days: days, colW: colW)
                endDrag()
                guard let t, t.weekday != b.course.weekday || t.start != b.course.startSection else { return }
                if t.valid {
                    Haptics.impact(.light)
                    pendingMove = PendingMove(course: b.course, weekday: t.weekday, start: t.start)
                } else {
                    Haptics.error()
                    conflictMessage = "\(Weekday.name(t.weekday)) 第\(t.start)-\(t.end)节 本周已有课程，请拖到空白的位置。"
                }
            }
    }

    private func endDrag() {
        withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) {
            dragID = nil
            dragOffset = .zero
        }
        // 稍后再恢复滚动/切换周次，避免松手瞬间触发左右滑动换周
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { isDraggingCourse = false }
    }

    private func target(for b: CourseBlock, translation: CGSize, days: [Int], colW: CGFloat) -> DropTarget? {
        guard let col = days.firstIndex(of: b.course.weekday), colW > 0 else { return nil }
        let dur = max(0, min(b.course.endSection, count) - b.course.startSection)
        let newCol = min(max(0, col + Int((translation.width / colW).rounded())), days.count - 1)
        let newStart = min(max(1, b.start + Int((translation.height / rowH).rounded())), count - dur)
        let wd = days[newCol]
        let valid = store.isFree(weekday: wd, start: newStart, end: newStart + dur, week: week, excluding: b.course.id)
        return DropTarget(col: newCol, weekday: wd, start: newStart, end: newStart + dur, valid: valid)
    }

    private func commit(_ m: PendingMove, _ scope: ScheduleStore.MoveScope) {
        withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) {
            store.move(m.course, week: week, toWeekday: m.weekday, toStart: m.start, scope: scope)
        }
        Haptics.success()
    }
}

enum Haptics {
    static func impact(_ style: UIImpactFeedbackGenerator.FeedbackStyle) {
        UIImpactFeedbackGenerator(style: style).impactOccurred()
    }
    static func selection() { UISelectionFeedbackGenerator().selectionChanged() }
    static func success() { UINotificationFeedbackGenerator().notificationOccurred(.success) }
    static func error() { UINotificationFeedbackGenerator().notificationOccurred(.error) }
}

// MARK: - 课程块

/// 教室放最上面；字号固定，放不下的内容直接省略（点进详情查看）
struct CourseBlockView: View {
    let block: CourseBlock
    var fontSize: CGFloat = 13
    var otherWeekOpacity: Double = 0.35

    var body: some View {
        let c = block.course
        let active = block.isCurrentWeek
        let alpha = active ? 1.0 : otherWeekOpacity
        // 非本周且颜色较淡时，文字改用课程色，保证看得清
        let textColor: Color = alpha >= 0.6 ? .white : c.color
        VStack(spacing: 3) {
            if !c.location.isEmpty {
                Text(c.location)
                    .font(.system(size: fontSize, weight: .bold))
                    .lineLimit(3)
                    .layoutPriority(2)
            }
            Text(c.name)
                .font(.system(size: fontSize, weight: .medium))
                .layoutPriority(0)
            if !active {
                Text("非本周")
                    .font(.system(size: max(9, fontSize - 3), weight: .semibold))
                    .lineLimit(1)
                    .layoutPriority(1)
            }
        }
        .multilineTextAlignment(.center)
        .truncationMode(.tail)
        .foregroundStyle(textColor)
        .padding(.horizontal, 3)
        .padding(.vertical, 6)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(
            RoundedRectangle(cornerRadius: 9, style: .continuous)
                .fill(c.color.opacity(alpha))
        )
        .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
        .overlay(alignment: .topLeading) {
            if c.isAdjusted {
                Text("调")
                    .font(.system(size: 9, weight: .heavy))
                    .foregroundStyle(c.color)
                    .frame(width: 14, height: 14)
                    .background(Circle().fill(Color.white))
                    .offset(x: -3, y: -3)
            }
        }
        .overlay(alignment: .topTrailing) {
            if block.all.count > 1 {
                Text("\(block.all.count)")
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 14, height: 14)
                    .background(Circle().fill(Color.red))
                    .offset(x: 3, y: -3)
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
