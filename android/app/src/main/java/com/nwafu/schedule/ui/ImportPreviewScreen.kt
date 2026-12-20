package com.nwafu.schedule.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nwafu.schedule.importdata.ImportCandidate
import com.nwafu.schedule.reminder.ReminderScheduler
import com.nwafu.schedule.store.ScheduleStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportPreviewScreen(
    store: ScheduleStore,
    candidates: List<ImportCandidate>,
    onCancel: () -> Unit,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val snapshot by store.state.collectAsState()

    var selection by remember { mutableIntStateOf(0) }
    var semesterStart by remember { mutableStateOf(snapshot.settings.semesterStart) }
    var totalWeeks by remember { mutableIntStateOf(snapshot.settings.totalWeeks) }
    var enableReminders by remember { mutableStateOf(true) }
    var showImportMenu by remember { mutableStateOf(false) }
    var pendingReplace by remember { mutableStateOf<Boolean?>(null) }

    val current = candidates.getOrNull(selection)?.courses.orEmpty()

    fun commit(replace: Boolean, grantReminder: Boolean) {
        store.importCourses(
            incoming = current,
            replace = replace,
            semesterStart = semesterStart,
            totalWeeks = totalWeeks,
            enableReminders = if (enableReminders && grantReminder) true else null
        )
        onFinish()
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val rep = pendingReplace
        pendingReplace = null
        if (rep != null) commit(rep, granted)
    }

    fun applyImport(replace: Boolean) {
        if (enableReminders && !ReminderScheduler.hasNotificationPermission(context) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            pendingReplace = replace
            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            commit(replace, ReminderScheduler.hasNotificationPermission(context))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("确认导入") },
                navigationIcon = {
                    TextButton(onClick = onCancel) { Text("取消") }
                },
                actions = {
                    Box {
                        TextButton(
                            enabled = current.isNotEmpty(),
                            onClick = { showImportMenu = true }
                        ) { Text("导入", fontWeight = FontWeight.Bold) }
                        DropdownMenu(expanded = showImportMenu, onDismissRequest = { showImportMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("替换现有课表") },
                                onClick = {
                                    showImportMenu = false
                                    applyImport(replace = true)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("追加到现有课表") },
                                onClick = {
                                    showImportMenu = false
                                    applyImport(replace = false)
                                }
                            )
                        }
                    }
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
            if (candidates.size > 1) {
                item {
                    var sourceMenu by remember { mutableStateOf(false) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionTitle("数据来源")
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { sourceMenu = true }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val cand = candidates[selection]
                                Text(
                                    "${cand.source}（${cand.courses.size}条）",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 15.sp
                                )
                                Box {
                                    Text("切换", color = MaterialTheme.colorScheme.primary)
                                    DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                                        candidates.forEachIndexed { idx, c ->
                                            DropdownMenuItem(
                                                text = { Text("${c.source}（${c.courses.size}条）") },
                                                onClick = {
                                                    sourceMenu = false
                                                    selection = idx
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            "页面上识别到多份课表数据，默认选中最新加载的一份。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle("学期与周次")
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            WeekCalibrator(
                                semesterStart = semesterStart,
                                onSemesterStartChange = { semesterStart = it },
                                maxWeeks = 30
                            )
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            StepperRow(
                                label = "本学期共 $totalWeeks 周",
                                value = totalWeeks,
                                range = 1..30
                            ) { totalWeeks = it }
                            HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { enableReminders = !enableReminders }
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("开启上课前锁屏提醒", modifier = Modifier.weight(1f), fontSize = 15.sp)
                                Switch(checked = enableReminders, onCheckedChange = { enableReminders = it })
                            }
                        }
                    }
                    Text(
                        "教务课表不包含开学日期，请按校历校准：例如 第16周、星期一、12月21日。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                SectionTitle("共 ${current.size} 条上课安排")
            }

            items(current.size) { i ->
                val c = current[i]
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(c.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        val wText = if (c.weeks.isEmpty()) "周次未知（将视为每周）" else c.weeksText
                        Text("${c.weekdayText} ${c.sectionText} · $wText", fontSize = 14.sp)
                        val meta = listOf(c.location, c.teacher).filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(meta, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
