package pl.prawko.app.data.media

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Only complete, SHA-256 verified objects enter the offline cache. */
internal class OnlineMediaStore(
    private val directory: File,
    private val transport: MediaAssetTransport,
    private val budget: Long = 256L * 1024 * 1024,
) {
    private data class FileStamp(val length: Long, val modified: Long)

    private val writers = ConcurrentHashMap<String, Semaphore>()
    private val verified = ConcurrentHashMap<String, FileStamp>()
    private val entries = Any()

    private val cacheDirectory: File by lazy {
        directory.listFiles().orEmpty().filter { it.name.endsWith(".part") }.forEach { it.delete() }
        directory
    }

    fun cachedPaths(): Set<String> = directory.list().orEmpty().mapNotNullTo(hashSetOf()) { name ->
        "media/$name".takeIf(MediaPathPattern::matches)
    }

    fun cached(path: String, checkpoint: () -> Unit = {}): File? {
        val permit = acquire(path)
        return try {
            verifiedFile(path, checkpoint)
        } finally {
            permit.release()
        }
    }

    private fun verifiedFile(path: String, checkpoint: () -> Unit = {}): File? {
        val hash = requireNotNull(MediaPathPattern.matchEntire(path)).groupValues[1]
        val file = File(directory, path.substringAfter('/'))
        if (!file.isFile || file.length() !in 1..MAX_MEDIA_BYTES) return null
        val stamp = FileStamp(file.length(), file.lastModified())
        if (stamp != verified[path]) {
            val result = try {
                file.inputStream().buffered().use { copyAndHash(it, null, stamp.length, checkpoint) }
            } catch (failure: IOException) {
                if (!file.exists()) return null
                throw failure
            } catch (_: IllegalArgumentException) {
                remove(path)
                return null
            }
            if (result.hash != hash || result.size != stamp.length) {
                remove(path)
                return null
            }
        }
        synchronized(entries) {
            if (!file.isFile) return null
            file.setLastModified(System.currentTimeMillis())
            verified[path] = FileStamp(file.length(), file.lastModified())
        }
        return file
    }

    fun fetch(path: String, checkpoint: () -> Unit): File {
        val permit = acquire(path)
        try {
            verifiedFile(path, checkpoint)?.let { return it }
            transport.open(path).use { response ->
                val pending = PendingAsset(path, response.assetLength)
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                try {
                    while (true) {
                        checkpoint()
                        val size = response.read(buffer, 0, buffer.size)
                        if (size == -1) break
                        pending.write(buffer, 0, size)
                    }
                    return pending.finish() ?: throw IOException("Brak miejsca na zapis materiału.")
                } finally {
                    pending.close()
                }
            }
        } finally {
            permit.release()
        }
    }

    /**
     * Seeks go upstream as HTTP ranges. Only a contiguous read of the entire file can be
     * verified and retained. An incomplete read or a seek never publishes partial bytes.
     */
    fun openVideo(path: String, position: Long, length: Long?): MediaAssetRead {
        require(path.endsWith(".mp4"))
        val permit = acquire(path)
        try {
            val cached = verifiedFile(path)
            if (cached != null) {
                val stream = cached.inputStream()
                try {
                    val size = stream.channel.size()
                    if (position >= size) throw EOFException("Pozycja poza filmem.")
                    stream.channel.position(position)
                    return MediaAssetRead(stream, minOf(length ?: size, size - position), size, permit::release)
                } catch (failure: Exception) {
                    stream.close()
                    throw failure
                }
            }
            val remote = transport.open(path, position, length)
            val canVerify = position == 0L && remote.length == remote.assetLength
            val pending = if (canVerify) PendingAsset(path, remote.assetLength) else null
            val input = object : InputStream() {
                private var received = 0L

                override fun read(): Int {
                    val byte = ByteArray(1)
                    return if (read(byte, 0, 1) == 1) byte[0].toInt() and 0xff else -1
                }

                override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                    val size = remote.read(buffer, offset, count)
                    if (size > 0) {
                        pending?.write(buffer, offset, size)
                        received += size
                        if (received == remote.length) pending?.finish()
                    }
                    return size
                }

                override fun close() {
                    try {
                        pending?.close()
                    } finally {
                        remote.close()
                    }
                }
            }
            return MediaAssetRead(input, remote.length, remote.assetLength, permit::release)
        } catch (failure: Exception) {
            permit.release()
            throw failure
        }
    }

    fun remove(path: String) {
        require(MediaPathPattern.matches(path))
        synchronized(entries) {
            verified.remove(path)
            File(directory, path.substringAfter('/')).delete()
        }
    }

    private fun acquire(path: String): Semaphore {
        require(MediaPathPattern.matches(path))
        val permit = writers.getOrPut(path) { Semaphore(1, true) }
        try {
            if (!permit.tryAcquire(12, TimeUnit.SECONDS)) throw IOException("Materiał jest już pobierany.")
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Pobieranie materiału przerwano.", interrupted)
        }
        return permit
    }

    private inner class PendingAsset(private val path: String, private val size: Long) : AutoCloseable {
        private val expected = requireNotNull(MediaPathPattern.matchEntire(path)).groupValues[1]
        private val digest = MessageDigest.getInstance("SHA-256")
        private val staged = if (size <= budget) {
            try {
                cacheDirectory.mkdirs()
                File.createTempFile("asset-", ".part", cacheDirectory)
            } catch (_: IOException) {
                null
            }
        } else {
            null
        }
        private var output = staged?.let { file ->
            try {
                file.outputStream().buffered()
            } catch (_: IOException) {
                null
            }
        }

        fun write(buffer: ByteArray, offset: Int, count: Int) {
            digest.update(buffer, offset, count)
            try {
                output?.write(buffer, offset, count)
            } catch (_: IOException) {
                discardOutput()
            }
        }

        fun finish(): File? {
            if (digest.hexDigest() != expected) throw IOException("Treść pobranego materiału nie jest zgodna z katalogiem.")
            val temporary = staged ?: return null
            val destination = File(directory, path.substringAfter('/'))
            val stream = output ?: return null
            try {
                stream.close()
            } catch (_: IOException) {
                return null
            } finally {
                output = null
            }
            if (temporary.length() != size) return null
            synchronized(entries) {
                val previous = directory.listFiles().orEmpty().filter { file ->
                    file != destination && MediaPathPattern.matches("media/${file.name}")
                }
                var used = size + previous.sumOf { it.length() }
                for (file in previous.sortedBy { it.lastModified() }) {
                    if (used <= budget) break
                    val length = file.length()
                    if (file.delete()) {
                        used -= length
                        verified.remove("media/${file.name}")
                    }
                }
                if (used > budget || !temporary.renameTo(destination)) return null
                destination.setLastModified(System.currentTimeMillis())
                verified[path] = FileStamp(size, destination.lastModified())
            }
            return destination
        }

        override fun close() {
            discardOutput()
        }

        private fun discardOutput() {
            val stream = output
            output = null
            try {
                stream?.close()
            } catch (_: IOException) {
                // Incomplete files are never published.
            } finally {
                staged?.delete()
            }
        }
    }
}
