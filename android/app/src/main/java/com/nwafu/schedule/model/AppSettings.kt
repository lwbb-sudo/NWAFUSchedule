package com.nwafu.schedule.model

import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data class AppSettings(
    /** 第一周周一，ISO 格式 yyyy-MM-dd */
    val semesterStartIso: String = LocalDate.now().mondayOfWeek().toString(),
    val totalWeeks: Int = 20,
    val seasonMode: SeasonMode = SeasonMode.auto,
    val summerStartMonth: Int = 5,
    val summerStartDay: Int = 1,
    val winterStartMonth: Int = 10,
    val winterStartDay: Int = 1,
    val showWeekend: Boolean = true,
    val showOtherWeekCourses: Boolean = true,
    val remindersEnabled: Boolean = false,
    val reminderMinutesBefore: Int = 15,
    val seasonSwitchNotice: Boolean = true,
    /** 课程块字号 */
    val courseFontSize: Int = 13,
    /** 非本周课程的颜色不透明度 */
    val otherWeekOpacity: Float = 0.35f,
    /** 教务导入默认入口 */
    val jwHomeURL: String = DEFAULT_JW_URL,
    val jwTipSeen: Boolean = false
) {
    val semesterStart: LocalDate
        get() = runCatching { LocalDate.parse(semesterStartIso) }
            .getOrElse { LocalDate.now().mondayOfWeek() }
            .mondayOfWeek()

    fun withSemesterStart(date: LocalDate): AppSettings =
        copy(semesterStartIso = date.mondayOfWeek().toString())

    companion object {
        const val DEFAULT_JW_URL = "https://newehall.nwafu.edu.cn"
    }
}
