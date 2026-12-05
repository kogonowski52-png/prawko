package pl.prawko.app.data.premium

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

internal const val MaxProofBytes = 8_192
internal val ProofIdFormat = Regex("[A-Za-z0-9_-]{43}")

internal class PremiumDevice(context: Context) {
    private val identity = AtomicFile(File(context.noBackupFilesDir, "premium-installation"))
    private val network = context.getSystemService(ConnectivityManager::class.java)
    private val boot = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
    } catch (_: SecurityException) {
        null
    }

    val installationId: String by lazy {
        val saved = try { identity.readBounded(MaxProofBytes) } catch (_: ProofTooLarge) { null }
        saved?.decodeToString()?.takeIf(ProofIdFormat::matches)
            ?: randomProofId().also { identity.writeAtomically(it.encodeToByteArray()) }
    }

    fun clock() = BillingClock(SystemClock.elapsedRealtime(), boot)

    fun online() = network.getNetworkCapabilities(network.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

internal fun AtomicFile.readBounded(limit: Int): ByteArray? = try {
    openRead().use { input -> input.readLimited(limit) }
} catch (_: FileNotFoundException) {
    null
}

internal fun AtomicFile.writeAtomically(value: ByteArray) {
    val pending = startWrite()
    try {
        pending.write(value)
        finishWrite(pending)
    } catch (error: IOException) {
        failWrite(pending)
        throw error
    }
}

private class ProofTooLarge : IOException("Saved response exceeds the size limit")

internal fun InputStream.readLimited(limit: Int): ByteArray {
    val buffer = ByteArray(limit + 1)
    var count = 0
    while (count < buffer.size) {
        val read = read(buffer, count, buffer.size - count)
        if (read < 0) break
        count += read
    }
    if (count > limit) throw ProofTooLarge()
    return buffer.copyOf(count)
}
