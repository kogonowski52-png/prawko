package pl.prawko.app.ui.navigation

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.primaryMediaReference
import pl.prawko.app.ui.settings.OfflineSettingsSummary
import pl.prawko.app.ui.settings.SettingsScreen

private data class CatalogSettingsOverview(val questionCount: Int?, val offline: OfflineSettingsSummary)

@Composable
internal fun SettingsDestination(
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
    version: String?,
    features: PrawkoFeatures,
    appVersion: String,
    privacyUrl: String?,
    onDownload: () -> Unit,
    onTestTools: (() -> Unit)?,
    onPremium: (() -> Unit)? = null,
    premiumActive: Boolean = false,
    showOffline: Boolean = true,
    category: LicenseCategory = LicenseCategory.B,
    onCategories: (() -> Unit)? = null,
    premiumDetails: (@Composable () -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val overview by produceState<CatalogSettingsOverview?>(null, version, features, showOffline) {
        value = null
        value = if (!showOffline) null else if (version == null) {
            CatalogSettingsOverview(0, OfflineSettingsSummary("Zdjęcia i filmy pojawią się po dodaniu pytań."))
        } else {
            try {
                withContext(Dispatchers.IO) { features.settingsOverview(version, category) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                CatalogSettingsOverview(null, OfflineSettingsSummary("Nie udało się sprawdzić dostępności zdjęć i filmów."))
            }
        }
    }
    SettingsScreen(
        appearance = appearance,
        onAppearanceChange = onAppearanceChange,
        appVersion = appVersion,
        questionCount = overview?.questionCount,
        offlineMedia = overview?.offline ?: OfflineSettingsSummary("Sprawdzam dostępność zdjęć i filmów…"),
        onDownload = onDownload,
        onTestTools = onTestTools,
        onPremium = onPremium,
        premiumActive = premiumActive,
        premiumDetails = premiumDetails,
        showOffline = showOffline,
        category = category,
        onCategories = onCategories,
        onPrivacyPolicy = privacyUrl?.let { url ->
            {
                try {
                    uriHandler.openUri(url)
                } catch (_: IllegalArgumentException) {
                    Toast.makeText(context, "Nie udało się otworzyć polityki prywatności.", Toast.LENGTH_SHORT).show()
                }
            }
        },
    )
}

private suspend fun PrawkoFeatures.settingsOverview(version: String, category: LicenseCategory): CatalogSettingsOverview {
    val questions = questionRepository.observeQuestions(version).first()
    val offline = if (mediaDownloader?.version == version) {
        val status = mediaDownloader.offlineStatus()
        when {
            status.total > 0 && status.installed == status.total -> OfflineSettingsSummary()
            !status.canDownload -> OfflineSettingsSummary(
                if (catalogPreviewSettings != null) "Pobieranie wymaga jednorazowej konfiguracji wersji testowej."
                else "Pobieranie jest teraz niedostępne.",
            )
            status.installed > 0 -> OfflineSettingsSummary("Zapisano ${status.installed} z ${status.total} paczek", "Dokończ pobieranie")
            else -> OfflineSettingsSummary("Zdjęcia i filmy otwierają się automatycznie przy połączeniu z internetem.", "Pobierz multimedia do nauki offline")
        }
    } else {
        val withMedia = questions.filter { it.primaryMediaReference != null }.distinctBy { it.primaryMediaReference }
        when {
            withMedia.isEmpty() -> OfflineSettingsSummary("Ten katalog zawiera pytania tekstowe.")
            mediaRepository.availableQuestions(withMedia, online = false).size == withMedia.size -> OfflineSettingsSummary()
            category != LicenseCategory.B && catalogPreviewSettings == null ->
                OfflineSettingsSummary("Zdjęcia i filmy tej kategorii pobierają się podczas nauki i egzaminu.")
            else -> OfflineSettingsSummary("Część zdjęć lub filmów jest niedostępna.")
        }
    }
    return CatalogSettingsOverview(questions.size, offline)
}
