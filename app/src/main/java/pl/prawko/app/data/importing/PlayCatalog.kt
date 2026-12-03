package pl.prawko.app.data.importing

import java.io.InputStream
import pl.prawko.app.data.media.HostedMediaVersion
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.exam.ExamRules

internal const val PlayQuestionCount = 2_128

internal fun readPlayCatalog(input: InputStream, expectedSha256: String): ParsedCatalog {
    val catalog = parseCatalog(input)
    val bundle = catalog.bundle
    require(catalog.payloadSha256 == expectedSha256) { "Unexpected Play catalog checksum" }
    require(bundle.category == null || bundle.category == "B") { "Unsupported legacy Play category" }
    require("B" in bundle.enabledCategories && bundle.questions.count { "B" in it.categories } == PlayQuestionCount) {
        "Incomplete category B catalog"
    }
    require(bundle.datasetVersion == HostedMediaVersion) { "Catalog does not match the hosted media version" }
    require(bundle.source == "VERIFIED_OFFICIAL") { "Catalog provenance has not been verified" }
    require(bundle.questions.any { question -> question.media.any { it.role == "QUESTION" && it.assetPath != null } }) {
        "The Play catalog needs its question media mappings"
    }
    if (bundle.category == null) {
        require(LicenseCategory.entries.all { category -> bundle.questions.any { category.name in it.categories } }) {
            "The complete catalog must include every supported category"
        }
        for (category in bundle.enabledCategories) {
            val questions = bundle.questions.filter { category in it.categories }
            val playable = questions.filter { q -> q.media.none { it.role == "QUESTION" && it.assetPath == null } }
            require(category == "B" || playable.size == questions.size) { "Missing required media in category $category" }
            require(ExamRules.hasAllQuotas(playable.map { it.type to it.points })) {
                "Not enough questions in the exam groups for category $category"
            }
        }
    }
    return catalog
}
