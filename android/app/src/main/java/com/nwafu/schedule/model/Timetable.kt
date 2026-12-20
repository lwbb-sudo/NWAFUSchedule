package com.nwafu.schedule.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Serializable
enum class Season {
    summer, winter;

    val title: String
        get() = if (this == summer) "夏令作息" else "冬令作息"
}

@Serializable
enum class SeasonMode {
    auto, summer, winter;

    val title: String
        get() = when (this) {
            auto -> "按日期自动切换"
            summer -> "固定夏令作息"
            winter -> "固定冬令作息"
        }
}

data class SectionTime(
    val index: Int,
    /** 距当天 0 点的分钟数 */
    val start: Int,
    val end: Int
) {
    val startText: String get() = format(start)
    val endText: String get() = format(end)
    val rangeText: String get() = "$startText-$endText"

    companion object {
        fun format(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)
    }
}

/**
 * 数据来源：西北农林科技大学教务处《作息时间表》
 * 冬令、夏令上午时间一致；夏令下午、晚上整体推迟 30 分钟。
 */
object NWAFUTimetable {
    const val SECTION_COUNT = 11

    val winter: List<SectionTime> = make(
        listOf(
            "08:00" to "08:45", "08:55" to "09:40", "10:10" to "10:55", "11:05" to "11:50",
            "14:00" to "14:45", "14:55" to "15:40", "16:00" to "16:45", "16:55" to "17:40",
            "19:00" to "19:45", "19:50" to "20:35", "20:40" to "21:25"
        )
    )

    val summer: List<SectionTime> = make(
        listOf(
            "08:00" to "08:45", "08:55" to "09:40", "10:10" to "10:55", "11:05" to "11:50",
            "14:30" to "15:15", "15:25" to "16:10", "16:30" to "17:15", "17:25" to "18:10",
            "19:30" to "20:15", "20:20" to "21:05", "21:10" to "21:55"
        )
    )

    fun sections(season: Season): List<SectionTime> = if (season == Season.summer) summer else winter

    fun section(index: Int, season: Season): SectionTime? {
        val list = sections(season)
        return list.getOrNull(index - 1)
    }

    private fun make(pairs: List<Pair<String, String>>): List<SectionTime> =
        pairs.mapIndexed { i, (s, e) -> SectionTime(i + 1, minutes(s), minutes(e)) }

    private fun minutes(s: String): Int {
        val parts = s.split(":").map { it.toInt() }
        return parts[0] * 60 + parts[1]
    }
}

data class SeasonSwitchInfo(val date: LocalDate, val season: Season)

/** 根据日期决定执行哪套作息（默认：5月1日起夏令，10月1日起冬令） */
object SeasonResolver {
    fun season(on: LocalDate, settings: AppSettings): Season = when (settings.seasonMode) {
        SeasonMode.summer -> Season.summer
        SeasonMode.winter -> Season.winter
        SeasonMode.auto -> {
            val md = on.monthValue * 100 + on.dayOfMonth
            val s = settings.summerStartMonth * 100 + settings.summerStartDay
            val w = settings.winterStartMonth * 100 + settings.winterStartDay
            if (s < w) {
                if (md in s until w) Season.summer else Season.winter
            } else {
                if (md >= s || md < w) Season.summer else Season.winter
            }
        }
    }

    fun nextSwitch(after: LocalDate, settings: AppSettings): SeasonSwitchInfo? {
        if (settings.seasonMode != SeasonMode.auto) return null
        val year = after.year
        val candidates = mutableListOf<SeasonSwitchInfo>()
        for (y in listOf(year, year + 1)) {
            safeDate(y, settings.summerStartMonth, settings.summerStartDay)?.let {
                candidates.add(SeasonSwitchInfo(it, Season.summer))
            }
            safeDate(y, settings.winterStartMonth, settings.winterStartDay)?.let {
                candidates.add(SeasonSwitchInfo(it, Season.winter))
            }
        }
        return candidates.filter { it.date.isAfter(after) }.minByOrNull { it.date }
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate? {
        val m = month.coerceIn(1, 12)
        val first = LocalDate.of(year, m, 1)
        val d = day.coerceIn(1, first.lengthOfMonth())
        return LocalDate.of(year, m, d)
    }
}

fun LocalDate.mondayOfWeek(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** 1 = 周一 ... 7 = 周日 */
fun LocalDate.isoWeekday(): Int = dayOfWeek.value
