package com.nwafu.schedule.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nwafu.schedule.model.*
import com.nwafu.schedule.store.CourseBlock
import com.nwafu.schedule.store.MoveScope
import com.nwafu.schedule.store.ScheduleEngine
import com.nwafu.schedule.store.ScheduleStore
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

object GridMetrics {
    val timeColumnWidth = 34.dp
    val rowHeight = 66.dp
    val blockGap = 4.dp
}

private data class PendingMove(
    val course: Course,
    val weekday: Int,
    val start: Int
)

private data class DropTarget(
    val col: Int,
    val weekday: Int,
    val start: Int,
    val end: Int,
    val valid: Boolean
)

@Composable
fun ScheduleScreen(
    store: ScheduleStore,
    onOpenImport: () -> Unit,
    onOpenToday: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEdit: (Course, Boolean) -> Unit,
    onOpenDetail: (List<String>) -> Unit
) {
    val snapshot by store.state.collectAsState()
    val courses = snapshot.courses
    val settings = snapshot.settings
    val today = LocalDate.now()
    val currentWeek = ScheduleEngine.week(today, settings)
    val clampedCurrentWeek = ScheduleEngine.clampedWeek(today, settings)

    var week by remember { mutableIntStateOf(clampedCurrentWeek) }
    var didInit by remember { mutableStateOf(false) }
    LaunchedEffect(clampedCurrentWeek) {
        if (!didInit) {
            week = clampedCurrentWeek
            didInit = true
        } else if (week > maxOf(1, settings.totalWeeks)) {
            week = maxOf(1, settings.totalWeeks)
        }
    }

    var isDraggingCourse by remember { mutableStateOf(false) }
    var swipeAccumX by remember { mutableFloatStateOf(0f) }

    fun changeWeek(delta: Int) {
        week = (week + delta).coerceIn(1, maxOf(1, settings.totalWeeks))
    }

    fun blankCourse(): Course = Course(
        name = "",
        weekday = 1,
        startSection = 1,
        endSection = 2,
        weeks = (1..maxOf(1, settings.totalWeeks)).toList(),
        colorIndex = courses.size
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .pointerInput(isDraggingCourse, settings.totalWeeks) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeAccumX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        if (!isDraggingCourse) swipeAccumX += dragAmount
                    },
                    onDragEnd = {
                        if (!isDraggingCourse && abs(swipeAccumX) > 100f) {
                            changeWeek(if (swipeAccumX < 0) 1 else -1)
                        }
                        swipeAccumX = 0f
                    },
                    onDragCancel = { swipeAccumX = 0f }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp)
        ) {
            TopBar(
                today = today,
                week = week,
                currentWeek = currentWeek,
                totalWeeks = settings.totalWeeks,
                onGoToday = { week = clampedCurrentWeek },
                onSelectWeek = { week = it }
            )
            WeekdayHeader(
                week = week,
                settings = settings,
                today = today,
                modifier = Modifier.padding(top = 6.dp)
            )
            val scrollState = rememberScrollState()
            Box(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState, enabled = !isDraggingCourse)
                        .padding(top = 4.dp, bottom = 90.dp)
                ) {
                    ScheduleGrid(
                        courses = courses,
                        settings = settings,
                        week = week,
                        today = today,
                        onDraggingChange = { isDraggingCourse = it },
                        onSelect = { list -> onOpenDetail(list.map { it.id }) },
                        onMoveCourse = { course, wd, start, scope ->
                            store.move(course, week, wd, start, scope)
                        }
                    )
                }

                if (courses.isEmpty()) {
                    EmptyScheduleView(
                        onImport = onOpenImport,
                        onAdd = { onOpenEdit(blankCourse(), true) },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(bottom = 60.dp)
                    )
                }
            }
        }

        // 底部悬浮胶囊栏：添加 / 今日 / 设置
        FloatingBar(
            onImport = onOpenImport,
            onManualAdd = { onOpenEdit(blankCourse(), true) },
            onToday = onOpenToday,
            onSettings = onOpenSettings,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
    }
}

@Composable
private fun TopBar(
    today: LocalDate,
    week: Int,
    currentWeek: Int,
    totalWeeks: Int,
    onGoToday: () -> Unit,
    onSelectWeek: (Int) -> Unit
) {
    var weekMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${today.monthValue}月${today.dayOfMonth}日",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 6.dp)
        )
        Spacer(modifier = Modifier.weight(1f))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onGoToday)
        ) {
            Text(
                text = "回到今天",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { weekMenuExpanded = true }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    val isCurrent = week == currentWeek
                    val labelColor = if (isCurrent) MaterialTheme.colorScheme.onSurface else Color(0xFFFF7300)
                    Text(
                        text = "第%02d周".format(week),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = labelColor
                    )
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = labelColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = weekMenuExpanded,
                onDismissRequest = { weekMenuExpanded = false },
                modifier = Modifier.heightIn(max = 360.dp)
            ) {
                for (w in 1..maxOf(1, totalWeeks)) {
                    DropdownMenuItem(
                        text = {
                            val label = if (w == currentWeek) "第%02d周（本周）".format(w) else "第%02d周".format(w)
                            Text(
                                text = label,
                                fontWeight = if (w == week) FontWeight.Bold else FontWeight.Normal,
                                color = if (w == week) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = {
                            weekMenuExpanded = false
                            onSelectWeek(w)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingBar(
    onImport: () -> Unit,
    onManualAdd: () -> Unit,
    onToday: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var addMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.shadow(12.dp, CircleShape),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                BarLabel("添加") { addMenuExpanded = true }
                DropdownMenu(
                    expanded = addMenuExpanded,
                    onDismissRequest = { addMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("从教务导入") },
                        leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                        onClick = {
                            addMenuExpanded = false
                            onImport()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("手动添加课程") },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
                        onClick = {
                            addMenuExpanded = false
                            onManualAdd()
                        }
                    )
                }
            }
            BarLabel("今日", onClick = onToday)
            BarLabel("设置", onClick = onSettings)
        }
    }
}

@Composable
private fun BarLabel(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp)
    )
}

@Composable
private fun WeekdayHeader(
    week: Int,
    settings: AppSettings,
    today: LocalDate,
    modifier: Modifier = Modifier
) {
    val days = if (settings.showWeekend) (1..7).toList() else (1..5).toList()
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(modifier = Modifier.width(GridMetrics.timeColumnWidth))
        for (d in days) {
            val date = ScheduleEngine.date(week, d, settings)
            val isToday = date == today
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = Weekday.shortChar(d),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GridMetrics.blockGap / 2)
                        .height(26.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (isToday) TodayRed else MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${date.dayOfMonth}",
                        fontSize = 15.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        color = if (isToday) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleGrid(
    courses: List<Course>,
    settings: AppSettings,
    week: Int,
    today: LocalDate,
    onDraggingChange: (Boolean) -> Unit,
    onSelect: (List<Course>) -> Unit,
    onMoveCourse: (Course, Int, Int, MoveScope) -> Unit
) {
    val days = if (settings.showWeekend) (1..7).toList() else (1..5).toList()
    val times = ScheduleEngine.sectionTimes(week, settings, today)
    val blocks = remember(courses, week, settings.showOtherWeekCourses, days) {
        ScheduleEngine.blocks(courses, week, settings).filter { it.course.weekday in days }
    }

    val count = NWAFUTimetable.SECTION_COUNT
    val rowHDp = GridMetrics.rowHeight
    val timeWDp = GridMetrics.timeColumnWidth
    val gapDp = GridMetrics.blockGap
    val density = LocalDensity.current
    val view = LocalView.current

    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var lastTargetKey by remember { mutableStateOf("") }
    var pendingMove by remember { mutableStateOf<PendingMove?>(null) }
    var conflictMessage by remember { mutableStateOf<String?>(null) }

    val rowHPx = with(density) { rowHDp.toPx() }
    val timeWPx = with(density) { timeWDp.toPx() }
    val gapPx = with(density) { gapDp.toPx() }

    fun computeTarget(b: CourseBlock, offset: Offset, colWPx: Float): DropTarget? {
        val col = days.indexOf(b.course.weekday)
        if (col < 0 || colWPx <= 0f) return null
        val dur = maxOf(0, minOf(b.course.endSection, count) - b.course.startSection)
        val newCol = (col + (offset.x / colWPx).roundToInt()).coerceIn(0, days.size - 1)
        val newStart = (b.start + (offset.y / rowHPx).roundToInt()).coerceIn(1, count - dur)
        val wd = days[newCol]
        val valid = ScheduleEngine.isFree(courses, wd, newStart, newStart + dur, week, b.course.id)
        return DropTarget(newCol, wd, newStart, newStart + dur, valid)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHDp * count)
    ) {
        val totalWPx = with(density) { maxWidth.toPx() }
        val colWPx = (totalWPx - timeWPx) / days.size
        val colWDp = with(density) { colWPx.toDp() }

        // 左侧节次与作息时间列
        for (s in times) {
            Column(
                modifier = Modifier
                    .offset(y = rowHDp * (s.index - 1))
                    .width(timeWDp)
                    .height(rowHDp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "${s.index}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = s.startText,
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                )
                Text(
                    text = s.endText,
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                )
            }
        }

        // 拖动目标虚线框
        val draggedBlock = dragId?.let { id -> blocks.firstOrNull { it.id == id } }
        val activeTarget = draggedBlock?.let { computeTarget(it, dragOffset, colWPx) }
        if (draggedBlock != null && activeTarget != null) {
            val tint = if (activeTarget.valid) draggedBlock.course.composeColor else Color(0xFFFF3B30)
            val targetW = colWDp - gapDp
            val targetH = rowHDp * (activeTarget.end - activeTarget.start + 1) - gapDp
            Box(
                modifier = Modifier
                    .offset(
                        x = timeWDp + colWDp * activeTarget.col + gapDp / 2,
                        y = rowHDp * (activeTarget.start - 1) + gapDp / 2
                    )
                    .size(targetW, targetH)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val radius = CornerRadius(9.dp.toPx(), 9.dp.toPx())
                    drawRoundRect(color = tint.copy(alpha = 0.15f), cornerRadius = radius)
                    drawRoundRect(
                        color = tint,
                        cornerRadius = radius,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                        )
                    )
                }
            }
        }

        // 课程块
        val latestCourses by rememberUpdatedState(courses)
        val latestDays by rememberUpdatedState(days)
        val latestWeek by rememberUpdatedState(week)

        for (b in blocks) {
            val col = days.indexOf(b.course.weekday)
            if (col < 0) continue
            val dragging = dragId == b.id
            val baseXPx = timeWPx + col * colWPx + gapPx / 2f
            val baseYPx = (b.start - 1) * rowHPx + gapPx / 2f
            val blockW = colWDp - gapDp
            val blockH = rowHDp * (b.end - b.start + 1) - gapDp

            val dragModifier = if (b.isCurrentWeek) {
                Modifier.pointerInput(b.id, colWPx) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            dragId = b.id
                            dragOffset = Offset.Zero
                            lastTargetKey = ""
                            onDraggingChange(true)
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            dragOffset += amount
                            val curDays = latestDays
                            val cIdx = curDays.indexOf(b.course.weekday)
                            if (cIdx >= 0 && colWPx > 0f) {
                                val dur = maxOf(0, minOf(b.course.endSection, count) - b.course.startSection)
                                val nc = (cIdx + (dragOffset.x / colWPx).roundToInt()).coerceIn(0, curDays.size - 1)
                                val ns = (b.start + (dragOffset.y / rowHPx).roundToInt()).coerceIn(1, count - dur)
                                val key = "$nc-$ns"
                                if (key != lastTargetKey) {
                                    if (lastTargetKey.isNotEmpty()) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                    lastTargetKey = key
                                }
                            }
                        },
                        onDragEnd = {
                            val finalOffset = dragOffset
                            val curDays = latestDays
                            val cIdx = curDays.indexOf(b.course.weekday)
                            val dur = maxOf(0, minOf(b.course.endSection, count) - b.course.startSection)
                            val target = if (cIdx >= 0 && colWPx > 0f) {
                                val nc = (cIdx + (finalOffset.x / colWPx).roundToInt()).coerceIn(0, curDays.size - 1)
                                val ns = (b.start + (finalOffset.y / rowHPx).roundToInt()).coerceIn(1, count - dur)
                                val wd = curDays[nc]
                                val valid = ScheduleEngine.isFree(
                                    latestCourses, wd, ns, ns + dur, latestWeek, b.course.id
                                )
                                DropTarget(nc, wd, ns, ns + dur, valid)
                            } else null

                            dragId = null
                            dragOffset = Offset.Zero
                            onDraggingChange(false)

                            if (target != null && (target.weekday != b.course.weekday || target.start != b.course.startSection)) {
                                if (target.valid) {
                                    pendingMove = PendingMove(b.course, target.weekday, target.start)
                                } else {
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    conflictMessage = "${Weekday.name(target.weekday)} 第${target.start}-${target.end}节 本周已有课程，请拖到空白的位置。"
                                }
                            }
                        },
                        onDragCancel = {
                            dragId = null
                            dragOffset = Offset.Zero
                            onDraggingChange(false)
                        }
                    )
                }
            } else Modifier

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (baseXPx + if (dragging) dragOffset.x else 0f).roundToInt(),
                            y = (baseYPx + if (dragging) dragOffset.y else 0f).roundToInt()
                        )
                    }
                    .size(blockW, blockH)
                    .zIndex(if (dragging) 10f else 0f)
                    .graphicsLayer {
                        val sc = if (dragging) 1.06f else 1f
                        scaleX = sc
                        scaleY = sc
                        shadowElevation = if (dragging) 20f else 0f
                        shape = RoundedCornerShape(9.dp)
                    }
                    .then(dragModifier)
                    .clickable { onSelect(b.all) }
            ) {
                CourseBlockCard(
                    block = b,
                    fontSize = settings.courseFontSize,
                    otherWeekOpacity = settings.otherWeekOpacity,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    // 调课范围确认弹窗
    pendingMove?.let { m ->
        val endSec = m.start + m.course.endSection - m.course.startSection
        val rangeLabel = if (m.start == endSec) "第${m.start}节" else "第${m.start}-${endSec}节"
        AlertDialog(
            onDismissRequest = { pendingMove = null },
            title = { Text("将「${m.course.name}」调到 ${Weekday.name(m.weekday)} $rangeLabel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "调课只修改本机课表，可在课程详情里「撤销调课」恢复原时间。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (m.course.weeks.size > 1) {
                        Button(
                            onClick = {
                                onMoveCourse(m.course, m.weekday, m.start, MoveScope.THIS_WEEK)
                                pendingMove = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("仅第${week}周（临时调课）") }

                        if (m.course.weeks.any { it > week }) {
                            FilledTonalButton(
                                onClick = {
                                    onMoveCourse(m.course, m.weekday, m.start, MoveScope.FROM_THIS_WEEK)
                                    pendingMove = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("第${week}周及以后") }
                        }

                        OutlinedButton(
                            onClick = {
                                onMoveCourse(m.course, m.weekday, m.start, MoveScope.ALL_WEEKS)
                                pendingMove = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("所有周（永久调整）") }
                    } else {
                        Button(
                            onClick = {
                                onMoveCourse(m.course, m.weekday, m.start, MoveScope.THIS_WEEK)
                                pendingMove = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("调到这里") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingMove = null }) { Text("取消") }
            }
        )
    }

    conflictMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { conflictMessage = null },
            title = { Text("无法调到这里") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { conflictMessage = null }) { Text("好") }
            }
        )
    }
}

/**
 * 课程块：教室放最上面并加粗，字号固定不自动缩小，超出直接省略；
 * 非本周保持原色但降低透明度，透明度较低时文字改用课程色。
 */
@Composable
fun CourseBlockCard(
    block: CourseBlock,
    fontSize: Int,
    otherWeekOpacity: Float,
    modifier: Modifier = Modifier
) {
    val c = block.course
    val active = block.isCurrentWeek
    val alpha = if (active) 1f else otherWeekOpacity
    val baseColor = c.composeColor
    val textColor = if (alpha >= 0.6f) Color.White else baseColor

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(9.dp))
                .background(baseColor.copy(alpha = alpha))
                .padding(horizontal = 3.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (c.location.isNotBlank()) {
                    Text(
                        text = c.location,
                        fontSize = fontSize.sp,
                        lineHeight = (fontSize + 2).sp,
                        fontWeight = FontWeight.Bold,
                        color = textColor,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = c.name,
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize + 2).sp,
                    fontWeight = FontWeight.Medium,
                    color = textColor,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!active) {
                    Text(
                        text = "非本周",
                        fontSize = maxOf(9, fontSize - 3).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                        maxLines = 1
                    )
                }
            }
        }

        // 左上角「调」徽章
        if (c.isAdjusted) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-3).dp, y = (-3).dp)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "调",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = baseColor,
                    lineHeight = 10.sp
                )
            }
        }

        // 右上角重叠数红点
        if (block.all.size > 1) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF3B30)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${block.all.size}",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    lineHeight = 10.sp
                )
            }
        }
    }
}

@Composable
private fun EmptyScheduleView(
    onImport: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.padding(horizontal = 32.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CalendarMonth,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("还没有课程", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "登录西农教务系统一键导入，\n或手动添加课程",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onImport,
                modifier = Modifier.width(220.dp)
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("从教务导入")
            }
            TextButton(onClick = onAdd) {
                Text("手动添加")
            }
        }
    }
}
