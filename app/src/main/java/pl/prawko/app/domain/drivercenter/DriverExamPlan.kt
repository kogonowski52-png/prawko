package pl.prawko.app.domain.drivercenter

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import pl.prawko.app.domain.LicenseCategory

internal val WordTimeZone: ZoneId = ZoneId.of("Europe/Warsaw")

internal enum class DriverExamKind(val label: String) {
    THEORY("Teoria"), PRACTICE("Praktyka"),
}

internal enum class DriverCategory(val label: String, val learningCategory: LicenseCategory? = null) {
    AM("AM", LicenseCategory.AM), A1("A1", LicenseCategory.A1), A2("A2", LicenseCategory.A2), A("A", LicenseCategory.A),
    B1("B1", LicenseCategory.B1), B("B", LicenseCategory.B), B_E("B+E"),
    C1("C1", LicenseCategory.C1), C1_E("C1+E"), C("C", LicenseCategory.C), C_E("C+E"),
    D1("D1", LicenseCategory.D1), D1_E("D1+E"), D("D", LicenseCategory.D), D_E("D+E"), T("T", LicenseCategory.T),
    ;

    companion object {
        fun forLearning(category: LicenseCategory) = entries.first { it.learningCategory == category }
    }
}

internal data class DriverExamDraft(
    val date: LocalDate,
    val time: LocalTime,
    val kind: DriverExamKind,
    val category: DriverCategory,
    val location: String,
    val notes: String = "",
) {
    fun instant(): Instant? {
        val local = date.atTime(time)
        val offset = WordTimeZone.rules.getValidOffsets(local).firstOrNull() ?: return null
        return ZonedDateTime.ofStrict(local, offset, WordTimeZone).toInstant()
    }
}

internal enum class DriverExamValidation {
    INVALID_HOUR, PAST, LOCATION, NOTES, THEORY_UNAVAILABLE, IDENTIFIER,
}

private val SensitiveIdentifier = Regex("(?<![0-9])(?:[0-9][ -]?){10}[0-9](?![0-9])|(?<![0-9])(?:[0-9][ -]?){19}[0-9](?![0-9])|(?i)\\b[A-Z]{3}[ -]?[0-9]{6}\\b")
internal fun containsDriverIdentifier(text: String): Boolean = SensitiveIdentifier.containsMatchIn(text)

internal fun DriverExamDraft.validate(now: Instant, previous: DriverExamDraft? = null): DriverExamValidation? {
    val start = instant() ?: return DriverExamValidation.INVALID_HOUR
    return when {
        !start.isAfter(now) && (previous == null || date != previous.date || time != previous.time) -> DriverExamValidation.PAST
        kind == DriverExamKind.THEORY && category.learningCategory == null -> DriverExamValidation.THEORY_UNAVAILABLE
        location.trim().length !in 1..100 -> DriverExamValidation.LOCATION
        notes.length > 500 -> DriverExamValidation.NOTES
        containsDriverIdentifier("$location\n$notes") -> DriverExamValidation.IDENTIFIER
        else -> null
    }
}

internal data class PlannedDriverExam(val id: String, val details: DriverExamDraft) {
    val start: Instant get() = requireNotNull(details.instant())
    fun daysRemaining(now: Instant): Long = ChronoUnit.DAYS.between(now.atZone(WordTimeZone).toLocalDate(), details.date)
}

internal enum class ExamReminder(val daysBefore: Long) {
    WEEK(7), THREE_DAYS(3), DAY_BEFORE(1), EXAM_DAY(0),
}

internal data class DriverReminderWindow(val reminder: ExamReminder, val start: Instant, val end: Instant) {
    operator fun contains(now: Instant): Boolean = now >= start && now < end
}

internal fun PlannedDriverExam.window(reminder: ExamReminder): DriverReminderWindow {
    val date = details.date.minusDays(reminder.daysBefore)
    val dayStart = date.atStartOfDay(WordTimeZone).toInstant()
    val event = start
    val alertAt = if (reminder == ExamReminder.EXAM_DAY) maxOf(dayStart, event.minusSeconds(2 * 60 * 60L))
    else date.atTime(9, 0).atZone(WordTimeZone).toInstant()
    val expiration = minOf(event, date.plusDays(1).atStartOfDay(WordTimeZone).toInstant())
    return DriverReminderWindow(reminder, alertAt, expiration)
}

internal data class DriverChecklistItem(val id: String, val title: String, val checked: Boolean = false)

internal enum class DriverGuideStep(val title: String) {
    PROFILE("Uzyskaj PKK"), SCHOOL("Wybierz szkołę jazdy"), THEORY_STUDY("Przygotuj się z teorii"),
    THEORY_EXAM("Zdaj egzamin teoretyczny"), PRACTICE("Przygotuj się i zdaj praktykę"), DOCUMENT("Sprawdź wydanie dokumentu"),
}

internal fun DriverCategory.guideSteps(): List<DriverGuideStep> = DriverGuideStep.entries.filter {
    learningCategory != null || it !in listOf(DriverGuideStep.THEORY_STUDY, DriverGuideStep.THEORY_EXAM)
}

internal data class DriverCenterState(
    val exam: PlannedDriverExam? = null,
    val remindersEnabled: Boolean = false,
    val sentReminders: Set<ExamReminder> = emptySet(),
    val checklist: List<DriverChecklistItem> = initialDriverChecklist(),
    val guideProgress: Map<DriverCategory, Set<DriverGuideStep>> = emptyMap(),
)

private fun initialDriverChecklist() = listOf(
    DriverChecklistItem("booking", "Sprawdź potwierdzenie rezerwacji i opłatę."),
    DriverChecklistItem("id", "Przygotuj dokument tożsamości akceptowany przez WORD."),
    DriverChecklistItem("address", "Sprawdź adres i miejsce zbiórki w WORD."),
    DriverChecklistItem("travel", "Zaplanuj dojazd z zapasem czasu."),
    DriverChecklistItem("requirements", "Sprawdź wymagania dla swojej kategorii i rodzaju egzaminu."),
    DriverChecklistItem("practice", "Jeśli zdajesz praktykę, sprawdź potrzebne przygotowanie i wyposażenie."),
)
