import Foundation
import SwiftUI

struct CourseBlock: Identifiable {
    let id: String
    let course: Course
    let start: Int
    let end: Int
    let isCurrentWeek: Bool
    var all: [Course]
}

struct Occurrence: Identifiable {
    var id: String { "\(course.id.uuidString)-\(start.timeIntervalSince1970)" }
    let course: Course
    let start: Date
    let end: Date
    let season: Season
}

@MainActor
final class ScheduleStore: ObservableObject {
    @Published var courses: [Course] = [] {
        didSet { if !isLoading { persist() } }
    }
    @Published var settings = AppSettings() {
        didSet { if !isLoading && settings != oldValue { persist() } }
    }

    let calendar = Calendar.nwafu
    private var isLoading = false
    private var reminderTask: Task<Void, Never>?

    private struct Snapshot: Codable {
        var courses: [Course]
        var settings: AppSettings
    }

    private var fileURL: URL {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        return dir.appendingPathComponent("schedule.json")
    }

    init() {
        if ProcessInfo.processInfo.arguments.contains("-demoData") {
            loadDemo()
        } else {
            load()
        }
    }

    /// 演示数据（仅用于截图预览，不写入磁盘）
    private func loadDemo() {
        isLoading = true
        defer { isLoading = false }
        var s = AppSettings()
        s.totalWeeks = 18
        let monday = calendar.mondayOfWeek(Date())
        s.semesterStart = calendar.date(byAdding: .day, value: -15 * 7, to: monday) ?? monday // 本周为第16周
        settings = s
        let all = Array(1...18)
        let odd = stride(from: 1, through: 17, by: 2).map { $0 }
        let demo: [(String, String, String, Int, Int, Int, [Int])] = [
            ("高等数学A2", "教三南403", "张老师", 1, 1, 2, all),
            ("大学英语2", "教一416", "李老师", 1, 3, 4, all),
            ("大学物理B1", "教三南202", "王老师", 3, 1, 2, all),
            ("高等数学A2", "教三南403", "张老师", 3, 3, 4, all),
            ("高等数学A2", "教三南403", "张老师", 5, 1, 2, all),
            ("大学物理B1", "教三南202", "王老师", 5, 3, 4, all),
            ("思想道德与法治", "教一501", "赵老师", 2, 5, 6, all),
            ("C语言程序设计", "教二615", "陈老师", 4, 5, 6, all),
            ("形势与政策", "教二207", "周老师", 3, 5, 6, odd),
            ("线性代数", "教一102", "孙老师", 5, 5, 6, all),
            ("C语言程序设计", "教二615", "陈老师", 2, 7, 8, all),
            ("中国近现代史纲要", "教一501", "吴老师", 3, 7, 8, all),
            ("线性代数", "教一102", "孙老师", 4, 7, 8, all),
            ("体育2", "北区体育场", "郑老师", 1, 9, 10, all),
            ("大学生心理健康", "教三北101", "冯老师", 4, 9, 10, Array(1...8)),
            ("农业概论", "教三南304", "钱老师", 7, 1, 3, Array(1...8)),
        ]
        var colorMap: [String: Int] = [:]
        courses = demo.map { d -> Course in
            if colorMap[d.0] == nil { colorMap[d.0] = colorMap.count }
            return Course(name: d.0, teacher: d.2, location: d.1, weekday: d.3,
                          startSection: d.4, endSection: d.5, weeks: d.6, colorIndex: colorMap[d.0] ?? 0)
        }
        // 演示一次临时调课：本周周五 5-6 节的线性代数调到周六 3-4 节
        if let la = courses.first(where: { $0.name == "线性代数" && $0.weekday == 5 }) {
            move(la, week: 16, toWeekday: 6, toStart: 3, scope: .thisWeek)
        }
    }

    // MARK: - 持久化

    private func load() {
        isLoading = true
        defer { isLoading = false }
        guard let data = try? Data(contentsOf: fileURL),
              let snap = try? JSONDecoder().decode(Snapshot.self, from: data) else { return }
        courses = snap.courses
        settings = snap.settings
    }

    private func persist() {
        if ProcessInfo.processInfo.arguments.contains("-demoData") { return }
        let snap = Snapshot(courses: courses, settings: settings)
        if let data = try? JSONEncoder().encode(snap) {
            try? data.write(to: fileURL, options: .atomic)
        }
        refreshReminders()
    }

    func refreshReminders() {
        reminderTask?.cancel()
        reminderTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 600_000_000)
            guard let self, !Task.isCancelled else { return }
            await ReminderScheduler.reschedule(store: self)
        }
    }

    // MARK: - 周次与作息

    /// 指定日期是第几周（开学前为 0 或负数）
    func week(of date: Date) -> Int {
        let start = calendar.mondayOfWeek(settings.semesterStart)
        let days = calendar.dateComponents([.day], from: start, to: calendar.startOfDay(for: date)).day ?? 0
        return Int(floor(Double(days) / 7.0)) + 1
    }

    var currentWeek: Int { week(of: Date()) }

    var clampedCurrentWeek: Int { min(max(currentWeek, 1), settings.totalWeeks) }

    func date(week: Int, weekday: Int) -> Date {
        let start = calendar.mondayOfWeek(settings.semesterStart)
        return calendar.date(byAdding: .day, value: (week - 1) * 7 + weekday - 1, to: start) ?? start
    }

    func season(on date: Date) -> Season {
        SeasonResolver.season(on: date, settings: settings, calendar: calendar)
    }

    /// 一周内若跨越切换日（如 9/30→10/1），以今天（本周）或该周周一为准显示左侧时间列
    func season(forWeek week: Int) -> Season {
        if week == currentWeek { return season(on: Date()) }
        return season(on: date(week: week, weekday: 1))
    }

    func sectionTimes(forWeek week: Int) -> [SectionTime] {
        NWAFUTimetable.sections(for: season(forWeek: week))
    }

    func timeRangeText(_ c: Course, season: Season) -> String {
        guard let s = NWAFUTimetable.section(c.startSection, season: season),
              let e = NWAFUTimetable.section(min(c.endSection, NWAFUTimetable.sectionCount), season: season) else { return "-" }
        return "\(s.startText)-\(e.endText)"
    }

    var nextSeasonSwitch: (date: Date, season: Season)? {
        SeasonResolver.nextSwitch(after: Date(), settings: settings, calendar: calendar)
    }

    var visibleWeekdays: [Int] { settings.showWeekend ? Array(1...7) : Array(1...5) }

    // MARK: - 查询

    func course(id: UUID) -> Course? { courses.first { $0.id == id } }

    func contains(_ c: Course) -> Bool { courses.contains { $0.id == c.id } }

    func blocks(forWeek week: Int) -> [CourseBlock] {
        let maxS = NWAFUTimetable.sectionCount
        var result: [CourseBlock] = []
        for day in 1...7 {
            let dayCourses = courses.filter { $0.weekday == day }
            let active = dayCourses
                .filter { $0.weeks.contains(week) }
                .sorted { ($0.startSection, -$0.endSection) < ($1.startSection, -$1.endSection) }
            var placed: [CourseBlock] = []
            func clamp(_ c: Course) -> (Int, Int) {
                let s = max(1, min(maxS, c.startSection))
                return (s, max(s, min(maxS, c.endSection)))
            }
            for c in active {
                let (s, e) = clamp(c)
                if let i = placed.firstIndex(where: { $0.start <= e && s <= $0.end }) {
                    placed[i].all.append(c)
                } else {
                    placed.append(CourseBlock(id: c.id.uuidString, course: c, start: s, end: e, isCurrentWeek: true, all: [c]))
                }
            }
            if settings.showOtherWeekCourses {
                for c in dayCourses where !c.weeks.contains(week) {
                    let (s, e) = clamp(c)
                    if !placed.contains(where: { $0.start <= e && s <= $0.end }) {
                        placed.append(CourseBlock(id: c.id.uuidString, course: c, start: s, end: e, isCurrentWeek: false, all: [c]))
                    }
                }
            }
            result += placed
        }
        return result
    }

    /// 从某天开始 N 天内的具体上课时间（已按当天的冬/夏令作息换算）
    func occurrences(from date: Date, days: Int) -> [Occurrence] {
        var result: [Occurrence] = []
        let base = calendar.startOfDay(for: date)
        for offset in 0..<days {
            guard let day = calendar.date(byAdding: .day, value: offset, to: base) else { continue }
            let w = week(of: day)
            let wd = calendar.isoWeekday(day)
            let s = season(on: day)
            for c in courses where c.weekday == wd && c.weeks.contains(w) {
                guard let st = NWAFUTimetable.section(c.startSection, season: s),
                      let en = NWAFUTimetable.section(min(c.endSection, NWAFUTimetable.sectionCount), season: s) else { continue }
                result.append(Occurrence(
                    course: c,
                    start: day.addingTimeInterval(TimeInterval(st.start * 60)),
                    end: day.addingTimeInterval(TimeInterval(en.end * 60)),
                    season: s))
            }
        }
        return result.sorted { $0.start < $1.start }
    }

    // MARK: - 修改

    func upsert(_ c: Course) {
        if let i = courses.firstIndex(where: { $0.id == c.id }) {
            courses[i] = c
        } else {
            courses.append(c)
        }
    }

    func delete(_ c: Course) { courses.removeAll { $0.id == c.id } }

    // MARK: - 调课

    enum MoveScope { case thisWeek, fromThisWeek, allWeeks }

    /// 某周某天某几节是否空闲
    func isFree(weekday: Int, start: Int, end: Int, week: Int, excluding id: UUID) -> Bool {
        !courses.contains {
            $0.id != id && $0.weekday == weekday && $0.weeks.contains(week)
                && $0.startSection <= end && start <= $0.endSection
        }
    }

    /// 把课程挪到新的时间。thisWeek / fromThisWeek 会把对应周次拆分成一门「已调课」的课程
    func move(_ c: Course, week: Int, toWeekday wd: Int, toStart start: Int, scope: MoveScope) {
        guard let idx = courses.firstIndex(where: { $0.id == c.id }) else { return }
        var list = courses
        let source = list[idx]
        let dur = source.endSection - source.startSection

        func place(_ x: inout Course) {
            if x.originalWeekday == nil && scope != .allWeeks {
                x.originalWeekday = x.weekday
                x.originalStart = x.startSection
                x.originalEnd = x.endSection
            }
            x.weekday = wd
            x.startSection = start
            x.endSection = start + dur
            // 挪回原位置 = 取消调课标记
            if x.originalWeekday == x.weekday && x.originalStart == x.startSection {
                x.originalWeekday = nil
                x.originalStart = nil
                x.originalEnd = nil
            }
        }

        let moved: [Int]
        switch scope {
        case .allWeeks: moved = source.weeks
        case .thisWeek: moved = source.weeks.contains(week) ? [week] : []
        case .fromThisWeek: moved = source.weeks.filter { $0 >= week }
        }
        guard !moved.isEmpty else { return }
        let remaining = source.weeks.filter { !moved.contains($0) }

        if remaining.isEmpty {
            var x = source
            place(&x)
            list[idx] = x
        } else {
            list[idx].weeks = remaining
            var copy = source
            copy.id = UUID()
            copy.weeks = moved
            if copy.adjustedFromID == nil && !copy.isAdjusted { copy.adjustedFromID = source.id }
            place(&copy)
            list.append(copy)
        }
        courses = consolidate(list)
    }

    /// 撤销调课，回到原来的时间
    func undoAdjustment(_ c: Course) {
        guard let w = c.originalWeekday, let s = c.originalStart else { return }
        move(c, week: 0, toWeekday: w, toStart: s, scope: .allWeeks)
    }

    /// 已回到原位置的拆分课程，合并回来源课程
    private func consolidate(_ list: [Course]) -> [Course] {
        var result = list
        for x in list where x.adjustedFromID != nil && !x.isAdjusted {
            if let si = result.firstIndex(where: {
                $0.id == x.adjustedFromID && $0.weekday == x.weekday
                    && $0.startSection == x.startSection && $0.endSection == x.endSection
            }) {
                result[si].weeks = Array(Set(result[si].weeks + x.weeks)).sorted()
                result.removeAll { $0.id == x.id }
            }
        }
        return result
    }

    func removeAll() { courses.removeAll() }

    /// 导入课程：相同课程名沿用已有颜色，新课程依次分配颜色
    func importCourses(_ list: [Course], replace: Bool) {
        var base = replace ? [] : courses
        var colorMap: [String: Int] = [:]
        for c in base where colorMap[c.name] == nil { colorMap[c.name] = c.colorIndex }
        var next = (colorMap.values.max() ?? -1) + 1
        for var c in list {
            if let idx = colorMap[c.name] {
                c.colorIndex = idx
            } else {
                colorMap[c.name] = next
                c.colorIndex = next
                next += 1
            }
            base.append(c)
        }
        courses = base
    }

    func setCurrentWeek(_ n: Int) {
        let monday = calendar.mondayOfWeek(Date())
        settings.semesterStart = calendar.date(byAdding: .day, value: -(n - 1) * 7, to: monday) ?? monday
    }

    /// 同名课程统一使用这门课的颜色
    func applyColor(from c: Course) {
        var list = courses
        for i in list.indices where list[i].name == c.name {
            list[i].colorIndex = c.colorIndex
            list[i].customColorHex = c.customColorHex
        }
        courses = list
    }

    /// 按课程重新分配预设配色（清除自选颜色）
    func reassignColors() {
        var map: [String: Int] = [:]
        var list = courses
        for i in list.indices {
            if map[list[i].name] == nil { map[list[i].name] = map.count }
            list[i].colorIndex = map[list[i].name] ?? 0
            list[i].customColorHex = nil
        }
        courses = list
    }

    func exportJSON() -> String {
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? enc.encode(courses) else { return "[]" }
        return String(data: data, encoding: .utf8) ?? "[]"
    }
}
