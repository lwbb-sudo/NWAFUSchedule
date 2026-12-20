import Foundation

struct AppSettings: Codable, Equatable {
    /// 第一周的周一
    var semesterStart: Date = Calendar.nwafu.mondayOfWeek(Date())
    var totalWeeks: Int = 20
    var seasonMode: SeasonMode = .auto
    var summerStartMonth: Int = 5
    var summerStartDay: Int = 1
    var winterStartMonth: Int = 10
    var winterStartDay: Int = 1
    var showWeekend: Bool = true
    var showOtherWeekCourses: Bool = true
    var remindersEnabled: Bool = false
    var reminderMinutesBefore: Int = 15
    var seasonSwitchNotice: Bool = true
    /// 课程块字号
    var courseFontSize: Double = 13
    /// 非本周课程的颜色不透明度
    var otherWeekOpacity: Double = 0.35

    init() {}

    // 自定义解码：新版本增加字段时旧数据依然能读取
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let d = AppSettings.defaults
        semesterStart = try c.decodeIfPresent(Date.self, forKey: .semesterStart) ?? d.semesterStart
        totalWeeks = try c.decodeIfPresent(Int.self, forKey: .totalWeeks) ?? d.totalWeeks
        seasonMode = try c.decodeIfPresent(SeasonMode.self, forKey: .seasonMode) ?? d.seasonMode
        summerStartMonth = try c.decodeIfPresent(Int.self, forKey: .summerStartMonth) ?? d.summerStartMonth
        summerStartDay = try c.decodeIfPresent(Int.self, forKey: .summerStartDay) ?? d.summerStartDay
        winterStartMonth = try c.decodeIfPresent(Int.self, forKey: .winterStartMonth) ?? d.winterStartMonth
        winterStartDay = try c.decodeIfPresent(Int.self, forKey: .winterStartDay) ?? d.winterStartDay
        showWeekend = try c.decodeIfPresent(Bool.self, forKey: .showWeekend) ?? d.showWeekend
        showOtherWeekCourses = try c.decodeIfPresent(Bool.self, forKey: .showOtherWeekCourses) ?? d.showOtherWeekCourses
        remindersEnabled = try c.decodeIfPresent(Bool.self, forKey: .remindersEnabled) ?? d.remindersEnabled
        reminderMinutesBefore = try c.decodeIfPresent(Int.self, forKey: .reminderMinutesBefore) ?? d.reminderMinutesBefore
        seasonSwitchNotice = try c.decodeIfPresent(Bool.self, forKey: .seasonSwitchNotice) ?? d.seasonSwitchNotice
        courseFontSize = try c.decodeIfPresent(Double.self, forKey: .courseFontSize) ?? d.courseFontSize
        otherWeekOpacity = try c.decodeIfPresent(Double.self, forKey: .otherWeekOpacity) ?? d.otherWeekOpacity
    }

    static let defaults = AppSettings()
}
