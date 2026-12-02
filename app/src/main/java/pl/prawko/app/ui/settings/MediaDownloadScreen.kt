package pl.prawko.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.prawko.app.data.media.MediaDownloadPlan
import pl.prawko.app.data.media.MediaDownloader
import pl.prawko.app.data.media.MediaNetwork
import pl.prawko.app.data.media.MediaPackDownloadProgress
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol

@Composable
internal fun MediaDownloadScreen(downloader: MediaDownloader, onBack: () -> Unit) {
    val factory = remember(downloader) { viewModelFactory { initializer { MediaDownloadViewModel(downloader) } } }
    val model: MediaDownloadViewModel = viewModel(key = "media-download-${downloader.version}", factory = factory)
    val state by model.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::selectIndex)
    }
    LifecycleStartEffect(model) {
        model.enter()
        onStopOrDispose { model.leave() }
    }
    val view = LocalView.current
    val transferring = state.work == MediaDownloadWork.DOWNLOADING
    DisposableEffect(view, transferring) {
        val wasOn = view.keepScreenOn
        if (transferring) view.keepScreenOn = true
        onDispose { view.keepScreenOn = wasOn }
    }

    val plan = state.plan
    val failures = plan?.packs.orEmpty().filter { it.installedFiles == null && it.problem != null }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = { model.leave(); onBack() }) {
                        PrawkoIcon(PrawkoSymbol.ARROW_LEFT, contentDescription = "Wróć")
                    }
                    Text("Pobierz multimedia", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                }
                Text(downloader.version, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (plan != null) item { DownloadProgress(plan, state.active) }
            if (state.work != null && state.active == null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val status = when (state.work) {
                            MediaDownloadWork.RESTORING -> "Sprawdzam zapisane paczki…"
                            MediaDownloadWork.TRUSTING -> "Wczytuję oryginalny spis…"
                            else -> "Sprawdzam spis i rozmiary paczek…"
                        }
                        Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            if (state.error != null || state.paused) {
                item {
                    Text(
                        state.error ?: "Pobieranie wstrzymane. Ukończone paczki są zapisane.",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (plan != null && !plan.complete) item { DownloadStorage(plan) }
            if (plan?.complete != true) {
                item {
                    DownloadNetwork(state, model::setWifiOnly)
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.work?.usesNetwork == true) {
                            OutlinedButton(onClick = model::pause, modifier = Modifier.fillMaxWidth()) { Text("Pauza") }
                        } else if (state.trusted) {
                            val canDownload = plan?.nextPackBytes != null
                            val label = when {
                                !canDownload && (state.error != null || failures.isNotEmpty()) -> "Ponów sprawdzanie"
                                !canDownload -> "Sprawdź paczki"
                                state.error != null || failures.isNotEmpty() -> "Ponów pobieranie"
                                state.paused || (plan?.installedCount ?: 0) > 0 -> "Wznów pobieranie"
                                else -> "Pobierz paczki"
                            }
                            PrawkoPrimaryButton(
                                text = label,
                                onClick = if (canDownload) model::download else model::checkPacks,
                                enabled = !state.busy && state.canConnect,
                                modifier = Modifier.fillMaxWidth(),
                                symbol = PrawkoSymbol.DOWNLOAD,
                            )
                        }
                        if (state.trusted) {
                            Text(
                                "Wyjście z ekranu lub blokada telefonu wstrzyma pobieranie. Ukończone paczki będą działać offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (downloader.pinnedIndexSha == null && plan?.complete != true) {
                item {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Spis SHA256SUMS", style = MaterialTheme.typography.titleMedium)
                            if (!state.trusted && state.work != MediaDownloadWork.RESTORING) {
                                Text("Wskaż oryginalny plik z Windowsa, aby aplikacja mogła zweryfikować spis z serwera.")
                            }
                            OutlinedButton(
                                onClick = { picker.launch(arrayOf("*/*")) },
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(if (state.trusted) "Zmień plik SHA256SUMS" else "Wybierz oryginalny SHA256SUMS") }
                        }
                    }
                }
            }
            if (failures.isNotEmpty()) {
                item { PrawkoSectionLabel("Paczki do sprawdzenia") }
                items(failures, key = { it.checksum.name }) { pack ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(pack.checksum.name, style = MaterialTheme.typography.titleSmall)
                            Text(requireNotNull(pack.problem), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadProgress(plan: MediaDownloadPlan, active: MediaPackDownloadProgress?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (plan.complete) colors.secondaryContainer else colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${plan.installedCount}/${plan.packs.size} paczek", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineSmall)
            LinearProgressIndicator(progress = { plan.installedCount.toFloat() / plan.packs.size }, modifier = Modifier.fillMaxWidth())
            val total = plan.totalBytes
            val done = plan.installedBytes
            if (total != null && done != null) {
                Text("Gotowe paczki · ${transferSize(done)} z ${transferSize(total)}", style = MaterialTheme.typography.bodyMedium)
            }
            Text("Pliki offline · ${plan.fileCount}", style = MaterialTheme.typography.bodyMedium)
            if (plan.complete) Text("Multimedia są gotowe do użycia offline.", style = MaterialTheme.typography.bodyMedium)
            if (active != null) {
                Text(if (active.verifying) "Sprawdzam i instaluję" else "Pobieram", style = MaterialTheme.typography.titleSmall)
                Text(active.name, style = MaterialTheme.typography.bodySmall)
                if (!active.verifying) {
                    LinearProgressIndicator(
                        progress = { active.receivedBytes.toFloat() / active.totalBytes },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("${transferSize(active.receivedBytes)} z ${transferSize(active.totalBytes)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DownloadStorage(plan: MediaDownloadPlan) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Pamięć telefonu", style = MaterialTheme.typography.titleMedium)
            Text("Wolne · ${mediaSize(plan.freeBytes)}", style = MaterialTheme.typography.bodyMedium)
            Text("Pozostałe paczki z zapasem · ok. ${mediaSize(plan.remainingBytes)}", style = MaterialTheme.typography.bodyMedium)
            val next = plan.nextPackBytes
            if (next != null && plan.freeBytes < next) {
                Text("Na następną paczkę potrzeba ${mediaSize(next)}.", color = MaterialTheme.colorScheme.error)
            } else if (plan.freeBytes < plan.remainingBytes) {
                Text("Pobieranie zatrzyma się, gdy zabraknie miejsca na kolejną paczkę.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DownloadNetwork(state: MediaDownloadState, onWifi: (Boolean) -> Unit) {
    val label = when (state.network) {
        MediaNetwork.WIFI -> "Połączono z Wi-Fi"
        MediaNetwork.OTHER -> if (state.wifiOnly) "Połącz telefon z Wi-Fi" else "Połączono przez inną sieć"
        MediaNetwork.OFFLINE -> "Brak połączenia z internetem"
        null -> "Sprawdzam połączenie…"
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().toggleable(state.wifiOnly, enabled = !state.busy, role = Role.Switch, onValueChange = onWifi)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Tylko Wi-Fi", style = MaterialTheme.typography.titleMedium)
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = state.wifiOnly, onCheckedChange = null, enabled = !state.busy)
        }
    }
}

private fun transferSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KiB"
    else -> mediaSize(bytes)
}
