package com.nwafu.schedule

import com.nwafu.schedule.importdata.CourseImportParser
import com.nwafu.schedule.model.*
import com.nwafu.schedule.store.MoveScope
import com.nwafu.schedule.store.ScheduleEngine
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ParserAndStoreTest {

    @Test
    fun testWeeksText() {
        assertEquals((1..16).toList(), CourseImportParser.parseWeeks("1-16周"))
        assertEquals(listOf(1, 3, 5, 7, 9, 11, 13, 15), CourseImportParser.parseWeeks("1-15周(单)"))
        assertEquals(listOf(2, 4, 6, 8), CourseImportParser.parseWeeks("2-8双周"))
        assertEquals(listOf(1, 2, 3, 4, 6, 9, 10), CourseImportParser.parseWeeks("1-4周,6周,9-10周"))
        assertEquals((1..8).toList(), CourseImportParser.parseWeeks("1-8周[1-2节]"))
    }

    @Test
    fun testWeeksBitString() {
        assertEquals(listOf(2, 3), CourseImportParser.parseWeeks("0110000000000000"))
    }

    @Test
    fun testEMAPJSON() {
        val json = """
            {"code":"0","datas":{"xskcb":{"rows":[
              {"KCM":"高等数学","SKJS":"张三","JASMC":"三号教学楼301","SKXQ":1,"KSJC":1,"JSJC":2,"SKZC":"1111111111111111000000","ZCMC":"1-16周"},
              {"KCM":"大学物理","SKJS":"李四","JASMC":"N2-101","SKXQ":"3","KSJC":"5","JSJC":"6","SKZC":"","ZCMC":"1-15周(单)"}
            ]}}}
        """.trimIndent()
        val list = CourseImportParser.parseJSONText(json)
        assertEquals(2, list.size)
        assertEquals("高等数学", list[0].name)
        assertEquals((1..16).toList(), list[0].weeks)
        assertEquals(3, list[1].weekday)
        assertEquals(5, list[1].startSection)
        assertEquals(1, list[1].weeks.first())
        assertEquals(8, list[1].weeks.size)
    }

    @Test
    fun testZhengfangJSON() {
        val json = """{"kbList":[{"kcmc":"大学英语","xm":"王五","cdmc":"教一-205","xqj":"2","jcs":"3-4","zcd":"1-16周"}]}"""
        val list = CourseImportParser.parseJSONText(json)
        assertEquals(1, list.size)
        assertEquals(2, list[0].weekday)
        assertEquals(3, list[0].startSection)
        assertEquals(4, list[0].endSection)
        assertEquals("王五", list[0].teacher)
    }

    @Test
    fun testCellText() {
        val list = CourseImportParser.parseCellText("高等数学\n1-16周\n三号教学楼301\n张三", day = 1, start = 1, end = 2)
        assertEquals(1, list.size)
        assertEquals("三号教学楼301", list[0].location)
        assertEquals("张三", list[0].teacher)
        assertEquals((1..16).toList(), list[0].weeks)
    }

    @Test
    fun testSeasonSwitch() {
        val s = AppSettings(seasonMode = SeasonMode.auto)
        assertEquals(Season.winter, SeasonResolver.season(LocalDate.of(2027, 4, 30), s))
        assertEquals(Season.summer, SeasonResolver.season(LocalDate.of(2027, 5, 1), s))
        assertEquals(Season.summer, SeasonResolver.season(LocalDate.of(2027, 9, 30), s))
        assertEquals(Season.winter, SeasonResolver.season(LocalDate.of(2027, 10, 1), s))
        assertEquals(Season.winter, SeasonResolver.season(LocalDate.of(2027, 12, 20), s))
        val next = SeasonResolver.nextSwitch(LocalDate.of(2027, 12, 20), s)
        assertEquals(Season.summer, next?.season)
        assertEquals(LocalDate.of(2028, 5, 1), next?.date)
    }

    @Test
    fun testTimetable() {
        assertEquals("14:00", NWAFUTimetable.section(5, Season.winter)?.startText)
        assertEquals("14:30", NWAFUTimetable.section(5, Season.summer)?.startText)
        assertEquals("08:00", NWAFUTimetable.section(1, Season.summer)?.startText)
    }

    @Test
    fun testMoveThisWeekAndUndo() {
        val initial = listOf(Course(name = "A", weekday = 1, startSection = 1, endSection = 2, weeks = (1..16).toList()))
        val afterMove = ScheduleEngine.move(initial, initial[0], week = 5, toWeekday = 3, toStart = 5, scope = MoveScope.THIS_WEEK)
        assertEquals(2, afterMove.size)
        val moved = afterMove.firstOrNull { it.isAdjusted }
        assertNotNull(moved)
        assertEquals(listOf(5), moved!!.weeks)
        assertEquals(3, moved.weekday)
        assertEquals(5, moved.startSection)
        assertEquals(6, moved.endSection)
        assertFalse(afterMove.first { !it.isAdjusted }.weeks.contains(5))
        assertFalse(ScheduleEngine.isFree(afterMove, 3, 5, 6, 5, "other"))
        assertTrue(ScheduleEngine.isFree(afterMove, 1, 1, 2, 5, "other"))

        val afterUndo = ScheduleEngine.undoAdjustment(afterMove, moved)
        assertEquals(1, afterUndo.size)
        assertEquals((1..16).toList(), afterUndo[0].weeks)
        assertFalse(afterUndo[0].isAdjusted)
    }

    @Test
    fun testMoveAllWeeks() {
        val initial = listOf(Course(name = "B", weekday = 2, startSection = 3, endSection = 4, weeks = listOf(1, 2, 3)))
        val after = ScheduleEngine.move(initial, initial[0], week = 2, toWeekday = 4, toStart = 7, scope = MoveScope.ALL_WEEKS)
        assertEquals(1, after.size)
        assertEquals(4, after[0].weekday)
        assertEquals(7, after[0].startSection)
        assertFalse(after[0].isAdjusted)
    }

    @Test
    fun testExportImportRoundTrip() {
        val orig = listOf(
            Course(name = "高数", teacher = "张", location = "教三403", weekday = 1, startSection = 1, endSection = 2, weeks = listOf(1, 2, 3), customColorHex = "#FF3B30")
        )
        val text = ScheduleEngine.exportJSON(orig)
        val decoded = ScheduleEngine.decodeExportedCourses(text)
        assertNotNull(decoded)
        assertEquals(orig, decoded)
    }

    @Test
    fun testDecodeCollectResult() {
        val raw = "\"{\\\"url\\\":\\\"https://newehall.nwafu.edu.cn/kb\\\",\\\"cells\\\":[{\\\"day\\\":1,\\\"start\\\":1,\\\"end\\\":2,\\\"text\\\":\\\"高数\\\"}]}\""
        val payload = CourseImportParser.decodeCollectResult(raw)
        assertEquals("https://newehall.nwafu.edu.cn/kb", payload.url)
        assertEquals(1, payload.cells.size)
        assertEquals("高数", payload.cells[0].text)
    }
}
