package pl.prawko.app.data.importing

import java.io.InputStream
import pl.prawko.app.data.media.HostedMediaVersion

internal fun readQaCatalog(input: InputStream, expectedSha256: String): ParsedCatalog {
    val catalog = parseCatalog(input)
    val bundle = catalog.bundle
    require(catalog.payloadSha256 == expectedSha256) { "Unexpected QA catalog checksum" }
    require(bundle.source == "VERIFIED_OFFICIAL") { "QA requires a verified official catalog" }
    require(bundle.datasetVersion == HostedMediaVersion) { "QA catalog does not match the hosted media version" }
    require(bundle.category == null && bundle.enabledCategories.isNotEmpty()) { "QA requires enabledCategories in schema version 2" }
    return catalog
}
