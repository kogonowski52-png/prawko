package pl.prawko.app.ui.study

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.prawko.app.domain.LicenseCategory

class QuestionReportTest {
    @Test
    fun shareTextContainsOnlyQuestionMetadataAndChosenReason() {
        val report = questionReportText("DEMO-17", LicenseCategory.T, "DEMO-2027", QuestionProblem.MEDIA)
        assertEquals("Pytanie DEMO-17\nKategoria T\nKatalog DEMO-2027\nBłędne zdjęcie lub film", report)
    }
}
