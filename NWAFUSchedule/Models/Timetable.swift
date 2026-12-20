import Foundation

/// 西北农林科技大学作息：冬令 / 夏令
enum Season: String, Codable, CaseIterable, Identifiable {
    case summer, winter
    var id: String { rawValue }
    var title: String { self == .summer ? "夏令作息" : "冬令作息" }
    var symbol: String { self == .summer ? "sun.max.fill" : "snowflake" }
}

enum SeasonMode: String, Codable, CaseIterable, Identifiable {
    case auto, summer, winter
    var id: String { rawValue }
    var title: String {
        switch self {
        case .auto: return "按日期自动切换"
        case .summer: return "固定夏令作息"
        case .winter: return "固定冬令作息"
        }
    }
}

struct SectionTime: Hashable {
    let index: Int
    /// 距当天 0 点的分钟数
    let start: Int
    let end: Int

    var startText: String { Self.format(start) }
    var endText: String { Self.format(end) }
    var rangeText: String { "\(startText)-\(endText)" }

    static func format(_ minutes: Int) -> String {
        String(format: "%02d:%02d", minutes / 60, minutes % 60)
    }
}

/// 数据来源：西北农林科技大学教务处《作息时间表》
/// 冬令、夏令上午时间一致；夏令下午、晚上整体推迟 30 分钟。
enum NWAFUTimetable {
    static let sectionCount = 11

    static let winter: [SectionTime] = make([
        ("08:00", "08:45"), ("08:55", "09:40"), ("10:10", "10:55"), ("11:05", "11:50"),
        ("14:00", "14:45"), ("14:55", "15:40"), ("16:00", "16:45"), ("16:55", "17:40"),
        ("19:00", "19:45"), ("19:50", "20:35"), ("20:40", "21:25"),
    ])

    static let summer: [SectionTime] = make([
        ("08:00", "08:45"), ("08:55", "09:40"), ("10:10", "10:55"), ("11:05", "11:50"),
        ("14:30", "15:15"), ("15:25", "16:10"), ("16:30", "17:15"), ("17:25", "18:10"),
        ("19:30", "20:15"), ("20:20", "21:05"), ("21:10", "21:55"),
    ])

    static func sections(for season: Season) -> [SectionTime] {
        season == .summer ? summer : winter
    }

    static func section(_ index: Int, season: Season) -> SectionTime? {
        let list = sections(for: season)
        return list.indices.contains(index - 1) ? list[index - 1] : nil
    }

    private static func make(_ pairs: [(String, String)]) -> [SectionTime] {
        pairs.enumerated().map { i, p in
            SectionTime(index: i + 1, start: minutes(p.0), end: minutes(p.1))
        }
    }

    private static func minutes(_ s: String) -> Int {
        let parts = s.split(separator: ":").compactMap { Int($0) }
        return parts[0] * 60 + parts[1]
    }
}

/// 根据日期决定执行哪套作息（默认：5月1日起夏令，10月1日起冬令）
enum SeasonResolver {
    static func season(on date: Date, settings: AppSettings, calendar: Calendar = .nwafu) -> Season {
        switch settings.seasonMode {
        case .summer: return .summer
        case .winter: return .winter
        case .auto:
            let c = calendar.dateComponents([.month, .day], from: date)
            let md = (c.month ?? 1) * 100 + (c.day ?? 1)
            let s = settings.summerStartMonth * 100 + settings.summerStartDay
            let w = settings.winterStartMonth * 100 + settings.winterStartDay
            if s < w {
                return (md >= s && md < w) ? .summer : .winter
            } else {
                return (md >= s || md < w) ? .summer : .winter
            }
        }
    }

    /// 下一次自动切换的日期以及切换后的作息
    static func nextSwitch(after date: Date, settings: AppSettings, calendar: Calendar = .nwafu) -> (date: Date, season: Season)? {
        guard settings.seasonMode == .auto else { return nil }
        let today = calendar.startOfDay(for: date)
        let year = calendar.component(.year, from: today)
        var candidates: [(Date, Season)] = []
        for y in [year, year + 1] {
            if let d = calendar.date(from: DateComponents(year: y, month: settings.summerStartMonth, day: settings.summerStartDay)) {
                candidates.append((d, .summer))
            }
            if let d = calendar.date(from: DateComponents(year: y, month: settings.winterStartMonth, day: settings.winterStartDay)) {
                candidates.append((d, .winter))
            }
        }
        return candidates.filter { $0.0 > today }.min { $0.0 < $1.0 }.map { (date: $0.0, season: $0.1) }
    }
}

extension Calendar {
    /// 公历、周一为一周第一天
    static var nwafu: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.firstWeekday = 2
        c.locale = Locale(identifier: "zh_CN")
        return c
    }

    func mondayOfWeek(_ date: Date) -> Date {
        let d = startOfDay(for: date)
        let offset = (component(.weekday, from: d) + 5) % 7
        return self.date(byAdding: .day, value: -offset, to: d) ?? d
    }

    /// 1 = 周一 ... 7 = 周日
    func isoWeekday(_ date: Date) -> Int {
        let wd = component(.weekday, from: date)
        return wd == 1 ? 7 : wd - 1
    }
}
