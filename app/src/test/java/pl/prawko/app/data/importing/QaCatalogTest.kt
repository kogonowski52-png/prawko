package pl.prawko.app.data.importing

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.prawko.app.data.media.HostedMediaVersion
import pl.prawko.app.domain.LicenseCategory

class QaCatalogTest {
    @Test
    fun keepsExactlyTheTenEnabledCategoriesAndDoesNotRequireB() {
        val ten = LicenseCategory.entries.map { it.name }.toSet() - "T"
        for (enabled in listOf(ten, setOf("C"))) {
            val data = fixture(enabled)
            val bundle = readQaCatalog(data.inputStream(), sha(data)).bundle
            assertEquals("VERIFIED_OFFICIAL", bundle.source)
            assertEquals(enabled, bundle.enabledCategories)
            assertEquals(11, bundle.questions.single().categories.size)
        }
    }

    @Test
    fun rejectsModifiedBytesEvenWhenJsonIsStillValid() {
        val original = fixture(setOf("C"))
        val changed = original + byteArrayOf(10)
        val error = assertThrows(IllegalArgumentException::class.java) { readQaCatalog(changed.inputStream(), sha(original)) }
        assertTrue(error.message.orEmpty().contains("checksum"))
    }

    @Test
    fun matchingChecksumDoesNotPermitDemoOrAnotherHostedDataset() {
        val demo = fixture(setOf("C"), source = "DEMO")
        val wrongDataset = fixture(setOf("C"), version = "different-media-version")
        val noEnabledCategories = fixture(emptySet())
        for (data in listOf(demo, wrongDataset, noEnabledCategories)) {
            assertThrows(IllegalArgumentException::class.java) { readQaCatalog(data.inputStream(), sha(data)) }
        }
    }

    private fun fixture(enabled: Set<String>, source: String = "VERIFIED_OFFICIAL", version: String = HostedMediaVersion): ByteArray {
        val all = LicenseCategory.entries.map { it.name }
        fun array(values: Collection<String>) = values.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        return """
            {
              "schemaVersion": 2,
              "datasetVersion": "$version",
              "enabledCategories": ${array(enabled)},
              "source": "$source",
              "sourceReference": "DEMO — syntetyczne dane testowe",
              "sourceSha256": "${"0".repeat(64)}",
              "questions": [{"id":"QA-FIXTURE-1","prompt":"Syntetyczna treść wykorzystywana wyłącznie w teście",
                "type":"BASIC","points":1,"correctAnswer":"YES","optionA":null,"optionB":null,"optionC":null,
                "categories":${array(all)},"translations":[],"media":[]}]
            }
        """.trimIndent().toByteArray()
    }

    private fun sha(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
}
