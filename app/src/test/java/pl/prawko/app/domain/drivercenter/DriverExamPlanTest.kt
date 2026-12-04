package pl.prawko.app.domain.drivercenter

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class DriverExamPlanTest {
    @Test
    fun officialPortalsUseAnExactHttpsAllowlist() {
        val all = OfficialDriverSource.entries.map { it.uri.toASCIIString() }
        assertEquals(all.size, all.toSet().size)
        assertEquals("https://info-kierowca.pl/", OfficialDriverSource.INFO_KIEROWCA.uri.toString())
        assertEquals("https://www.gov.pl/web/gov/uzyskaj-prawo-jazdy", OfficialDriverSource.GOV_GUIDE.uri.toString())
        assertEquals("https://info.mobywatel.gov.pl/uslugi/uprawnienia-kierowcy", OfficialDriverSource.DRIVER_RIGHTS.uri.toString())
        for (invalid in listOf(
            "http://info-kierowca.pl/", "https://info-kierowca.pl.example.org/", "https://user@info-kierowca.pl/",
            "https://info-kierowca.pl:444/", "https://info-kierowca.pl/?redirect=elsewhere", "https://www.gov.pl/example",
        )) assertNull(OfficialDriverSource.validated(invalid))
    }

    @Test
    fun examAndRemindersStayInWarsawWhenThePhoneChangesTimeZone() {
        val exam = PlannedDriverExam("case", draft(LocalDate.of(2027, 3, 30)))
        val previous = TimeZone.getDefault()
        try {
            for (zone in listOf("Pacific/Honolulu", "Asia/Tokyo", "Europe/Warsaw")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals(Instant.parse("2027-03-30T08:30:00Z"), exam.start)
                assertEquals(Instant.parse("2027-03-27T08:00:00Z"), exam.window(ExamReminder.THREE_DAYS).start)
                assertEquals(Instant.parse("2027-03-29T07:00:00Z"), exam.window(ExamReminder.DAY_BEFORE).start)
                assertEquals(Instant.parse("2027-03-30T06:30:00Z"), exam.window(ExamReminder.EXAM_DAY).start)
                assertEquals(0L, exam.daysRemaining(Instant.parse("2027-03-29T22:30:00Z")))
            }
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun daylightSavingGapIsRejectedAndMidnightRemindersStayOnExamDay() {
        val before = Instant.parse("2027-01-01T10:00:00Z")
        val missingHour = draft(LocalDate.of(2027, 3, 28)).copy(time = LocalTime.of(2, 30))
        assertEquals(DriverExamValidation.INVALID_HOUR, missingHour.validate(before))
        val repeatHour = draft(LocalDate.of(2027, 10, 31)).copy(time = LocalTime.of(2, 30))
        assertEquals(Instant.parse("2027-10-31T00:30:00Z"), repeatHour.instant())
        val earlyExam = PlannedDriverExam("early", repeatHour.copy(time = LocalTime.of(0, 30)))
        assertEquals(Instant.parse("2027-10-30T22:00:00Z"), earlyExam.window(ExamReminder.EXAM_DAY).start)
        assertFalse(earlyExam.start in earlyExam.window(ExamReminder.EXAM_DAY))
    }

    @Test
    fun personalDraftRejectsPastNewDatesDocumentNumbersAndTheoryForTrailerCategories() {
        val plan = draft(LocalDate.of(2026, 12, 12))
        val before = Instant.parse("2026-12-11T12:00:00Z")
        val after = Instant.parse("2026-12-12T12:00:00Z")
        assertNull(plan.validate(before))
        assertEquals(DriverExamValidation.PAST, plan.validate(after))
        assertNull(plan.copy(notes = "Weryfikacja zapisu po terminie").validate(after, plan))
        assertEquals(DriverExamValidation.LOCATION, plan.copy(location = " ").validate(before))
        assertEquals(DriverExamValidation.IDENTIFIER, plan.copy(notes = "Przykładowy numer 00000000000").validate(before))
        assertEquals(DriverExamValidation.IDENTIFIER, plan.copy(notes = "Przykładowy numer ABC 000000").validate(before))
        assertEquals(DriverExamValidation.IDENTIFIER, plan.copy(notes = "Przykładowy numer 00000000000000000000").validate(before))
        assertEquals(DriverExamValidation.THEORY_UNAVAILABLE, plan.copy(category = DriverCategory.B_E).validate(before))
        assertNull(plan.copy(category = DriverCategory.B_E, kind = DriverExamKind.PRACTICE).validate(before))
        assertEquals(6, DriverCategory.B.guideSteps().size)
        assertEquals(4, DriverCategory.B_E.guideSteps().size)
    }

    private fun draft(date: LocalDate) = DriverExamDraft(date, LocalTime.of(10, 30), DriverExamKind.THEORY, DriverCategory.B, "WORD")
}
