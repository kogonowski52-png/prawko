package pl.prawko.app.data.media

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val HostedMediaVersion = "DEMO-2026-07-B-MEDIA-2"
internal const val HostedMediaPackCount = 60
internal const val HostedMediaBaseUrl = "https://autofence.pl/prawko-media/"

internal class MediaDownloadException(message: String, val fileUnavailable: Boolean = false) : IOException(message)

internal class MediaHttpsTransport(
    private val openConnection: (URL, wifiOnly: Boolean) -> HttpURLConnection,
) {
    suspend fun index(version: String, wifiOnly: Boolean): ByteArray = request(version, MEDIA_CHECKSUM_FILE, wifiOnly) {
        val length = contentLength(MAX_CHECKSUM_BYTES.toLong())
        val bytes = inputStream.use(::readMediaIndex)
        if (length != null && length != bytes.size.toLong()) throw MediaDownloadException("Odebrano niepełny spis SHA256SUMS.")
        bytes
    }

    suspend fun archiveSize(version: String, name: String, wifiOnly: Boolean): Long = request(version, name, wifiOnly, "HEAD") {
        contentLength(MAX_MEDIA_PACK_BYTES)
            ?: throw MediaDownloadException("Serwer nie podał rozmiaru ZIP-a.", fileUnavailable = true)
    }

    suspend fun <T> archive(
        version: String,
        name: String,
        size: Long,
        wifiOnly: Boolean,
        install: suspend (InputStream) -> T,
    ): T = request(version, name, wifiOnly) {
        if (contentLength(MAX_MEDIA_PACK_BYTES) != size) {
            throw MediaDownloadException("Rozmiar ZIP-a z serwera różni się od zapowiedzianego.", fileUnavailable = true)
        }
        inputStream.use { install(it) }
    }

    private suspend fun <T> request(
        version: String,
        name: String,
        wifiOnly: Boolean,
        method: String = "GET",
        read: suspend HttpURLConnection.() -> T,
    ): T = withContext(Dispatchers.IO) {
        val connection = openConnection(mediaHttpsUrl(version, name), wifiOnly).apply {
            requestMethod = method
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("Accept-Encoding", "identity")
        }
        coroutineScope {
            val closeOnCancel = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    connection.disconnect()
                }
            }
            try {
                connection.checkResponse()
                ensureActive()
                connection.read()
            } finally {
                closeOnCancel.cancel()
            }
        }
    }
}

internal fun mediaHttpsUrl(version: String, name: String): URL {
    require(MediaVersionPattern.matches(version)) { "Nieprawidłowa wersja katalogu." }
    require(name == MEDIA_CHECKSUM_FILE || mediaPackNamePattern(version).matches(name)) { "Nieprawidłowa nazwa paczki." }
    return URL("$HostedMediaBaseUrl$version/$name")
}

private fun HttpURLConnection.checkResponse() {
    val status = responseCode
    if (status != HttpURLConnection.HTTP_OK) {
        throw when (status) {
            in 300..399 -> MediaDownloadException("Serwer zwrócił przekierowanie (HTTP $status).")
            404 -> MediaDownloadException("Brak pliku na serwerze (HTTP 404).", fileUnavailable = true)
            429 -> {
                val wait = getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.takeIf { it > 0 }
                val hint = wait?.let { "Ponów próbę za co najmniej $it s." } ?: "Ponów próbę za chwilę."
                MediaDownloadException("Serwer ograniczył liczbę żądań (HTTP 429). $hint")
            }
            in 500..599 -> MediaDownloadException("Serwer jest chwilowo niedostępny (HTTP $status).")
            else -> MediaDownloadException("Serwer odrzucił żądanie (HTTP $status).")
        }
    }
    val type = getHeaderField("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
    if (type == "text/html" || type == "application/xhtml+xml") {
        throw MediaDownloadException("Serwer zwrócił stronę HTML zamiast pliku.", fileUnavailable = true)
    }
    if (getHeaderField("Content-Encoding")?.equals("identity", ignoreCase = true) == false) {
        throw MediaDownloadException("Serwer zmienił kodowanie przesyłanego pliku.", fileUnavailable = true)
    }
}

private fun HttpURLConnection.contentLength(limit: Long): Long? {
    val value = getHeaderField("Content-Length") ?: return null
    return value.trim().toLongOrNull()?.takeIf { it in 1..limit }
        ?: throw MediaDownloadException("Rozmiar pliku w odpowiedzi serwera jest nieprawidłowy.", fileUnavailable = true)
}

internal fun readMediaIndex(input: InputStream): ByteArray = ChecksumInput(input).readBytes()

internal fun mediaDownloadMessage(error: Exception): String = when (error) {
    is MediaDownloadException -> requireNotNull(error.message)
    is SocketTimeoutException -> "Serwer nie odpowiedział na czas. Sprawdź połączenie i ponów próbę."
    is SSLException -> "Nie udało się potwierdzić bezpiecznego połączenia HTTPS z serwerem."
    is IOException -> if (error is java.nio.charset.CharacterCodingException || error is java.util.zip.ZipException) {
        mediaImportMessage(error)
    } else {
        "Przerwano odczyt lub zapis pliku. Sprawdź połączenie i wolne miejsce, a następnie ponów próbę."
    }
    else -> mediaImportMessage(error)
}
