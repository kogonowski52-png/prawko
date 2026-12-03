package pl.prawko.app.data.importing

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import pl.prawko.app.BuildConfig
import pl.prawko.app.data.media.HostedMediaVersion

class PlayCatalogTest {
    @Test
    fun incompleteDemoCatalogCannotBeInstalledAsPlayCatalog() {
        val data = """
            {
              "schemaVersion": 1,
              "datasetVersion": "$HostedMediaVersion",
              "category": "B",
              "source": "DEMO",
              "sourceReference": "DEMO — katalog syntetyczny w teście",
              "sourceSha256": "${"0".repeat(64)}",
              "questions": ${demoQuestions(1)}
            }
        """.trimIndent().toByteArray()
        val error = assertThrows(IllegalArgumentException::class.java) { readPlayCatalog(data.inputStream(), sha(data)) }
        assertTrue(error.message.orEmpty().contains("Incomplete category B catalog"))
    }

    @Test
    fun completeSyntheticCatalogIsRejectedEvenWithAnExactDigest() {
        val data = """
            {
              "schemaVersion": 1,
              "datasetVersion": "$HostedMediaVersion",
              "category": "B",
              "source": "DEMO",
              "sourceReference": "DEMO — katalog syntetyczny w teście",
              "sourceSha256": "${"0".repeat(64)}",
              "questions": ${demoQuestions(PlayQuestionCount)}
            }
        """.trimIndent().toByteArray()
        val source = assertThrows(IllegalArgumentException::class.java) { readPlayCatalog(data.inputStream(), sha(data)) }
        assertTrue(source.message.orEmpty().contains("provenance"))
        val digest = assertThrows(IllegalArgumentException::class.java) { readPlayCatalog(data.inputStream(), "0".repeat(64)) }
        assertTrue(digest.message.orEmpty().contains("checksum"))
    }

    @Test
    fun configuredCatalogPassesTheParserUsedOnFirstLaunch() {
        val catalogPath = System.getProperty("prawko.play.catalog")
        assumeNotNull(catalogPath)
        val catalog = readPlayCatalog(File(requireNotNull(catalogPath)).inputStream(), BuildConfig.PLAY_CATALOG_SHA256)
        assertEquals(2_128, catalog.bundle.questions.count { "B" in it.categories })
        assertTrue("B" in catalog.bundle.enabledCategories)
    }

    private fun demoQuestions(count: Int): String = (1..count).joinToString(prefix = "[", postfix = "]") { index ->
        """{"id":"DEMO-$index","prompt":"DEMO · Pytanie syntetyczne $index","points":1,"type":"BASIC",
            "correctAnswer":"YES","optionA":null,"optionB":null,"optionC":null,"categories":["B"],
            "translations":[],"media":[]}"""
    }

    private fun sha(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
