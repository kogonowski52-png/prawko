package pl.prawko.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pl.prawko.app.domain.Appearance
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
    onDownload: () -> Unit,
    onTestTools: (() -> Unit)?,
) {
    val overview by produceState<CatalogSettingsOverview?>(null, version, features) {
        value = null
        value = if (version == null) {
            CatalogSettingsOverview(0, OfflineSettingsSummary("Zdjęcia i filmy pojawią się po dodaniu pytań."))
        } else {
            try {
                withContext(Dispatchers.IO) { features.settingsOverview(version) }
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
    )
}

private suspend fun PrawkoFeatures.settingsOverview(version: String): CatalogSettingsOverview {
    val questions = questionRepository.observeQuestions(version).first()
    val offline = if (mediaDownloader?.version == version) {
        val status = mediaDownloader.offlineStatus()
        when {
            status.total > 0 && status.installed == status.total -> OfflineSettingsSummary()
            !status.canDownload -> OfflineSettingsSummary("Pobieranie wymaga jednorazowej konfiguracji wersji testowej.")
            status.installed > 0 -> OfflineSettingsSummary("Zapisano ${status.installed} z ${status.total} paczek", "Dokończ pobieranie")
            else -> OfflineSettingsSummary("Zapisz zdjęcia i filmy do nauki bez internetu.", "Pobierz multimedia")
        }
    } else {
        val withMedia = questions.filter { it.primaryMediaReference != null }.distinctBy { it.primaryMediaReference }
        when {
            withMedia.isEmpty() -> OfflineSettingsSummary("Ten katalog zawiera pytania tekstowe.")
            withMedia.all { mediaRepository.hasRequiredMedia(it) } -> OfflineSettingsSummary()
            else -> OfflineSettingsSummary("Część zdjęć lub filmów jest niedostępna.")
        }
    }
    return CatalogSettingsOverview(questions.size, offline)
}
