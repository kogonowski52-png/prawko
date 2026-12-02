package pl.prawko.app.data.importing

import java.io.InputStream
import pl.prawko.app.data.media.HostedMediaVersion

internal const val PlayQuestionCount = 2_128

internal fun readPlayCatalog(input: InputStream, expectedSha256: String): ParsedCatalog {
    val catalog = parseCatalog(input)
    val bundle = catalog.bundle
    require(catalog.payloadSha256 == expectedSha256) { "Unexpected Play catalog checksum" }
    require(bundle.category == "B" && bundle.questions.size == PlayQuestionCount) { "Incomplete category B catalog" }
    require(bundle.datasetVersion == HostedMediaVersion) { "Catalog does not match the hosted media version" }
    require(bundle.source == "VERIFIED_OFFICIAL") { "Catalog provenance has not been verified" }
    require(bundle.questions.any { question -> question.media.any { it.role == "QUESTION" && it.assetPath != null } }) {
        "The Play catalog needs its question media mappings"
    }
    return catalog
}
