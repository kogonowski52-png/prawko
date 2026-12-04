package pl.prawko.app.domain.drivercenter

import java.net.URI

internal enum class OfficialDriverSource(val label: String, private val address: String) {
    INFO_KIEROWCA("Info‑Kierowca", "https://info-kierowca.pl/"),
    GOV_GUIDE("gov.pl · Uzyskaj prawo jazdy", "https://www.gov.pl/web/gov/uzyskaj-prawo-jazdy"),
    DRIVER_RIGHTS("mObywatel · Uprawnienia kierowcy", "https://info.mobywatel.gov.pl/uslugi/uprawnienia-kierowcy"),
    DRIVER_ACT("ELI · Ustawa o kierujących pojazdami", "https://eli.gov.pl/eli/DU/2011/151/ogl"),
    TRANSPORT_ACT("ELI · Ustawa o transporcie drogowym", "https://eli.gov.pl/eli/DU/2001/1371/ogl"),
    QUALIFICATION_RULES("ELI · Szkolenie i egzaminy kierowców zawodowych", "https://eli.gov.pl/eli/DU/2022/739/ogl"),
    EXAM_RULES("ELI · Egzaminowanie kandydatów na kierowców", "https://eli.gov.pl/eli/DU/2023/2659/ogl"),
    ;

    val uri: URI
        get() = requireNotNull(validated(address))

    companion object {
        private val hosts = setOf("info-kierowca.pl", "www.gov.pl", "info.mobywatel.gov.pl", "eli.gov.pl")

        fun validated(address: String): URI? {
            val uri = runCatching { URI(address) }.getOrNull() ?: return null
            return uri.takeIf {
                it.scheme == "https" && it.host in hosts && it.userInfo == null && it.port == -1 &&
                    it.query == null && it.fragment == null && entries.any { source -> source.address == address }
            }
        }
    }
}
