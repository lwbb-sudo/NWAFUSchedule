package com.nwafu.schedule.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nwafu.schedule.model.Weekday
import com.nwafu.schedule.model.isoWeekday
import com.nwafu.schedule.model.mondayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor

private val cnDateFmt = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)

fun formatCnDate(d: LocalDate): String = d.format(cnDateFmt)

/**
 * 周次校准：选择「第几周 + 星期几 + 对应日期」，自动推算第一周周一。
 * 与 iOS 端 WeekCalibrator 完全一致。
 */
@Composable
fun WeekCalibrator(
    semesterStart: LocalDate,
    onSemesterStartChange: (LocalDate) -> Unit,
    maxWeeks: Int = 30
) {
    val context = LocalContext.current
    val safeMax = maxOf(1, maxWeeks)

    // 计算初始显示值：今天若在学期范围内，显示今天对应的第几周与日期
    val initialPair = remember(semesterStart, safeMax) {
        val start = semesterStart.mondayOfWeek()
        val today = LocalDate.now()
        val days = ChronoUnit.DAYS.between(start, today)
        val w = floor(days / 7.0).toInt() + 1
        if (w in 1..safeMax) w to today else 1 to start
    }

    var week by remember { mutableIntStateOf(initialPair.first) }
    var date by remember { mutableStateOf(initialPair.second) }

    // 如果外部把 semesterStart 改掉了（比如从外部重置），同步回来
    LaunchedEffect(semesterStart) {
        val computedStart = date.mondayOfWeek().minusWeeks((week - 1).toLong())
        if (computedStart != semesterStart.mondayOfWeek()) {
            val start = semesterStart.mondayOfWeek()
            val today = LocalDate.now()
            val days = ChronoUnit.DAYS.between(start, today)
            val w = floor(days / 7.0).toInt() + 1
            if (w in 1..safeMax) {
                week = w
                date = today
            } else {
                week = 1
                date = start
            }
        }
    }

    fun applyChange(newWeek: Int, newDate: LocalDate) {
        week = newWeek
        date = newDate
        val newStart = newDate.mondayOfWeek().minusWeeks((newWeek - 1).toLong())
        onSemesterStartChange(newStart)
    }

    var showWeekMenu by remember { mutableStateOf(false) }
    var showWeekdayMenu by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 第几周
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showWeekMenu = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("第几周", modifier = Modifier.weight(1f), fontSize = 15.sp)
            Box {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("第${week}周", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                    Icon(
                        Icons.Default.UnfoldMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = showWeekMenu,
                    onDismissRequest = { showWeekMenu = false },
                    modifier = Modifier.heightIn(max = 320.dp)
                ) {
                    for (w in 1..safeMax) {
                        DropdownMenuItem(
                            text = { Text("第${w}周") },
                            onClick = {
                                showWeekMenu = false
                                applyChange(w, date)
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

        // 星期几
        val currentWd = date.isoWeekday()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showWeekdayMenu = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("星期几", modifier = Modifier.weight(1f), fontSize = 15.sp)
            Box {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Weekday.longName(currentWd), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                    Icon(
                        Icons.Default.UnfoldMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = showWeekdayMenu, onDismissRequest = { showWeekdayMenu = false }) {
                    for (wd in 1..7) {
                        DropdownMenuItem(
                            text = { Text(Weekday.longName(wd)) },
                            onClick = {
                                showWeekdayMenu = false
                                val shifted = date.plusDays((wd - date.isoWeekday()).toLong())
                                applyChange(week, shifted)
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

        // 对应日期
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    DatePickerDialog(
                        context,
                        { _, y, m, d -> applyChange(week, LocalDate.of(y, m + 1, d)) },
                        date.year,
                        date.monthValue - 1,
                        date.dayOfMonth
                    ).show()
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("对应日期", modifier = Modifier.weight(1f), fontSize = 15.sp)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    formatCnDate(date),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    fontSize = 14.sp
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

        // 推算出第一周周一
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("推算出第一周周一", modifier = Modifier.weight(1f), fontSize = 15.sp)
            Text(
                formatCnDate(semesterStart.mondayOfWeek()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 15.sp
            )
        }
    }
}
