package com.nwafu.schedule.store

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import com.nwafu.schedule.model.*
import com.nwafu.schedule.reminder.ReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import java.io.File
import java.time.LocalDate
import java.util.UUID

class ScheduleStore(application: Application) : AndroidViewModel(application) {
    private val appContext: Context = application.applicationContext
    private var isDemoMode: Boolean = false

    private val _state = MutableStateFlow(loadSnapshot(appContext))
    val state: StateFlow<ScheduleSnapshot> = _state.asStateFlow()

    val courses: List<Course> get() = _state.value.courses
    val settings: AppSettings get() = _state.value.settings

    fun enableDemoMode() {
        isDemoMode = true
        _state.value = ScheduleEngine.demoSnapshot()
    }

    private fun update(transform: (ScheduleSnapshot) -> ScheduleSnapshot) {
        val next = transform(_state.value)
        if (next == _state.value) return
        _state.value = next
        if (!isDemoMode) {
            saveSnapshot(appContext, next)
            ReminderScheduler.reschedule(appContext, next.courses, next.settings)
        }
    }

    fun refreshReminders() {
        if (!isDemoMode) {
            ReminderScheduler.reschedule(appContext, courses, settings)
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        update { it.copy(settings = transform(it.settings)) }
    }

    fun upsert(course: Course, syncColorToSameName: Boolean = false) {
        update { snap ->
            val list = snap.courses.toMutableList()
            val idx = list.indexOfFirst { it.id == course.id }
            if (idx >= 0) list[idx] = course else list.add(course)
            val finalList = if (syncColorToSameName) ScheduleEngine.applyColor(list, course) else list
            snap.copy(courses = finalList)
        }
    }

    fun delete(course: Course) {
        update { snap -> snap.copy(courses = snap.courses.filterNot { it.id == course.id }) }
    }

    fun removeAll() {
        update { snap -> snap.copy(courses = emptyList()) }
    }

    fun importCourses(
        incoming: List<Course>,
        replace: Boolean,
        semesterStart: LocalDate,
        totalWeeks: Int,
        enableReminders: Boolean? = null
    ) {
        update { snap ->
            val maxWeek = maxOf(totalWeeks, incoming.flatMap { it.weeks }.maxOrNull() ?: 0).coerceIn(1, 30)
            val all = (1..maxWeek).toList()
            val prepared = incoming.map { c ->
                c.copy(id = UUID.randomUUID().toString(), weeks = c.weeks.ifEmpty { all })
            }
            var newSettings = snap.settings
                .withSemesterStart(semesterStart)
                .copy(totalWeeks = maxWeek)
            if (enableReminders != null) {
                newSettings = newSettings.copy(remindersEnabled = enableReminders)
            }
            snap.copy(
                courses = ScheduleEngine.importCourses(snap.courses, prepared, replace),
                settings = newSettings
            )
        }
    }

    fun reassignColors() {
        update { snap -> snap.copy(courses = ScheduleEngine.reassignColors(snap.courses)) }
    }

    fun move(course: Course, week: Int, toWeekday: Int, toStart: Int, scope: MoveScope) {
        update { snap ->
            snap.copy(courses = ScheduleEngine.move(snap.courses, course, week, toWeekday, toStart, scope))
        }
    }

    fun undoAdjustment(course: Course) {
        update { snap -> snap.copy(courses = ScheduleEngine.undoAdjustment(snap.courses, course)) }
    }

    fun exportJSON(): String = ScheduleEngine.exportJSON(courses)

    companion object {
        private const val FILE_NAME = "schedule.json"

        fun loadSnapshot(context: Context): ScheduleSnapshot {
            val file = File(context.filesDir, FILE_NAME)
            if (!file.exists()) return ScheduleSnapshot()
            return runCatching {
                ScheduleEngine.json.decodeFromString(ScheduleSnapshot.serializer(), file.readText())
            }.getOrElse { ScheduleSnapshot() }
        }

        private fun saveSnapshot(context: Context, snapshot: ScheduleSnapshot) {
            runCatching {
                val tmp = File(context.filesDir, "$FILE_NAME.tmp")
                val target = File(context.filesDir, FILE_NAME)
                tmp.writeText(ScheduleEngine.json.encodeToString(snapshot))
                if (!tmp.renameTo(target)) {
                    target.writeText(tmp.readText())
                    tmp.delete()
                }
            }
        }
    }
}
