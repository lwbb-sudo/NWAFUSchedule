import XCTest
@testable import NWAFUSchedule

final class ParserTests: XCTestCase {

    func testWeeksText() {
        XCTAssertEqual(CourseImportParser.parseWeeks("1-16周"), Array(1...16))
        XCTAssertEqual(CourseImportParser.parseWeeks("1-15周(单)"), [1, 3, 5, 7, 9, 11, 13, 15])
        XCTAssertEqual(CourseImportParser.parseWeeks("2-8双周"), [2, 4, 6, 8])
        XCTAssertEqual(CourseImportParser.parseWeeks("1-4周,6周,9-10周"), [1, 2, 3, 4, 6, 9, 10])
        XCTAssertEqual(CourseImportParser.parseWeeks("1-8周[1-2节]"), Array(1...8))
    }

    func testWeeksBitString() {
        XCTAssertEqual(CourseImportParser.parseWeeks("0110000000000000"), [2, 3])
    }

    func testEMAPJSON() {
        let json = """
        {"code":"0","datas":{"xskcb":{"rows":[
          {"KCM":"高等数学","SKJS":"张三","JASMC":"三号教学楼301","SKXQ":1,"KSJC":1,"JSJC":2,"SKZC":"1111111111111111000000","ZCMC":"1-16周"},
          {"KCM":"大学物理","SKJS":"李四","JASMC":"N2-101","SKXQ":"3","KSJC":"5","JSJC":"6","SKZC":"","ZCMC":"1-15周(单)"}
        ]}}}
        """
        let list = CourseImportParser.parseJSONText(json)
        XCTAssertEqual(list.count, 2)
        XCTAssertEqual(list[0].name, "高等数学")
        XCTAssertEqual(list[0].weeks, Array(1...16))
        XCTAssertEqual(list[1].weekday, 3)
        XCTAssertEqual(list[1].startSection, 5)
        XCTAssertEqual(list[1].weeks.first, 1)
        XCTAssertEqual(list[1].weeks.count, 8)
    }

    func testZhengfangJSON() {
        let json = #"{"kbList":[{"kcmc":"大学英语","xm":"王五","cdmc":"教一-205","xqj":"2","jcs":"3-4","zcd":"1-16周"}]}"#
        let list = CourseImportParser.parseJSONText(json)
        XCTAssertEqual(list.count, 1)
        XCTAssertEqual(list[0].weekday, 2)
        XCTAssertEqual(list[0].startSection, 3)
        XCTAssertEqual(list[0].endSection, 4)
        XCTAssertEqual(list[0].teacher, "王五")
    }

    func testCellText() {
        let list = CourseImportParser.parseCellText("高等数学\n1-16周\n三号教学楼301\n张三", day: 1, start: 1, end: 2)
        XCTAssertEqual(list.count, 1)
        XCTAssertEqual(list[0].location, "三号教学楼301")
        XCTAssertEqual(list[0].teacher, "张三")
        XCTAssertEqual(list[0].weeks, Array(1...16))
    }

    func testSeasonSwitch() {
        let cal = Calendar.nwafu
        var s = AppSettings()
        s.seasonMode = .auto
        func d(_ m: Int, _ day: Int) -> Date { cal.date(from: DateComponents(year: 2027, month: m, day: day))! }
        XCTAssertEqual(SeasonResolver.season(on: d(4, 30), settings: s), .winter)
        XCTAssertEqual(SeasonResolver.season(on: d(5, 1), settings: s), .summer)
        XCTAssertEqual(SeasonResolver.season(on: d(9, 30), settings: s), .summer)
        XCTAssertEqual(SeasonResolver.season(on: d(10, 1), settings: s), .winter)
        XCTAssertEqual(SeasonResolver.season(on: d(12, 20), settings: s), .winter)
        let next = SeasonResolver.nextSwitch(after: d(12, 20), settings: s)
        XCTAssertEqual(next?.season, .summer)
    }

    func testTimetable() {
        XCTAssertEqual(NWAFUTimetable.section(5, season: .winter)?.startText, "14:00")
        XCTAssertEqual(NWAFUTimetable.section(5, season: .summer)?.startText, "14:30")
        XCTAssertEqual(NWAFUTimetable.section(1, season: .summer)?.startText, "08:00")
    }
}
