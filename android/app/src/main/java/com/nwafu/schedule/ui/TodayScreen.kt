package com.nwafu.schedule.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nwafu.schedule.model.*
import com.nwafu.schedule.store.Occurrence
import com.nwafu.schedule.store.ScheduleEngine
import com.nwafu.schedule.store.ScheduleStore
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val hhmmFmt = DateTimeFormatter.ofPattern("HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    store: ScheduleStore,
    onClose: () -> Unit
) {
    val snapshot by store.state.collectAsState()
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            now = LocalDateTime.now()
        }
    }

    val today = now.toLocalDate()
    val tomorrow = today.plusDays(1)
    val settings = snapshot.settings
    val season = ScheduleEngine.season(today, settings)
    val todayList = ScheduleEngine.occurrences(snapshot.courses, settings, today, 1)
    val tomorrowList = ScheduleEngine.occurrences(snapshot.courses, settings, tomorrow, 1)
    val week = ScheduleEngine.week(today, settings)
    val nextSwitch = SeasonResolver.nextSwitch(today, settings)

    val seasonDetail = when (settings.seasonMode) {
        SeasonMode.auto -> {
            val base = "夏令 ${settings.summerStartMonth}月${settings.summerStartDay}日起，冬令 ${settings.winterStartMonth}月${settings.winterStartDay}日起"
            if (nextSwitch != null) "$base\n下次切换：${formatCnDate(nextSwitch.date)} → ${nextSwitch.season.title}"
            else base
        }
        SeasonMode.summer, SeasonMode.winter -> "已在设置中固定作息，不会自动切换"
    }

    val weekText = when {
        week < 1 -> "未开学（距第1周还有 ${1 - week} 周）"
        week > settings.totalWeeks -> "第${week}周（已超出本学期）"
        else -> "第${week}周 / 共${settings.totalWeeks}周"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("今日") },
                actions = {
                    TextButton(onClick = onClose) { Text("完成", fontWeight = FontWeight.SemiBold) }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = if (season == Season.summer) Icons.Default.WbSunny else Icons.Default.AcUnit,
                                contentDescription = null,
                                tint = if (season == Season.summer) Color(0xFFFF9500) else Color(0xFF00BAD4),
                                modifier = Modifier.size(34.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("当前执行：${season.title}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    seasonDetail,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                        InfoRow("今天", "${today.monthValue}月${today.dayOfMonth}日 ${Weekday.name(today.isoWeekday())}")
                        HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                        InfoRow("教学周", weekText)
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("今天的课")
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        if (todayList.isEmpty()) {
                            Text(
                                "今天没有课 🎉",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                todayList.forEachIndexed { i, o ->
                                    OccurrenceRow(o, now)
                                    if (i < todayList.lastIndex) {
                                        HorizontalDivider(modifier = Modifier.padding(start = 28.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("明天的课（${ScheduleEngine.season(tomorrow, settings).title}）")
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        if (tomorrowList.isEmpty()) {
                            Text(
                                "明天没有课",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                tomorrowList.forEachIndexed { i, o ->
                                    OccurrenceRow(o, now)
                                    if (i < tomorrowList.lastIndex) {
                                        HorizontalDivider(modifier = Modifier.padding(start = 28.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OccurrenceRow(occurrence: Occurrence, now: LocalDateTime) {
    val c = occurrence.course
    val status: String
    val statusColor: Color
    when {
        !now.isBefore(occurrence.end) -> {
            status = "已结束"
            statusColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
        !now.isBefore(occurrence.start) -> {
            status = "上课中"
            statusColor = Color(0xFF33C759)
        }
        else -> {
            val mins = ChronoUnit.MINUTES.between(now, occurrence.start)
            status = when {
                mins < 60 -> "${mins}分钟后"
                now.toLocalDate() == occurrence.start.toLocalDate() -> "${mins / 60}小时后"
                else -> ""
            }
            statusColor = Color(0xFFFF7300)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(5.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(3.dp))
                .background(c.composeColor)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (status.isNotEmpty()) {
                    Text(status, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = statusColor)
                }
            }
            Text(
                "${occurrence.start.format(hhmmFmt)}-${occurrence.end.format(hhmmFmt)} · ${c.sectionText}",
                fontSize = 14.sp
            )
            val meta = listOf(c.location, c.teacher).filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(meta, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
