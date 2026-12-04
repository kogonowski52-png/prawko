package pl.prawko.app.ui.drivercenter

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.net.toUri
import java.net.URI
import pl.prawko.app.domain.drivercenter.OfficialDriverSource

internal enum class DriverPortalResult { OPENED, OFFLINE, NO_BROWSER }

internal class OfficialDriverPortal(
    private val online: () -> Boolean,
    private val launch: (URI) -> Unit,
) {
    fun open(source: OfficialDriverSource): DriverPortalResult {
        if (!online()) return DriverPortalResult.OFFLINE
        return try {
            launch(source.uri)
            DriverPortalResult.OPENED
        } catch (_: ActivityNotFoundException) {
            DriverPortalResult.NO_BROWSER
        } catch (_: SecurityException) {
            DriverPortalResult.NO_BROWSER
        }
    }

    companion object {
        fun forContext(context: Context) = OfficialDriverPortal(
            online = {
                val connection = context.getSystemService(ConnectivityManager::class.java)
                val active = connection?.activeNetwork?.let(connection::getNetworkCapabilities)
                active?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            },
            launch = { url ->
                val intent = Intent(Intent.ACTION_VIEW, url.toASCIIString().toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
                context.startActivity(intent)
            },
        )
    }
}
