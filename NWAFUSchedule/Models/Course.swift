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

    var sectionText: String {
        startSection == endSection ? "第\(startSection)节" : "第\(startSection)-\(endSection)节"
    }
    var weekdayText: String { Weekday.name(weekday) }
    var weeksText: String { WeekFormatter.describe(weeks) }
    var color: Color { CoursePalette.color(colorIndex) }

    func overlaps(_ other: Course) -> Bool {
        weekday == other.weekday && startSection <= other.endSection && other.startSection <= endSection
    }
}

enum Weekday {
    static let names = ["", "周一", "周二", "周三", "周四", "周五", "周六", "周日"]
    static func name(_ d: Int) -> String { names.indices.contains(d) ? names[d] : "?" }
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
    // 高饱和度配色（青、紫、草绿、琥珀、橙红、金黄……）
    static let colors: [Color] = [
        Color(red: 0.00, green: 0.62, blue: 0.70),
        Color(red: 0.55, green: 0.47, blue: 0.75),
        Color(red: 0.55, green: 0.74, blue: 0.10),
        Color(red: 0.85, green: 0.60, blue: 0.10),
        Color(red: 0.88, green: 0.36, blue: 0.10),
        Color(red: 0.93, green: 0.76, blue: 0.18),
        Color(red: 0.86, green: 0.72, blue: 0.48),
        Color(red: 0.24, green: 0.52, blue: 0.90),
        Color(red: 0.90, green: 0.35, blue: 0.50),
        Color(red: 0.15, green: 0.70, blue: 0.45),
        Color(red: 0.62, green: 0.30, blue: 0.62),
        Color(red: 0.75, green: 0.55, blue: 0.10),
    ]
    static func color(_ i: Int) -> Color { colors[((i % colors.count) + colors.count) % colors.count] }
}
