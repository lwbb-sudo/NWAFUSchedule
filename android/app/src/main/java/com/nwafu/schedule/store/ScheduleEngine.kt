package com.nwafu.schedule.store

import com.nwafu.schedule.model.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.floor

data class CourseBlock(
    val id: String,
    val course: Course,
    val start: Int,
    val end: Int,
    val isCurrentWeek: Boolean,
    val all: List<Course>
)

data class Occurrence(
    val course: Course,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val season: Season
) {
    val id: String get() = "${course.id}-${start}"
}

enum class MoveScope { THIS_WEEK, FROM_THIS_WEEK, ALL_WEEKS }

@Serializable
data class ScheduleSnapshot(
    val courses: List<Course> = emptyList(),
    val settings: AppSettings = AppSettings()
)

/**
 * 纯业务逻辑：周次、作息、课程块布局、上课时间表、调课/撤销/合并、导入导出。
 * 与 iOS 端 ScheduleStore 行为完全一致。
 */
object ScheduleEngine {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun week(of: LocalDate, settings: AppSettings): Int {
        val start = settings.semesterStart
        val days = ChronoUnit.DAYS.between(start, of)
        return floor(days / 7.0).toInt() + 1
    }

    fun clampedWeek(of: LocalDate, settings: AppSettings): Int =
        week(of, settings).coerceIn(1, maxOf(1, settings.totalWeeks))

    fun date(week: Int, weekday: Int, settings: AppSettings): LocalDate =
        settings.semesterStart.plusDays(((week - 1) * 7 + (weekday - 1)).toLong())

    fun season(on: LocalDate, settings: AppSettings): Season =
        SeasonResolver.season(on, settings)

    fun seasonForWeek(week: Int, settings: AppSettings, today: LocalDate = LocalDate.now()): Season =
        if (week == week(today, settings)) season(today, settings)
        else season(date(week, 1, settings), settings)

    fun sectionTimes(forWeek: Int, settings: AppSettings, today: LocalDate = LocalDate.now()): List<SectionTime> =
        NWAFUTimetable.sections(seasonForWeek(forWeek, settings, today))

    fun timeRangeText(c: Course, season: Season): String {
        val s = NWAFUTimetable.section(c.startSection, season) ?: return "-"
        val e = NWAFUTimetable.section(minOf(c.endSection, NWAFUTimetable.SECTION_COUNT), season) ?: return "-"
        return "${s.startText}-${e.endText}"
    }

    fun blocks(courses: List<Course>, week: Int, settings: AppSettings): List<CourseBlock> {
        val maxS = NWAFUTimetable.SECTION_COUNT
        fun clamp(c: Course): Pair<Int, Int> {
            val s = c.startSection.coerceIn(1, maxS)
            return s to c.endSection.coerceIn(s, maxS)
        }
        val result = mutableListOf<CourseBlock>()
        for (day in 1..7) {
            val dayCourses = courses.filter { it.weekday == day }
            val active = dayCourses
                .filter { week in it.weeks }
                .sortedWith(compareBy<Course> { it.startSection }.thenByDescending { it.endSection })
            val placed = mutableListOf<CourseBlock>()
            for (c in active) {
                val (s, e) = clamp(c)
                val overlapIdx = placed.indexOfFirst { it.start <= e && s <= it.end }
                if (overlapIdx >= 0) {
                    val existing = placed[overlapIdx]
                    placed[overlapIdx] = existing.copy(all = existing.all + c)
                } else {
                    placed.add(CourseBlock(c.id, c, s, e, true, listOf(c)))
                }
            }
            if (settings.showOtherWeekCourses) {
                for (c in dayCourses) {
                    if (week in c.weeks) continue
                    val (s, e) = clamp(c)
                    if (placed.none { it.start <= e && s <= it.end }) {
                        placed.add(CourseBlock(c.id, c, s, e, false, listOf(c)))
                    }
                }
            }
            result += placed
        }
        return result
    }

    fun occurrences(courses: List<Course>, settings: AppSettings, from: LocalDate, days: Int): List<Occurrence> {
        val result = mutableListOf<Occurrence>()
        for (offset in 0 until days) {
            val day = from.plusDays(offset.toLong())
            val w = week(day, settings)
            val wd = day.isoWeekday()
            val s = season(day, settings)
            for (c in courses) {
                if (c.weekday != wd || w !in c.weeks) continue
                val st = NWAFUTimetable.section(c.startSection, s) ?: continue
                val en = NWAFUTimetable.section(minOf(c.endSection, NWAFUTimetable.SECTION_COUNT), s) ?: continue
                result.add(
                    Occurrence(
                        course = c,
                        start = day.atStartOfDay().plusMinutes(st.start.toLong()),
                        end = day.atStartOfDay().plusMinutes(en.end.toLong()),
                        season = s
                    )
                )
            }
        }
        return result.sortedBy { it.start }
    }

    fun importCourses(existing: List<Course>, incoming: List<Course>, replace: Boolean): List<Course> {
        val base = if (replace) mutableListOf() else existing.toMutableList()
        val colorMap = mutableMapOf<String, Int>()
        for (c in base) {
            if (c.name !in colorMap) colorMap[c.name] = c.colorIndex
        }
        var next = (colorMap.values.maxOrNull() ?: -1) + 1
        for (c in incoming) {
            val idx = colorMap[c.name] ?: next.also {
                colorMap[c.name] = it
                next += 1
            }
            base.add(c.copy(colorIndex = idx))
        }
        return base
    }

    fun applyColor(courses: List<Course>, source: Course): List<Course> =
        courses.map {
            if (it.name == source.name) it.copy(colorIndex = source.colorIndex, customColorHex = source.customColorHex)
            else it
        }

    fun reassignColors(courses: List<Course>): List<Course> {
        val map = mutableMapOf<String, Int>()
        return courses.map { c ->
            val idx = map.getOrPut(c.name) { map.size }
            c.copy(colorIndex = idx, customColorHex = null)
        }
    }

    fun isFree(courses: List<Course>, weekday: Int, start: Int, end: Int, week: Int, excludingId: String): Boolean =
        courses.none {
            it.id != excludingId &&
                it.weekday == weekday &&
                week in it.weeks &&
                it.startSection <= end &&
                start <= it.endSection
        }

    fun move(
        courses: List<Course>,
        course: Course,
        week: Int,
        toWeekday: Int,
        toStart: Int,
        scope: MoveScope
    ): List<Course> {
        val idx = courses.indexOfFirst { it.id == course.id }
        if (idx < 0) return courses
        val list = courses.toMutableList()
        val source = list[idx]
        val dur = source.endSection - source.startSection

        fun place(x: Course): Course {
            var ow = x.originalWeekday
            var os = x.originalStart
            var oe = x.originalEnd
            if (ow == null && scope != MoveScope.ALL_WEEKS) {
                ow = x.weekday
                os = x.startSection
                oe = x.endSection
            }
            var updated = x.copy(
                weekday = toWeekday,
                startSection = toStart,
                endSection = toStart + dur,
                originalWeekday = ow,
                originalStart = os,
                originalEnd = oe
            )
            if (updated.originalWeekday == updated.weekday && updated.originalStart == updated.startSection) {
                updated = updated.copy(originalWeekday = null, originalStart = null, originalEnd = null)
            }
            return updated
        }

        val moved = when (scope) {
            MoveScope.ALL_WEEKS -> source.weeks
            MoveScope.THIS_WEEK -> if (week in source.weeks) listOf(week) else emptyList()
            MoveScope.FROM_THIS_WEEK -> source.weeks.filter { it >= week }
        }
        if (moved.isEmpty()) return courses
        val remaining = source.weeks.filter { it !in moved }

        if (remaining.isEmpty()) {
            list[idx] = place(source)
        } else {
            list[idx] = source.copy(weeks = remaining)
            val copy = place(
                source.copy(
                    id = UUID.randomUUID().toString(),
                    weeks = moved,
                    adjustedFromID = if (source.adjustedFromID == null && !source.isAdjusted) source.id else source.adjustedFromID
                )
            )
            list.add(copy)
        }
        return consolidate(list)
    }

    fun undoAdjustment(courses: List<Course>, c: Course): List<Course> {
        val w = c.originalWeekday ?: return courses
        val s = c.originalStart ?: return courses
        return move(courses, c, week = 0, toWeekday = w, toStart = s, scope = MoveScope.ALL_WEEKS)
    }

    private fun consolidate(list: List<Course>): List<Course> {
        val result = list.toMutableList()
        for (x in list) {
            if (x.adjustedFromID != null && !x.isAdjusted) {
                val si = result.indexOfFirst {
                    it.id == x.adjustedFromID &&
                        it.weekday == x.weekday &&
                        it.startSection == x.startSection &&
                        it.endSection == x.endSection
                }
                if (si >= 0) {
                    val parent = result[si]
                    result[si] = parent.copy(weeks = (parent.weeks + x.weeks).distinct().sorted())
                    result.removeAll { it.id == x.id }
                }
            }
        }
        return result
    }

    fun exportJSON(courses: List<Course>): String =
        runCatching { prettyJson.encodeToString(courses) }.getOrElse { "[]" }

    fun decodeExportedCourses(raw: String): List<Course>? =
        runCatching { json.decodeFromString<List<Course>>(raw) }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun demoSnapshot(today: LocalDate = LocalDate.now()): ScheduleSnapshot {
        val monday = today.mondayOfWeek()
        val settings = AppSettings(
            semesterStartIso = monday.minusWeeks(15).toString(),
            totalWeeks = 18
        )
        val all = (1..18).toList()
        val odd = (1..17 step 2).toList()
        data class Row(val name: String, val loc: String, val teacher: String, val wd: Int, val s: Int, val e: Int, val w: List<Int>)
        val rows = listOf(
            Row("高等数学A2", "教三南403", "张老师", 1, 1, 2, all),
            Row("大学英语2", "教一416", "李老师", 1, 3, 4, all),
            Row("大学物理B1", "教三南202", "王老师", 3, 1, 2, all),
            Row("高等数学A2", "教三南403", "张老师", 3, 3, 4, all),
            Row("高等数学A2", "教三南403", "张老师", 5, 1, 2, all),
            Row("大学物理B1", "教三南202", "王老师", 5, 3, 4, all),
            Row("思想道德与法治", "教一501", "赵老师", 2, 5, 6, all),
            Row("C语言程序设计", "教二615", "陈老师", 4, 5, 6, all),
            Row("形势与政策", "教二207", "周老师", 3, 5, 6, odd),
            Row("线性代数", "教一102", "孙老师", 5, 5, 6, all),
            Row("C语言程序设计", "教二615", "陈老师", 2, 7, 8, all),
            Row("中国近现代史纲要", "教一501", "吴老师", 3, 7, 8, all),
            Row("线性代数", "教一102", "孙老师", 4, 7, 8, all),
            Row("体育2", "北区体育场", "郑老师", 1, 9, 10, all),
            Row("大学生心理健康", "教三北101", "冯老师", 4, 9, 10, (1..8).toList()),
            Row("农业概论", "教三南304", "钱老师", 7, 1, 3, (1..8).toList())
        )
        val colorMap = mutableMapOf<String, Int>()
        var courses = rows.map { r ->
            val idx = colorMap.getOrPut(r.name) { colorMap.size }
            Course(
                name = r.name, teacher = r.teacher, location = r.loc,
                weekday = r.wd, startSection = r.s, endSection = r.e, weeks = r.w, colorIndex = idx
            )
        }
        courses.firstOrNull { it.name == "线性代数" && it.weekday == 5 }?.let { la ->
            courses = move(courses, la, week = 16, toWeekday = 6, toStart = 3, scope = MoveScope.THIS_WEEK)
        }
        return ScheduleSnapshot(courses, settings)
    }
}
