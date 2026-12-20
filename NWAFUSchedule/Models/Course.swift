import SwiftUI

struct Course: Identifiable, Codable, Hashable {
    var id: UUID = UUID()
    var name: String
    var teacher: String = ""
    var location: String = ""
    /// 1 = 周一 ... 7 = 周日
    var weekday: Int
    var startSection: Int
    var endSection: Int
    var weeks: [Int]
    var colorIndex: Int = 0
    /// 用户用调色盘自选的颜色（如 "#FF3B30"），为空时使用预设配色
    var customColorHex: String? = nil
    /// 调课：拆分出来的课程记录来源课程
    var adjustedFromID: UUID? = nil
    /// 调课前的原始时间（有值表示这门课被手动调过）
    var originalWeekday: Int? = nil
    var originalStart: Int? = nil
    var originalEnd: Int? = nil

    var isAdjusted: Bool { originalWeekday != nil }
    var originalTimeText: String? {
        guard let w = originalWeekday, let s = originalStart else { return nil }
        let e = originalEnd ?? s
        return "\(Weekday.name(w)) " + (s == e ? "第\(s)节" : "第\(s)-\(e)节")
    }

    var sectionText: String {
        startSection == endSection ? "第\(startSection)节" : "第\(startSection)-\(endSection)节"
    }
    var weekdayText: String { Weekday.name(weekday) }
    var weeksText: String { WeekFormatter.describe(weeks) }
    var color: Color {
        if let hex = customColorHex, let c = Color(hex: hex) { return c }
        return CoursePalette.color(colorIndex)
    }

    func overlaps(_ other: Course) -> Bool {
        weekday == other.weekday && startSection <= other.endSection && other.startSection <= endSection
    }
}

enum Weekday {
    static let names = ["", "周一", "周二", "周三", "周四", "周五", "周六", "周日"]
    static let longNames = ["", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日"]
    static func name(_ d: Int) -> String { names.indices.contains(d) ? names[d] : "?" }
    static func longName(_ d: Int) -> String { longNames.indices.contains(d) ? longNames[d] : "?" }
}

extension Color {
    init?(hex: String) {
        var s = hex.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if s.hasPrefix("#") { s.removeFirst() }
        guard s.count == 6, let v = UInt32(s, radix: 16) else { return nil }
        self.init(red: Double((v >> 16) & 0xFF) / 255, green: Double((v >> 8) & 0xFF) / 255, blue: Double(v & 0xFF) / 255)
    }

    var hexString: String {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        func c(_ x: CGFloat) -> Int { Int((min(max(x, 0), 1) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", c(r), c(g), c(b))
    }
}

enum WeekFormatter {
    static func describe(_ weeks: [Int]) -> String {
        let w = Array(Set(weeks)).sorted()
        guard let first = w.first, let last = w.last else { return "无" }
        if w.count >= 3 {
            let allOdd = w.allSatisfy { $0 % 2 == 1 }
            let allEven = w.allSatisfy { $0 % 2 == 0 }
            if (allOdd || allEven) && zip(w, w.dropFirst()).allSatisfy({ $1 - $0 == 2 }) {
                return "\(first)-\(last)\(allOdd ? "单" : "双")周"
            }
        }
        var parts: [String] = []
        var s = first, p = first
        for x in w.dropFirst() {
            if x == p + 1 { p = x } else {
                parts.append(s == p ? "\(s)" : "\(s)-\(p)")
                s = x; p = x
            }
        }
        parts.append(s == p ? "\(s)" : "\(s)-\(p)")
        return parts.joined(separator: ",") + "周"
    }
}

enum CoursePalette {
    // 鲜艳、高饱和的配色（不含土黄、卡其等暗沉颜色）
    static let colors: [Color] = [
        Color(red: 0.00, green: 0.48, blue: 1.00), // 亮蓝
        Color(red: 1.00, green: 0.23, blue: 0.19), // 正红
        Color(red: 0.20, green: 0.78, blue: 0.35), // 翠绿
        Color(red: 0.69, green: 0.32, blue: 0.87), // 紫
        Color(red: 1.00, green: 0.45, blue: 0.00), // 橙
        Color(red: 0.00, green: 0.73, blue: 0.83), // 青
        Color(red: 1.00, green: 0.18, blue: 0.53), // 玫红
        Color(red: 0.35, green: 0.34, blue: 0.84), // 靛蓝
        Color(red: 0.00, green: 0.70, blue: 0.55), // 碧绿
        Color(red: 0.94, green: 0.33, blue: 0.67), // 粉
        Color(red: 0.20, green: 0.60, blue: 1.00), // 天蓝
        Color(red: 0.85, green: 0.15, blue: 0.85), // 品红
        Color(red: 0.95, green: 0.30, blue: 0.25), // 珊瑚红
        Color(red: 0.40, green: 0.75, blue: 0.05), // 草绿
    ]
    static func color(_ i: Int) -> Color { colors[((i % colors.count) + colors.count) % colors.count] }
}
