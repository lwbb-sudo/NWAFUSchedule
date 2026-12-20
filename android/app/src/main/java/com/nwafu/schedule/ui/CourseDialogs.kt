package com.nwafu.schedule.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nwafu.schedule.model.*
import com.nwafu.schedule.store.ScheduleEngine
import com.nwafu.schedule.store.ScheduleStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailScreen(
    store: ScheduleStore,
    courseIds: List<String>,
    onEdit: (Course) -> Unit,
    onClose: () -> Unit
) {
    val snapshot by store.state.collectAsState()
    val list = courseIds.mapNotNull { id -> snapshot.courses.firstOrNull { it.id == id } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (list.size > 1) "${list.size} 门课程" else "课程详情") },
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
            if (list.isEmpty()) {
                item { Text("课程已删除", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(list.size) { index ->
                val c = list[index]
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(c.composeColor)
                        )
                        Text(c.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (c.teacher.isNotBlank()) {
                                InfoRow("教师", c.teacher)
                                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            }
                            if (c.location.isNotBlank()) {
                                InfoRow("地点", c.location)
                                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            }
                            InfoRow("时间", "${c.weekdayText} ${c.sectionText}")
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            InfoRow("冬令作息", ScheduleEngine.timeRangeText(c, Season.winter))
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            InfoRow("夏令作息", ScheduleEngine.timeRangeText(c, Season.summer))
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            InfoRow("周次", c.weeksText)
                            c.originalTimeText?.let { orig ->
                                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                                InfoRow("已调课", "原定 $orig")
                                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                                Text(
                                    text = "撤销调课，恢复原时间",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            store.undoAdjustment(c)
                                            if (list.size <= 1) onClose()
                                        }
                                        .padding(16.dp)
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            Text(
                                text = "编辑",
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 15.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onEdit(c) }
                                    .padding(16.dp)
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            Text(
                                text = "删除",
                                color = Color(0xFFFF3B30),
                                fontSize = 15.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        store.delete(c)
                                        if (list.size <= 1) onClose()
                                    }
                                    .padding(16.dp)
                            )
                        }
                    }
                }
            }
            if (list.size > 1) {
                item {
                    Text(
                        "这些课程时间有重叠（可能是不同周次或冲突课程）。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item {
                Text(
                    "提示：在课表上长按课程块，可拖动到空白时间（老师临时调课时使用）。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseEditScreen(
    store: ScheduleStore,
    initialCourse: Course,
    isNew: Boolean,
    onClose: () -> Unit
) {
    val snapshot by store.state.collectAsState()
    var draft by remember(initialCourse.id) { mutableStateOf(initialCourse) }
    var showColorPickerDialog by remember { mutableStateOf(false) }
    val maxS = NWAFUTimetable.SECTION_COUNT
    val totalWeeks = maxOf(snapshot.settings.totalWeeks, draft.weeks.maxOrNull() ?: 0, 1)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "添加课程" else "编辑课程") },
                navigationIcon = {
                    TextButton(onClick = onClose) { Text("取消") }
                },
                actions = {
                    TextButton(
                        enabled = draft.name.trim().isNotEmpty() && draft.weeks.isNotEmpty(),
                        onClick = {
                            store.upsert(draft.copy(name = draft.name.trim()), syncColorToSameName = true)
                            onClose()
                        }
                    ) { Text("保存", fontWeight = FontWeight.Bold) }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SectionTitle("课程信息")
            OutlinedTextField(
                value = draft.name,
                onValueChange = { draft = draft.copy(name = it) },
                label = { Text("课程名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.teacher,
                onValueChange = { draft = draft.copy(teacher = it) },
                label = { Text("教师") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.location,
                onValueChange = { draft = draft.copy(location = it) },
                label = { Text("上课地点") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            SectionTitle("上课时间")
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    var wdMenu by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { wdMenu = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("星期", modifier = Modifier.weight(1f), fontSize = 15.sp)
                        Box {
                            Text(Weekday.name(draft.weekday), color = MaterialTheme.colorScheme.primary)
                            DropdownMenu(expanded = wdMenu, onDismissRequest = { wdMenu = false }) {
                                for (d in 1..7) {
                                    DropdownMenuItem(
                                        text = { Text(Weekday.name(d)) },
                                        onClick = {
                                            wdMenu = false
                                            draft = draft.copy(weekday = d)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    StepperRow(
                        label = "开始：第 ${draft.startSection} 节",
                        value = draft.startSection,
                        range = 1..maxS
                    ) { v ->
                        draft = draft.copy(startSection = v, endSection = maxOf(v, draft.endSection))
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    StepperRow(
                        label = "结束：第 ${draft.endSection} 节",
                        value = draft.endSection,
                        range = 1..maxS
                    ) { v ->
                        draft = draft.copy(endSection = v, startSection = minOf(v, draft.startSection))
                    }
                }
            }
            Text(
                text = "冬令 ${ScheduleEngine.timeRangeText(draft, Season.winter)}　夏令 ${ScheduleEngine.timeRangeText(draft, Season.summer)}",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SectionTitle("上课周次：${draft.weeksText}")
            WeekSelector(
                weeks = draft.weeks,
                total = totalWeeks,
                onChange = { draft = draft.copy(weeks = it) }
            )

            SectionTitle("颜色")
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val palette = CoursePalette.colorsArgb
                    palette.chunked(7).forEachIndexed { rowIdx, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            row.forEachIndexed { colIdx, argb ->
                                val idx = rowIdx * 7 + colIdx
                                val selected = draft.customColorHex == null &&
                                    ((draft.colorIndex % palette.size) + palette.size) % palette.size == idx
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .clickable {
                                            draft = draft.copy(colorIndex = idx, customColorHex = null)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showColorPickerDialog = true }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("调色盘自选颜色", modifier = Modifier.weight(1f), fontSize = 15.sp)
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(draft.composeColor)
                                .border(
                                    width = if (draft.customColorHex != null) 2.dp else 1.dp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }
            Text(
                "保存后，同名课程会使用同一个颜色。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showColorPickerDialog) {
        HsvColorPickerDialog(
            initialColor = draft.composeColor,
            onDismiss = { showColorPickerDialog = false },
            onConfirm = { picked ->
                val hex = CoursePalette.toHex(picked.toArgb().toLong() and 0xFFFFFFFFL)
                draft = draft.copy(customColorHex = hex)
                showColorPickerDialog = false
            }
        )
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun StepperRow(label: String, value: Int, range: IntRange, step: Int = 1, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 15.sp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalIconButton(
                onClick = { onChange((value - step).coerceIn(range)) },
                enabled = value - step >= range.first,
                modifier = Modifier.size(34.dp)
            ) { Icon(Icons.Default.Remove, contentDescription = "减少", modifier = Modifier.size(18.dp)) }
            FilledTonalIconButton(
                onClick = { onChange((value + step).coerceIn(range)) },
                enabled = value + step <= range.last,
                modifier = Modifier.size(34.dp)
            ) { Icon(Icons.Default.Add, contentDescription = "增加", modifier = Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun WeekSelector(weeks: List<Int>, total: Int, onChange: (List<Int>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onChange((1..total).toList()) },
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier.weight(1f)
            ) { Text("全部", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { onChange((1..total step 2).toList()) },
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier.weight(1f)
            ) { Text("单周", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { onChange((2..total step 2).toList()) },
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier.weight(1f)
            ) { Text("双周", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { onChange(emptyList()) },
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier.weight(1f)
            ) { Text("清空", fontSize = 12.sp) }
        }

        val allWeeks = (1..total).toList()
        allWeeks.chunked(6).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (w in row) {
                    val on = w in weeks
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                val next = if (on) weeks.filterNot { it == w } else (weeks + w).sorted()
                                onChange(next)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$w",
                            color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp
                        )
                    }
                }
                repeat(6 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun HsvColorPickerDialog(
    initialColor: Color,
    onDismiss: () -> Unit,
    onConfirm: (Color) -> Unit
) {
    val hsvInit = remember(initialColor) {
        val out = FloatArray(3)
        AndroidColor.colorToHSV(initialColor.toArgb(), out)
        out
    }
    var hue by remember { mutableFloatStateOf(hsvInit[0]) }
    var sat by remember { mutableFloatStateOf(hsvInit[1].coerceAtLeast(0.1f)) }
    var value by remember { mutableFloatStateOf(hsvInit[2].coerceAtLeast(0.2f)) }
    val preview = Color(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调色盘自选颜色") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(preview),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        CoursePalette.toHex(preview.toArgb().toLong() and 0xFFFFFFFFL),
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text("色相：${hue.toInt()}°", fontSize = 13.sp)
                Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..360f)
                Text("饱和度：${(sat * 100).toInt()}%", fontSize = 13.sp)
                Slider(value = sat, onValueChange = { sat = it }, valueRange = 0f..1f)
                Text("亮度：${(value * 100).toInt()}%", fontSize = 13.sp)
                Slider(value = value, onValueChange = { value = it }, valueRange = 0.15f..1f)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(preview) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
