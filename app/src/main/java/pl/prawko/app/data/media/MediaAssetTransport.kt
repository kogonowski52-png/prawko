package pl.prawko.app.data.media

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

internal fun hostedAssetUrl(path: String): URL {
    require(MediaPathPattern.matches(path))
    return URL("$HostedMediaBaseUrl$HostedMediaVersion/$path")
}

internal class MediaAssetTransport(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    fun open(path: String, position: Long = 0, length: Long? = null): MediaAssetRead {
        require(position in 0 until MAX_MEDIA_BYTES && (length == null || length in 1..MAX_MEDIA_BYTES))
        val range = position != 0L || length != null
        val lastByte = length?.let { position + it - 1 }
        val connection = openConnection(hostedAssetUrl(path))
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (range) connection.setRequestProperty("Range", "bytes=$position-${lastByte ?: ""}")

            val status = connection.responseCode
            if (status != if (range) HttpURLConnection.HTTP_PARTIAL else HttpURLConnection.HTTP_OK) {
                throw IOException("Serwer multimediów odpowiedział HTTP $status.")
            }
            val expectedType = if (path.endsWith(".jpg")) "image/jpeg" else "video/mp4"
            val type = connection.contentType?.substringBefore(';')?.trim()
            val encoding = connection.contentEncoding
            if (!expectedType.equals(type, ignoreCase = true) || (encoding != null && !encoding.equals("identity", true))) {
                throw IOException("Nieprawidłowy format odpowiedzi serwera multimediów.")
            }
            val bytes = connection.getHeaderField("Content-Length")?.toLongOrNull()
                ?.takeIf { it in 1..MAX_MEDIA_BYTES } ?: throw IOException("Brak prawidłowego rozmiaru materiału.")
            val total = if (range) {
                val parts = ContentRange.matchEntire(connection.getHeaderField("Content-Range").orEmpty())?.groupValues
                val start = parts?.get(1)?.toLongOrNull()
                val end = parts?.get(2)?.toLongOrNull()
                val size = parts?.get(3)?.toLongOrNull()
                if (size == null || size !in 1..MAX_MEDIA_BYTES || start != position ||
                    end == null || end != minOf(lastByte ?: (size - 1), size - 1) || end < position ||
                    bytes != end - position + 1
                ) {
                    throw IOException("Serwer zwrócił nieprawidłowy zakres filmu.")
                }
                size
            } else {
                bytes
            }
            return MediaAssetRead(connection.inputStream, bytes, total, connection::disconnect)
        } catch (failure: Exception) {
            connection.disconnect()
            throw failure
        }
    }

    private companion object {
        val ContentRange = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)")
    }
}

internal class MediaAssetRead(
    private val input: InputStream,
    val length: Long,
    val assetLength: Long = length,
    private val onClose: () -> Unit = {},
) : AutoCloseable {
    private var remaining = length

    fun read(buffer: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        if (remaining == 0L) return -1
        val received = input.read(buffer, offset, minOf(count.toLong(), remaining).toInt())
        if (received < 0) throw EOFException("Pobieranie materiału przerwano.")
        remaining -= received
        return received
    }

    override fun close() {
        try {
            input.close()
        } finally {
            onClose()
        }
    }
}
