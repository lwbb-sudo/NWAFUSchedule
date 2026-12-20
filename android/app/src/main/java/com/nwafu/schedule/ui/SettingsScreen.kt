package com.nwafu.schedule.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nwafu.schedule.BuildConfig
import com.nwafu.schedule.importdata.CourseImportParser
import com.nwafu.schedule.importdata.ImportCandidate
import com.nwafu.schedule.model.*
import com.nwafu.schedule.reminder.ReminderScheduler
import com.nwafu.schedule.store.CourseBlock
import com.nwafu.schedule.store.ScheduleEngine
import com.nwafu.schedule.store.ScheduleStore
import java.time.LocalDate
import kotlin.math.roundToInt

private val previewCourse = Course(
    name = "高等数学A2",
    location = "教三南403",
    weekday = 1,
    startSection = 1,
    endSection = 2,
    weeks = listOf(1),
    colorIndex = 0
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    store: ScheduleStore,
    onOpenImport: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val snapshot by store.state.collectAsState()
    val settings = snapshot.settings

    var showTimetable by remember { mutableStateOf(false) }
    var pasteCandidates by remember { mutableStateOf<List<ImportCandidate>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingPermissionAction?.invoke()
        } else {
            message = "请在系统「设置」→「应用」→「西农课表」→「通知」中允许发送通知并开启锁屏显示。"
        }
        pendingPermissionAction = null
    }

    fun withNotificationPermission(action: () -> Unit) {
        if (ReminderScheduler.hasNotificationPermission(context)) {
            action()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingPermissionAction = action
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    if (showTimetable) {
        TimetableScreen(
            currentSeason = ScheduleEngine.season(LocalDate.now(), settings),
            onBack = { showTimetable = false }
        )
        return
    }

    pasteCandidates?.let { cands ->
        ImportPreviewScreen(
            store = store,
            candidates = cands,
            onCancel = { pasteCandidates = null },
            onFinish = { pasteCandidates = null }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                actions = {
                    TextButton(onClick = onClose) { Text("完成", fontWeight = FontWeight.SemiBold) }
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
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. 学期与周次
            SettingsGroup(
                title = "学期与周次",
                footer = "按校历填写任意一天即可，例如：第16周、星期一、12月21日。改日期时星期会自动跟着变。"
            ) {
                WeekCalibrator(
                    semesterStart = settings.semesterStart,
                    onSemesterStartChange = { newStart ->
                        store.updateSettings { it.withSemesterStart(newStart) }
                    },
                    maxWeeks = maxOf(settings.totalWeeks, 30)
                )
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                StepperRow(
                    label = "学期总周数：${settings.totalWeeks}",
                    value = settings.totalWeeks,
                    range = 1..30
                ) { v -> store.updateSettings { it.copy(totalWeeks = v) } }
            }

            // 2. 作息切换
            SettingsGroup(
                title = "作息切换",
                footer = "自动模式下，课表、今日页和上课提醒都会按当天日期使用对应作息：夏令作息下午、晚上的课比冬令晚 30 分钟。"
            ) {
                var modeMenu by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { modeMenu = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("作息模式", modifier = Modifier.weight(1f), fontSize = 15.sp)
                    Box {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(settings.seasonMode.title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                            Icon(Icons.Default.UnfoldMore, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                            for (m in SeasonMode.entries) {
                                DropdownMenuItem(
                                    text = { Text(m.title) },
                                    onClick = {
                                        modeMenu = false
                                        store.updateSettings { it.copy(seasonMode = m) }
                                    }
                                )
                            }
                        }
                    }
                }
                if (settings.seasonMode == SeasonMode.auto) {
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    MonthDayRow(
                        title = "夏令作息开始",
                        month = settings.summerStartMonth,
                        day = settings.summerStartDay,
                        onMonthChange = { m -> store.updateSettings { it.copy(summerStartMonth = m) } },
                        onDayChange = { d -> store.updateSettings { it.copy(summerStartDay = d) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    MonthDayRow(
                        title = "冬令作息开始",
                        month = settings.winterStartMonth,
                        day = settings.winterStartDay,
                        onMonthChange = { m -> store.updateSettings { it.copy(winterStartMonth = m) } },
                        onDayChange = { d -> store.updateSettings { it.copy(winterStartDay = d) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    Text(
                        text = "恢复学校默认（5月1日 / 10月1日）",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                store.updateSettings {
                                    it.copy(summerStartMonth = 5, summerStartDay = 1, winterStartMonth = 10, winterStartDay = 1)
                                }
                            }
                            .padding(16.dp)
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                InfoRow("今天执行", ScheduleEngine.season(LocalDate.now(), settings).title)
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTimetable = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("查看作息时间表", modifier = Modifier.weight(1f), fontSize = 15.sp)
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 3. 显示
            SettingsGroup(
                title = "显示",
                footer = "课程块里教室显示在最上面，放不下的文字会省略，点开课程可查看完整信息。单门课的颜色可在课程编辑页用调色盘自选。"
            ) {
                SwitchRow("显示周六、周日", settings.showWeekend) { v ->
                    store.updateSettings { it.copy(showWeekend = v) }
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                SwitchRow("显示非本周课程", settings.showOtherWeekCourses) { v ->
                    store.updateSettings { it.copy(showOtherWeekCourses = v) }
                }
                if (settings.showOtherWeekCourses) {
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("非本周课程不透明度：${(settings.otherWeekOpacity * 100).roundToInt()}%", fontSize = 15.sp)
                        Slider(
                            value = settings.otherWeekOpacity,
                            onValueChange = { v ->
                                val stepped = (v * 20f).roundToInt() / 20f
                                store.updateSettings { it.copy(otherWeekOpacity = stepped.coerceIn(0.1f, 0.9f)) }
                            },
                            valueRange = 0.1f..0.9f,
                            steps = 15
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                StepperRow(
                    label = "课程字号：${settings.courseFontSize}",
                    value = settings.courseFontSize,
                    range = 10..18
                ) { v -> store.updateSettings { it.copy(courseFontSize = v) } }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)
                ) {
                    PreviewBlock(true, settings.courseFontSize, settings.otherWeekOpacity)
                    PreviewBlock(false, settings.courseFontSize, settings.otherWeekOpacity)
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                Text(
                    text = "重新分配课程配色",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { store.reassignColors() }
                        .padding(16.dp)
                )
            }

            // 4. 通知
            SettingsGroup(
                title = "通知",
                footer = "每节课开始前推送通知，显示在锁屏和通知中心（课程名、时间、教室）。提醒时间按冬令/夏令作息自动计算。\n如锁屏看不到或被省电拦截，请到系统「设置」→「应用」→「西农课表」中开启锁屏通知和后台运行权限。"
            ) {
                SwitchRow("上课前锁屏提醒", settings.remindersEnabled) { enabled ->
                    if (enabled) {
                        withNotificationPermission {
                            store.updateSettings { it.copy(remindersEnabled = true) }
                        }
                    } else {
                        store.updateSettings { it.copy(remindersEnabled = false) }
                    }
                }
                if (settings.remindersEnabled) {
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    StepperRow(
                        label = "提前 ${settings.reminderMinutesBefore} 分钟",
                        value = settings.reminderMinutesBefore,
                        range = 5..60,
                        step = 5
                    ) { v -> store.updateSettings { it.copy(reminderMinutesBefore = v) } }
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                    ActionRow(Icons.Default.NotificationsActive, "发送测试通知（5 秒后）") {
                        withNotificationPermission {
                            if (ReminderScheduler.sendTest(context, snapshot.courses, settings)) {
                                message = "5 秒后会收到一条测试通知，现在可以锁屏查看效果。"
                            } else {
                                message = "通知权限未开启，请在系统设置中允许本 App 发送通知。"
                            }
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                SwitchRow("作息切换当天提醒", settings.seasonSwitchNotice) { enabled ->
                    if (enabled) {
                        withNotificationPermission {
                            store.updateSettings { it.copy(seasonSwitchNotice = true) }
                        }
                    } else {
                        store.updateSettings { it.copy(seasonSwitchNotice = false) }
                    }
                }
            }

            // 5. 数据
            SettingsGroup(
                title = "数据",
                footer = "共 ${snapshot.courses.size} 条上课安排。课表只保存在本机。"
            ) {
                ActionRow(Icons.Default.Download, "从教务系统导入") { onOpenImport() }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                ActionRow(Icons.Default.ContentPaste, "从剪贴板导入（JSON）") {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (text.isBlank()) {
                        message = "剪贴板是空的。"
                    } else {
                        val own = ScheduleEngine.decodeExportedCourses(text)
                        val cands = if (own != null) {
                            listOf(ImportCandidate(source = "本 App 导出的课表", courses = own))
                        } else {
                            val parsed = CourseImportParser.parseJSONText(text)
                            if (parsed.isEmpty()) emptyList()
                            else listOf(ImportCandidate(source = "剪贴板 JSON", courses = parsed))
                        }
                        if (cands.isEmpty()) {
                            message = "没有在剪贴板内容中识别到课程。"
                        } else {
                            pasteCandidates = cands
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                ActionRow(Icons.Default.ContentCopy, "导出课表到剪贴板") {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("nwafu-schedule", store.exportJSON()))
                    message = "已复制 ${snapshot.courses.size} 条课程到剪贴板，可在另一台设备（包括 iPhone）用「从剪贴板导入」恢复。"
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                ActionRow(Icons.Default.Delete, "清空课表", color = Color(0xFFFF3B30)) {
                    confirmClear = true
                }
            }

            // 6. 关于
            SettingsGroup(
                title = "关于",
                footer = "作息时间依据西北农林科技大学教务处公布的《作息时间表》。如学校调整，可在「作息切换」中修改切换日期。"
            ) {
                InfoRow("适配学校", "西北农林科技大学")
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                InfoRow("版本", BuildConfig.VERSION_NAME)
            }
        }
    }

    message?.let { msg ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("提示") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("好") } }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("确定清空所有课程吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.removeAll()
                        confirmClear = false
                    }
                ) { Text("清空课表", color = Color(0xFFFF3B30)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(title)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 15.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    color: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 15.sp, color = color)
    }
}

@Composable
private fun MonthDayRow(
    title: String,
    month: Int,
    day: Int,
    onMonthChange: (Int) -> Unit,
    onDayChange: (Int) -> Unit
) {
    var mMenu by remember { mutableStateOf(false) }
    var dMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f), fontSize = 15.sp)
        Box {
            Text(
                "${month}月",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable { mMenu = true }
                    .padding(horizontal = 8.dp)
            )
            DropdownMenu(expanded = mMenu, onDismissRequest = { mMenu = false }, modifier = Modifier.heightIn(max = 300.dp)) {
                for (m in 1..12) {
                    DropdownMenuItem(text = { Text("${m}月") }, onClick = { mMenu = false; onMonthChange(m) })
                }
            }
        }
        Box {
            Text(
                "${day}日",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable { dMenu = true }
                    .padding(horizontal = 8.dp)
            )
            DropdownMenu(expanded = dMenu, onDismissRequest = { dMenu = false }, modifier = Modifier.heightIn(max = 300.dp)) {
                for (d in 1..31) {
                    DropdownMenuItem(text = { Text("${d}日") }, onClick = { dMenu = false; onDayChange(d) })
                }
            }
        }
    }
}

@Composable
private fun PreviewBlock(active: Boolean, fontSize: Int, opacity: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CourseBlockCard(
            block = CourseBlock(
                id = if (active) "p1" else "p2",
                course = previewCourse,
                start = 1,
                end = 2,
                isCurrentWeek = active,
                all = listOf(previewCourse)
            ),
            fontSize = fontSize,
            otherWeekOpacity = opacity,
            modifier = Modifier.size(width = 52.dp, height = GridMetrics.rowHeight * 2 - GridMetrics.blockGap)
        )
        Text(
            if (active) "本周" else "非本周",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimetableScreen(currentSeason: Season, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("作息时间表") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("返回") }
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("节次", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(56.dp))
                        Text(
                            "冬令作息",
                            fontWeight = FontWeight.SemiBold,
                            color = if (currentSeason == Season.winter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "夏令作息",
                            fontWeight = FontWeight.SemiBold,
                            color = if (currentSeason == Season.summer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider()
                    for (i in 1..NWAFUTimetable.SECTION_COUNT) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("第${i}节", modifier = Modifier.width(56.dp), fontSize = 14.sp)
                            Text(
                                NWAFUTimetable.section(i, Season.winter)?.rangeText ?: "-",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                color = if (currentSeason == Season.winter) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                NWAFUTimetable.section(i, Season.summer)?.rangeText ?: "-",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                color = if (currentSeason == Season.summer) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (i < NWAFUTimetable.SECTION_COUNT) {
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                        }
                    }
                }
            }
            Text(
                "冬令：午休 11:50-13:50；夏令：午休 11:50-14:20。上午 1-4 节两套作息相同。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
