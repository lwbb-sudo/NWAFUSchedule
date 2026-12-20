import Foundation

struct CapturedResponse: Codable {
    var url: String
    var body: String
}

/// 网页 DOM 表格里解析出来的一个格子
struct TableCell: Codable {
    var day: Int
    var start: Int
    var end: Int
    var text: String
}

struct ImportCandidate: Identifiable {
    let id = UUID()
    let source: String
    let courses: [Course]
}

/// 课表解析：优先解析教务接口返回的 JSON（金智 EMAP「我的课表」/ 正方 kbList 等字段），
/// 失败时退回解析页面上的课表 <table>。
enum CourseImportParser {

    enum Keys {
        static let name = ["kcm", "kcmc", "coursename", "kc_mc", "kcname", "kcmcen"]
        static let teacher = ["skjs", "jsxm", "skjsxm", "xm", "teacher", "teachername", "rkjs"]
        static let location = ["jasmc", "cdmc", "jxdd", "skdd", "jxcdmc", "classroom", "room", "location", "place", "jsmc"]
        static let weekday = ["skxq", "xqj", "skxqj", "weekday", "dayofweek", "day"]
        static let start = ["ksjc", "startsection", "jcks", "startunit"]
        static let end = ["jsjc", "endsection", "jcjs", "endunit"]
        static let range = ["jcs", "jc", "jcor", "skjc", "sections"]
        static let weeksBits = ["skzc"]
        static let weeksText = ["zcmc", "zcd", "skzcmc", "weeks", "zc", "weekstext"]
    }

    // MARK: - 入口

    static func candidates(captured: [CapturedResponse], cells: [TableCell]) -> [ImportCandidate] {
        var result: [ImportCandidate] = []
        var seen = Set<String>()
        for item in captured.reversed() { // 最新的请求优先
            let list = parseJSONText(item.body)
            guard !list.isEmpty else { continue }
            let sig = signature(list)
            guard !seen.contains(sig) else { continue }
            seen.insert(sig)
            result.append(ImportCandidate(source: "教务接口 " + shortURL(item.url), courses: list))
        }
        let tableCourses = parseCells(cells)
        if !tableCourses.isEmpty, !seen.contains(signature(tableCourses)) {
            result.append(ImportCandidate(source: "页面课表表格", courses: tableCourses))
        }
        return result
    }

    static func parseJSONText(_ raw: String) -> [Course] {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        // 兼容 JSONP: callback({...})
        if let first = text.firstIndex(where: { $0 == "{" || $0 == "[" }),
           let last = text.lastIndex(where: { $0 == "}" || $0 == "]" }), first < last {
            text = String(text[first...last])
        }
        guard let data = text.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) else { return [] }
        return courses(fromJSON: obj)
    }

    static func courses(fromJSON root: Any) -> [Course] {
        var found: [Course] = []
        func walk(_ node: Any, depth: Int) {
            guard depth < 14 else { return }
            if let dict = node as? [String: Any] {
                if let c = course(from: dict) {
                    found.append(c)
                } else {
                    for v in dict.values { walk(v, depth: depth + 1) }
                }
            } else if let arr = node as? [Any] {
                for v in arr { walk(v, depth: depth + 1) }
            } else if let s = node as? String, s.count > 2, s.hasPrefix("{") || s.hasPrefix("[") {
                if let d = s.data(using: .utf8), let o = try? JSONSerialization.jsonObject(with: d) {
                    walk(o, depth: depth + 1)
                }
            }
        }
        walk(root, depth: 0)
        return merge(found)
    }

    static func course(from dict: [String: Any]) -> Course? {
        var lower: [String: Any] = [:]
        for (k, v) in dict { lower[k.lowercased()] = v }
        func first(_ keys: [String]) -> String? {
            for k in keys {
                if let s = stringValue(lower[k])?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty {
                    return s
                }
            }
            return nil
        }
        guard let name = first(Keys.name), let weekday = parseWeekday(first(Keys.weekday)) else { return nil }

        var start: Int?
        var end: Int?
        if let s = first(Keys.start).flatMap({ Int($0) ?? parseSectionRange($0)?.0 }) {
            start = s
            end = first(Keys.end).flatMap({ Int($0) ?? parseSectionRange($0)?.1 }) ?? s
        } else if let r = first(Keys.range).flatMap({ parseSectionRange($0) }) {
            start = r.0
            end = r.1
        }
        guard let st = start, let en = end, st >= 1, en >= st, en <= 20 else { return nil }

        var weeks: [Int] = []
        if let w = first(Keys.weeksBits) { weeks = parseWeeks(w) }
        if weeks.isEmpty, let w = first(Keys.weeksText) { weeks = parseWeeks(w) }

        return Course(name: name,
                      teacher: first(Keys.teacher) ?? "",
                      location: first(Keys.location) ?? "",
                      weekday: weekday,
                      startSection: st,
                      endSection: en,
                      weeks: weeks)
    }

    // MARK: - 表格解析

    static func parseCells(_ cells: [TableCell]) -> [Course] {
        var list: [Course] = []
        for cell in cells where (1...7).contains(cell.day) && cell.start >= 1 {
            list += parseCellText(cell.text, day: cell.day, start: cell.start, end: max(cell.start, cell.end))
        }
        return merge(list)
    }

    static func parseCellText(_ text: String, day: Int, start: Int, end: Int) -> [Course] {
        let normalized = text.replacingOccurrences(of: "\r", with: "")
        let blocks = normalized
            .replacingRegex(#"\n\s*[-—=_]{3,}\s*\n"#, with: "\n\n")
            .components(separatedBy: "\n\n")
            .map { $0.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty } }
            .filter { !$0.isEmpty }

        var result: [Course] = []
        for lines in blocks {
            var name = lines[0].trimmingCharacters(in: CharacterSet(charactersIn: "★☆◆◇●○■□※ "))
            if name.isEmpty || name.count > 40 { continue }
            name = name.replacingRegex(#"[（(]\s*\d+\s*[)）]$"#, with: "")
            var weeks: [Int] = []
            var location = "", teacher = ""
            var s = start, e = end
            for line in lines.dropFirst() {
                if line.contains("周"), line.range(of: #"\d"#, options: .regularExpression) != nil, weeks.isEmpty {
                    weeks = parseWeeks(line)
                    if let m = line.regexMatches(#"(\d+)\s*[-~—–]\s*(\d+)\s*节"#).first,
                       let a = Int(m[1]), let b = Int(m[2]), a <= b { s = a; e = b }
                } else if location.isEmpty,
                          line.range(of: #"[楼室馆场厅房]|教[一二三四五六七八九十\d]|[A-Za-z]\d|\d{3}"#, options: .regularExpression) != nil {
                    location = line
                } else if teacher.isEmpty, line.count <= 12 {
                    teacher = line
                }
            }
            result.append(Course(name: name, teacher: teacher, location: location,
                                 weekday: day, startSection: s, endSection: e, weeks: weeks))
        }
        return result
    }

    // MARK: - 字段解析

    /// 支持 "1-16周"、"1-15周(单)"、"2-16双周"、"1,3,5-7周"、EMAP 位串 "0111111111111111100000"
    static func parseWeeks(_ raw: String, maxWeek: Int = 30) -> [Int] {
        let s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.count >= 8, s.allSatisfy({ $0 == "0" || $0 == "1" }) {
            return s.enumerated().compactMap { $0.element == "1" ? $0.offset + 1 : nil }.filter { $0 <= maxWeek }
        }
        var t = s.replacingRegex(#"[\[\(（【][^\]\)）】]*节[^\]\)）】]*[\]\)）】]"#, with: "")
        t = t.replacingRegex(#"\d+\s*[-~—–]\s*\d+\s*节"#, with: "")
        for sep in ["，", "、", ";", "；", "|"] { t = t.replacingOccurrences(of: sep, with: ",") }
        t = t.replacingOccurrences(of: "第", with: "")

        var result = Set<Int>()
        for part in t.split(separator: ",").map(String.init) {
            let odd = part.contains("单")
            let even = part.contains("双")
            if let m = part.regexMatches(#"(\d+)\s*[-~—–至到]\s*(\d+)"#).first,
               let a = Int(m[1]), let b = Int(m[2]), a <= b {
                for x in a...b where (!odd || x % 2 == 1) && (!even || x % 2 == 0) { result.insert(x) }
            } else {
                for m in part.regexMatches(#"\d+"#) { if let x = Int(m[0]) { result.insert(x) } }
            }
        }
        return result.filter { $0 >= 1 && $0 <= maxWeek }.sorted()
    }

    /// "1-2"、"1-2节"、"第1节-第2节"、"3" → (start, end)
    static func parseSectionRange(_ s: String) -> (Int, Int)? {
        let cleaned = s.replacingRegex(#"\d{1,2}:\d{2}"#, with: "")
        if let m = cleaned.regexMatches(#"(\d+)\D+(\d+)"#).first, let a = Int(m[1]), let b = Int(m[2]), a <= b {
            return (a, b)
        }
        if let m = cleaned.regexMatches(#"\d+"#).first, let a = Int(m[0]) { return (a, a) }
        return nil
    }

    static func parseWeekday(_ v: Any?) -> Int? {
        guard let s = stringValue(v)?.trimmingCharacters(in: .whitespaces), !s.isEmpty else { return nil }
        if let n = Int(s) {
            if n == 0 { return 7 }
            return (1...7).contains(n) ? n : nil
        }
        let map: [Character: Int] = ["一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "日": 7, "天": 7, "七": 7]
        for ch in s.reversed() { if let d = map[ch] { return d } }
        let en = ["mon": 1, "tue": 2, "wed": 3, "thu": 4, "fri": 5, "sat": 6, "sun": 7]
        let lower = s.lowercased()
        for (k, d) in en where lower.hasPrefix(k) { return d }
        return nil
    }

    static func stringValue(_ v: Any?) -> String? {
        switch v {
        case let s as String: return s
        case let n as NSNumber: return n.stringValue
        case let i as Int: return String(i)
        default: return nil
        }
    }

    // MARK: - 工具

    static func merge(_ list: [Course]) -> [Course] {
        var dict: [String: Course] = [:]
        var order: [String] = []
        for c in list {
            let key = [c.name, c.teacher, c.location, "\(c.weekday)", "\(c.startSection)", "\(c.endSection)"].joined(separator: "|")
            if var e = dict[key] {
                e.weeks = Array(Set(e.weeks + c.weeks)).sorted()
                dict[key] = e
            } else {
                dict[key] = c
                order.append(key)
            }
        }
        return order.compactMap { dict[$0] }
            .sorted { ($0.weekday, $0.startSection, $0.name) < ($1.weekday, $1.startSection, $1.name) }
    }

    private static func signature(_ list: [Course]) -> String {
        list.map { "\($0.name)\($0.weekday)\($0.startSection)\($0.weeks)" }.joined(separator: ";")
    }

    private static func shortURL(_ s: String) -> String {
        guard let u = URL(string: s) else { return String(s.suffix(40)) }
        return u.path.split(separator: "/").suffix(2).joined(separator: "/")
    }
}

extension String {
    func regexMatches(_ pattern: String) -> [[String]] {
        guard let re = try? NSRegularExpression(pattern: pattern) else { return [] }
        let ns = self as NSString
        return re.matches(in: self, range: NSRange(location: 0, length: ns.length)).map { m in
            (0..<m.numberOfRanges).map { i in
                let r = m.range(at: i)
                return r.location == NSNotFound ? "" : ns.substring(with: r)
            }
        }
    }

    func replacingRegex(_ pattern: String, with template: String) -> String {
        guard let re = try? NSRegularExpression(pattern: pattern) else { return self }
        return re.stringByReplacingMatches(in: self, range: NSRange(location: 0, length: (self as NSString).length), withTemplate: template)
    }
}
