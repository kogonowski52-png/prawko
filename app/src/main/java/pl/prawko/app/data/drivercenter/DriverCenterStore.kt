package pl.prawko.app.data.drivercenter

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverChecklistItem
import pl.prawko.app.domain.drivercenter.DriverExamDraft
import pl.prawko.app.domain.drivercenter.DriverExamKind
import pl.prawko.app.domain.drivercenter.DriverGuideStep
import pl.prawko.app.domain.drivercenter.ExamReminder
import pl.prawko.app.domain.drivercenter.PlannedDriverExam

internal val Context.driverCenterPreferences by preferencesDataStore(name = "zdajko_driver_center")

internal interface DriverCenterStore {
    val state: Flow<DriverCenterState>
    suspend fun update(change: (DriverCenterState) -> DriverCenterState): DriverCenterState
}

internal class LocalDriverCenterStore(private val preferences: DataStore<Preferences>) : DriverCenterStore {
    override val state = preferences.data.map { it.readDriverCenter() }

    override suspend fun update(change: (DriverCenterState) -> DriverCenterState): DriverCenterState =
        preferences.edit { stored -> stored.writeDriverCenter(change(stored.readDriverCenter())) }.readDriverCenter()
}

private val Exam = stringPreferencesKey("exam_v1")
private val Reminders = booleanPreferencesKey("reminders_enabled")
private val Sent = stringSetPreferencesKey("reminders_sent")
private val Checklist = stringPreferencesKey("checklist_v1")
private val Guide = stringSetPreferencesKey("guide_progress_v1")

private fun Preferences.readDriverCenter(): DriverCenterState {
    val exam = this[Exam]?.let { raw ->
        val record = JsonParser.parseString(raw).asJsonObject
        PlannedDriverExam(record["id"].asString, DriverExamDraft(
            LocalDate.parse(record["date"].asString), LocalTime.parse(record["time"].asString),
            DriverExamKind.valueOf(record["kind"].asString), DriverCategory.valueOf(record["category"].asString),
            record["location"].asString, record["notes"].asString,
        ))
    }
    val checklist = this[Checklist]?.let { raw ->
        JsonParser.parseString(raw).asJsonArray.map { element ->
            val item = element.asJsonObject
            DriverChecklistItem(item["id"].asString, item["title"].asString, item["checked"].asBoolean)
        }
    } ?: DriverCenterState().checklist
    val completed = this[Guide].orEmpty()
    return DriverCenterState(
        exam = exam,
        remindersEnabled = this[Reminders] == true,
        sentReminders = ExamReminder.entries.filterTo(mutableSetOf()) { it.name in this[Sent].orEmpty() },
        checklist = checklist,
        guideProgress = DriverCategory.entries.associateWith { category ->
            DriverGuideStep.entries.filterTo(mutableSetOf()) { "${category.name}/${it.name}" in completed }
        }.filterValues { it.isNotEmpty() },
    )
}

private fun MutablePreferences.writeDriverCenter(state: DriverCenterState) {
    val exam = state.exam
    if (exam == null) remove(Exam)
    else this[Exam] = JsonObject().apply {
        addProperty("id", exam.id)
        addProperty("date", exam.details.date.toString())
        addProperty("time", exam.details.time.toString())
        addProperty("kind", exam.details.kind.name)
        addProperty("category", exam.details.category.name)
        addProperty("location", exam.details.location)
        addProperty("notes", exam.details.notes)
    }.toString()
    this[Reminders] = state.remindersEnabled
    this[Sent] = state.sentReminders.mapTo(mutableSetOf()) { it.name }
    this[Checklist] = JsonArray().apply {
        state.checklist.forEach { item ->
            add(JsonObject().apply {
                addProperty("id", item.id)
                addProperty("title", item.title)
                addProperty("checked", item.checked)
            })
        }
    }.toString()
    this[Guide] = state.guideProgress.flatMap { (category, steps) -> steps.map { "${category.name}/${it.name}" } }.toSet()
}
