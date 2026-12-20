package com.nwafu.schedule

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.*
import com.nwafu.schedule.model.Course
import com.nwafu.schedule.reminder.ReminderScheduler
import com.nwafu.schedule.store.ScheduleStore
import com.nwafu.schedule.ui.*

private sealed interface OverlayRoute {
    data object None : OverlayRoute
    data object Import : OverlayRoute
    data object Today : OverlayRoute
    data object Settings : OverlayRoute
    data class Detail(val courseIds: List<String>) : OverlayRoute
    data class Edit(val course: Course, val isNew: Boolean, val returnToDetail: List<String>? = null) : OverlayRoute
}

class MainActivity : ComponentActivity() {
    private val store: ScheduleStore by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ReminderScheduler.ensureChannel(this)

        if (intent?.getBooleanExtra("demoData", false) == true) {
            store.enableDemoMode()
        }

        setContent {
            NWAFUTheme {
                var route by remember { mutableStateOf<OverlayRoute>(OverlayRoute.None) }

                BackHandler(enabled = route !is OverlayRoute.None && route !is OverlayRoute.Import) {
                    route = when (val r = route) {
                        is OverlayRoute.Edit -> if (r.returnToDetail != null) OverlayRoute.Detail(r.returnToDetail) else OverlayRoute.None
                        else -> OverlayRoute.None
                    }
                }

                when (val r = route) {
                    OverlayRoute.None -> ScheduleScreen(
                        store = store,
                        onOpenImport = { route = OverlayRoute.Import },
                        onOpenToday = { route = OverlayRoute.Today },
                        onOpenSettings = { route = OverlayRoute.Settings },
                        onOpenEdit = { c, isNew -> route = OverlayRoute.Edit(c, isNew) },
                        onOpenDetail = { ids -> route = OverlayRoute.Detail(ids) }
                    )
                    OverlayRoute.Import -> JWImportScreen(
                        store = store,
                        onClose = { route = OverlayRoute.None }
                    )
                    OverlayRoute.Today -> TodayScreen(
                        store = store,
                        onClose = { route = OverlayRoute.None }
                    )
                    OverlayRoute.Settings -> SettingsScreen(
                        store = store,
                        onOpenImport = { route = OverlayRoute.Import },
                        onClose = { route = OverlayRoute.None }
                    )
                    is OverlayRoute.Detail -> CourseDetailScreen(
                        store = store,
                        courseIds = r.courseIds,
                        onEdit = { c -> route = OverlayRoute.Edit(c, isNew = false, returnToDetail = r.courseIds) },
                        onClose = { route = OverlayRoute.None }
                    )
                    is OverlayRoute.Edit -> CourseEditScreen(
                        store = store,
                        initialCourse = r.course,
                        isNew = r.isNew,
                        onClose = {
                            route = if (r.returnToDetail != null) OverlayRoute.Detail(r.returnToDetail) else OverlayRoute.None
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        store.refreshReminders()
    }
}
