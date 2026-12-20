package com.nwafu.schedule.importdata

import com.nwafu.schedule.model.Course
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.util.UUID

@Serializable
data class CapturedResponse(
    val url: String,
    val body: String
)

@Serializable
data class TableCell(
    val day: Int,
    val start: Int,
    val end: Int,
    val text: String
)

@Serializable
data class CollectPayload(
    val url: String = "",
    val cells: List<TableCell> = emptyList()
)

data class ImportCandidate(
    val id: String = UUID.randomUUID().toString(),
    val source: String,
    val courses: List<Course>
)

/**
 * 课表解析：与 iOS 端逻辑完全一致，优先解析教务接口 JSON（金智 EMAP / 正方），
 * 失败时退回解析页面上的课表 <table>。
 */
object CourseImportParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    private object Keys {
        val name = listOf("kcm", "kcmc", "coursename", "kc_mc", "kcname", "kcmcen")
        val teacher = listOf("skjs", "jsxm", "skjsxm", "xm", "teacher", "teachername", "rkjs")
        val location = listOf("jasmc", "cdmc", "jxdd", "skdd", "jxcdmc", "classroom", "room", "location", "place", "jsmc")
        val weekday = listOf("skxq", "xqj", "skxqj", "weekday", "dayofweek", "day")
        val start = listOf("ksjc", "startsection", "jcks", "startunit")
        val end = listOf("jsjc", "endsection", "jcjs", "endunit")
        val range = listOf("jcs", "jc", "jcor", "skjc", "sections")
        val weeksBits = listOf("skzc")
        val weeksText = listOf("zcmc", "zcd", "skzcmc", "weeks", "zc", "weekstext")
    }

    fun candidates(captured: List<CapturedResponse>, cells: List<TableCell>): List<ImportCandidate> {
        val result = mutableListOf<ImportCandidate>()
        val seen = mutableSetOf<String>()
        for (item in captured.asReversed()) {
            val list = parseJSONText(item.body)
            if (list.isEmpty()) continue
            val sig = signature(list)
            if (!seen.add(sig)) continue
            result.add(ImportCandidate(source = "教务接口 " + shortURL(item.url), courses = list))
        }
        val tableCourses = parseCells(cells)
        if (tableCourses.isNotEmpty() && seen.add(signature(tableCourses))) {
            result.add(ImportCandidate(source = "页面课表表格", courses = tableCourses))
        }
        return result
    }

    fun parseJSONText(raw: String): List<Course> {
        var text = raw.trim()
        val first = text.indexOfFirst { it == '{' || it == '[' }
        val last = text.indexOfLast { it == '}' || it == ']' }
        if (first >= 0 && last > first) {
            text = text.substring(first, last + 1)
        }
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        return coursesFromJson(root)
    }

    fun coursesFromJson(root: JsonElement): List<Course> {
        val found = mutableListOf<Course>()
        fun walk(node: JsonElement, depth: Int) {
            if (depth >= 14) return
            when (node) {
                is JsonObject -> {
                    val c = courseFromObject(node)
                    if (c != null) {
                        found.add(c)
                    } else {
                        for (v in node.values) walk(v, depth + 1)
                    }
                }
                is JsonArray -> {
                    for (v in node) walk(v, depth + 1)
                }
                is JsonPrimitive -> {
                    if (node.isString) {
                        val s = node.content
                        if (s.length > 2 && (s.startsWith("{") || s.startsWith("["))) {
                            runCatching { json.parseToJsonElement(s) }.getOrNull()?.let {
                                walk(it, depth + 1)
                            }
                        }
                    }
                }
            }
        }
        walk(root, 0)
        return merge(found)
    }

    private fun courseFromObject(obj: JsonObject): Course? {
        val lower = mutableMapOf<String, JsonElement>()
        for ((k, v) in obj) lower[k.lowercase()] = v

        fun first(keys: List<String>): String? {
            for (k in keys) {
                val s = stringValue(lower[k])?.trim()
                if (!s.isNullOrEmpty()) return s
            }
            return null
        }

        val name = first(Keys.name) ?: return null
        val weekday = parseWeekday(first(Keys.weekday)) ?: return null

        var start: Int? = null
        var end: Int? = null
        val rawStart = first(Keys.start)
        if (rawStart != null) {
            val s = rawStart.toIntOrNull() ?: parseSectionRange(rawStart)?.first
            if (s != null) {
                start = s
                val rawEnd = first(Keys.end)
                end = rawEnd?.let { it.toIntOrNull() ?: parseSectionRange(it)?.second } ?: s
            }
        }
        if (start == null) {
            val r = first(Keys.range)?.let { parseSectionRange(it) }
            if (r != null) {
                start = r.first
                end = r.second
            }
        }
        val st = start ?: return null
        val en = end ?: return null
        if (st < 1 || en < st || en > 20) return null

        var weeks = first(Keys.weeksBits)?.let { parseWeeks(it) }.orEmpty()
        if (weeks.isEmpty()) {
            weeks = first(Keys.weeksText)?.let { parseWeeks(it) }.orEmpty()
        }

        return Course(
            name = name,
            teacher = first(Keys.teacher).orEmpty(),
            location = first(Keys.location).orEmpty(),
            weekday = weekday,
            startSection = st,
            endSection = en,
            weeks = weeks
        )
    }

    fun parseCells(cells: List<TableCell>): List<Course> {
        val list = mutableListOf<Course>()
        for (cell in cells) {
            if (cell.day in 1..7 && cell.start >= 1) {
                list += parseCellText(cell.text, cell.day, cell.start, maxOf(cell.start, cell.end))
            }
        }
        return merge(list)
    }

    fun parseCellText(text: String, day: Int, start: Int, end: Int): List<Course> {
        val normalized = text.replace("\r", "")
        val blocks = normalized
            .replace(Regex("""\n\s*[-—=_]{3,}\s*\n"""), "\n\n")
            .split("\n\n")
            .map { block -> block.split("\n").map { it.trim() }.filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }

        val trimChars = "★☆◆◇●○■□※ ".toCharArray()
        val locRegex = Regex("""[楼室馆场厅房]|教[一二三四五六七八九十\d]|[A-Za-z]\d|\d{3}""")
        val secRegex = Regex("""(\d+)\s*[-~—–]\s*(\d+)\s*节""")
        val digitRegex = Regex("""\d""")
        val trailingNumRegex = Regex("""[（(]\s*\d+\s*[)）]$""")

        val result = mutableListOf<Course>()
        for (lines in blocks) {
            var name = lines[0].trim(*trimChars)
            if (name.isEmpty() || name.length > 40) continue
            name = name.replace(trailingNumRegex, "")
            var weeks = emptyList<Int>()
            var location = ""
            var teacher = ""
            var s = start
            var e = end
            for (line in lines.drop(1)) {
                if (line.contains("周") && digitRegex.containsMatchIn(line) && weeks.isEmpty()) {
                    weeks = parseWeeks(line)
                    secRegex.find(line)?.let { m ->
                        val a = m.groupValues[1].toIntOrNull()
                        val b = m.groupValues[2].toIntOrNull()
                        if (a != null && b != null && a <= b) {
                            s = a
                            e = b
                        }
                    }
                } else if (location.isEmpty() && locRegex.containsMatchIn(line)) {
                    location = line
                } else if (teacher.isEmpty() && line.length <= 12) {
                    teacher = line
                }
            }
            result.add(
                Course(
                    name = name,
                    teacher = teacher,
                    location = location,
                    weekday = day,
                    startSection = s,
                    endSection = e,
                    weeks = weeks
                )
            )
        }
        return result
    }

    /** 支持 "1-16周"、"1-15周(单)"、"2-16双周"、"1,3,5-7周"、EMAP 位串 "0111111111111111100000" */
    fun parseWeeks(raw: String, maxWeek: Int = 30): List<Int> {
        val s = raw.trim()
        if (s.length >= 8 && s.all { it == '0' || it == '1' }) {
            return s.mapIndexedNotNull { i, ch -> if (ch == '1' && i + 1 <= maxWeek) i + 1 else null }
        }
        var t = s.replace(Regex("""[\[(（【][^\]\)）】]*节[^\]\)）】]*[\])）】]"""), "")
        t = t.replace(Regex("""\d+\s*[-~—–]\s*\d+\s*节"""), "")
        for (sep in listOf("，", "、", ";", "；", "|")) t = t.replace(sep, ",")
        t = t.replace("第", "")

        val rangeRegex = Regex("""(\d+)\s*[-~—–至到]\s*(\d+)""")
        val numRegex = Regex("""\d+""")
        val result = mutableSetOf<Int>()
        for (part in t.split(",").filter { it.isNotEmpty() }) {
            val odd = part.contains("单")
            val even = part.contains("双")
            val rm = rangeRegex.find(part)
            if (rm != null) {
                val a = rm.groupValues[1].toIntOrNull()
                val b = rm.groupValues[2].toIntOrNull()
                if (a != null && b != null && a <= b) {
                    for (x in a..b) {
                        if ((!odd || x % 2 == 1) && (!even || x % 2 == 0)) result.add(x)
                    }
                }
            } else {
                for (m in numRegex.findAll(part)) {
                    m.value.toIntOrNull()?.let { result.add(it) }
                }
            }
        }
        return result.filter { it in 1..maxWeek }.sorted()
    }

    fun parseSectionRange(s: String): Pair<Int, Int>? {
        val cleaned = s.replace(Regex("""\d{1,2}:\d{2}"""), "")
        Regex("""(\d+)\D+(\d+)""").find(cleaned)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()
            val b = m.groupValues[2].toIntOrNull()
            if (a != null && b != null && a <= b) return a to b
        }
        Regex("""\d+""").find(cleaned)?.let { m ->
            val a = m.value.toIntOrNull()
            if (a != null) return a to a
        }
        return null
    }

    fun parseWeekday(raw: String?): Int? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        s.toIntOrNull()?.let { n ->
            if (n == 0) return 7
            return if (n in 1..7) n else null
        }
        val map = mapOf('一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '日' to 7, '天' to 7, '七' to 7)
        for (ch in s.reversed()) {
            map[ch]?.let { return it }
        }
        val en = mapOf("mon" to 1, "tue" to 2, "wed" to 3, "thu" to 4, "fri" to 5, "sat" to 6, "sun" to 7)
        val lower = s.lowercase()
        for ((k, d) in en) {
            if (lower.startsWith(k)) return d
        }
        return null
    }

    private fun stringValue(el: JsonElement?): String? {
        if (el == null || el is JsonNull) return null
        return if (el is JsonPrimitive) el.content else null
    }

    fun merge(list: List<Course>): List<Course> {
        val dict = LinkedHashMap<String, Course>()
        for (c in list) {
            val key = listOf(c.name, c.teacher, c.location, c.weekday, c.startSection, c.endSection).joinToString("|")
            val existing = dict[key]
            if (existing != null) {
                dict[key] = existing.copy(weeks = (existing.weeks + c.weeks).distinct().sorted())
            } else {
                dict[key] = c
            }
        }
        return dict.values.sortedWith(compareBy({ it.weekday }, { it.startSection }, { it.name }))
    }

    fun decodeCollectResult(evalResult: String?): CollectPayload {
        if (evalResult.isNullOrBlank() || evalResult == "null") return CollectPayload()
        return runCatching {
            val outer = json.parseToJsonElement(evalResult)
            val inner = if (outer is JsonPrimitive && outer.isString) outer.content else evalResult
            json.decodeFromString(CollectPayload.serializer(), inner)
        }.getOrElse { CollectPayload() }
    }

    @Serializable
    private data class Dump(
        val url: String,
        val captured: List<CapturedResponse>,
        val cells: List<TableCell>
    )

    fun makeDebugDump(url: String, captured: List<CapturedResponse>, cells: List<TableCell>): String {
        val trimmed = captured.takeLast(8).map {
            CapturedResponse(it.url, it.body.take(30000))
        }
        return runCatching {
            prettyJson.encodeToString(Dump(url, trimmed, cells.take(200)))
        }.getOrElse { url }
    }

    private fun signature(list: List<Course>): String =
        list.joinToString(";") { "${it.name}${it.weekday}${it.startSection}${it.weeks}" }

    private fun shortURL(s: String): String = runCatching {
        URI(s).path.split("/").filter { it.isNotEmpty() }.takeLast(2).joinToString("/")
    }.getOrElse { s.takeLast(40) }
}
