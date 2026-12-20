package com.nwafu.schedule.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class Course(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val teacher: String = "",
    val location: String = "",
    /** 1 = 周一 ... 7 = 周日 */
    val weekday: Int,
    val startSection: Int,
    val endSection: Int,
    val weeks: List<Int>,
    val colorIndex: Int = 0,
    /** 用户用调色盘自选的颜色（如 "#FF3B30"），为空时使用预设配色 */
    val customColorHex: String? = null,
    /** 调课：拆分出来的课程记录来源课程 */
    val adjustedFromID: String? = null,
    /** 调课前的原始时间（有值表示这门课被手动调过） */
    val originalWeekday: Int? = null,
    val originalStart: Int? = null,
    val originalEnd: Int? = null
) {
    val isAdjusted: Boolean get() = originalWeekday != null

    val originalTimeText: String?
        get() {
            val w = originalWeekday ?: return null
            val s = originalStart ?: return null
            val e = originalEnd ?: s
            val sec = if (s == e) "第${s}节" else "第${s}-${e}节"
            return "${Weekday.name(w)} $sec"
        }

    val sectionText: String
        get() = if (startSection == endSection) "第${startSection}节" else "第${startSection}-${endSection}节"

    val weekdayText: String get() = Weekday.name(weekday)
    val weeksText: String get() = WeekFormatter.describe(weeks)

    val colorArgb: Long
        get() = customColorHex?.let { CoursePalette.parseHex(it) } ?: CoursePalette.argb(colorIndex)

    fun overlaps(other: Course): Boolean =
        weekday == other.weekday && startSection <= other.endSection && other.startSection <= endSection
}

object Weekday {
    val names = listOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val shortChars = listOf("", "一", "二", "三", "四", "五", "六", "日")
    val longNames = listOf("", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")

    fun name(d: Int): String = names.getOrElse(d) { "?" }
    fun shortChar(d: Int): String = shortChars.getOrElse(d) { "?" }
    fun longName(d: Int): String = longNames.getOrElse(d) { "?" }
}

object WeekFormatter {
    fun describe(weeks: List<Int>): String {
        val w = weeks.distinct().sorted()
        if (w.isEmpty()) return "无"
        val first = w.first()
        val last = w.last()
        if (w.size >= 3) {
            val allOdd = w.all { it % 2 == 1 }
            val allEven = w.all { it % 2 == 0 }
            if ((allOdd || allEven) && w.zipWithNext().all { (a, b) -> b - a == 2 }) {
                return "$first-$last${if (allOdd) "单" else "双"}周"
            }
        }
        val parts = mutableListOf<String>()
        var s = first
        var p = first
        for (x in w.drop(1)) {
            if (x == p + 1) {
                p = x
            } else {
                parts.add(if (s == p) "$s" else "$s-$p")
                s = x
                p = x
            }
        }
        parts.add(if (s == p) "$s" else "$s-$p")
        return parts.joinToString(",") + "周"
    }
}

object CoursePalette {
    // 与 iOS 版完全一致的 14 种鲜艳、高饱和配色
    val colorsArgb: List<Long> = listOf(
        0xFF007AFFL, // 亮蓝
        0xFFFF3B30L, // 正红
        0xFF33C759L, // 翠绿
        0xFFB052DEL, // 紫
        0xFFFF7300L, // 橙
        0xFF00BAD4L, // 青
        0xFFFF2E87L, // 玫红
        0xFF5957D6L, // 靛蓝
        0xFF00B38CL, // 碧绿
        0xFFF054ABL, // 粉
        0xFF3399FFL, // 天蓝
        0xFFD926D9L, // 品红
        0xFFF24D40L, // 珊瑚红
        0xFF66BF0DL  // 草绿
    )

    fun argb(index: Int): Long {
        val n = colorsArgb.size
        return colorsArgb[((index % n) + n) % n]
    }

    fun parseHex(hex: String): Long? {
        var s = hex.trim().uppercase()
        if (s.startsWith("#")) s = s.substring(1)
        if (s.length != 6) return null
        val rgb = s.toLongOrNull(16) ?: return null
        return 0xFF000000L or rgb
    }

    fun toHex(argb: Long): String = "#%06X".format(argb and 0xFFFFFFL)
}
