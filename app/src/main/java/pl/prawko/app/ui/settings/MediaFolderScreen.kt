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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.prawko.app.data.media.MediaFolderImport
import pl.prawko.app.data.media.MediaImportPlan
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol

@Composable
internal fun MediaFolderScreen(version: String, importer: MediaFolderImport, onBack: () -> Unit) {
    val factory = remember(version, importer) { viewModelFactory { initializer { MediaFolderViewModel(version, importer) } } }
    val model: MediaFolderViewModel = viewModel(key = "media-folder-$version", factory = factory)
    val state by model.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(model::selectFolder)
    }
    LifecycleStartEffect(model) {
        onStopOrDispose { model.pause() }
    }
    val view = LocalView.current
    DisposableEffect(view, state.busy) {
        val wasOn = view.keepScreenOn
        if (state.busy) view.keepScreenOn = true
        onDispose { view.keepScreenOn = wasOn }
    }
    MediaFolderContent(
        version = version,
        state = state,
        onBack = {
            model.pause()
            onBack()
        },
        onChoose = { picker.launch(null) },
        onRefresh = model::refresh,
        onInstall = model::install,
        onPause = model::pause,
    )
}

@Composable
internal fun MediaFolderContent(
    version: String,
    state: MediaFolderState,
    onBack: () -> Unit,
    onChoose: () -> Unit,
    onRefresh: () -> Unit,
    onInstall: () -> Unit,
    onPause: () -> Unit,
) {
    val plan = state.plan
    val issues = plan?.packs.orEmpty().mapNotNull { pack -> pack.issue?.let { pack.checksum.name to it.message } } +
        plan?.unexpectedZips.orEmpty().map { it to "Tego ZIP-a brakuje w spisie SHA256SUMS." }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = onBack) {
                        PrawkoIcon(PrawkoSymbol.ARROW_LEFT, contentDescription = "Wróć")
                    }
                    Text(
                        "Importuj cały folder",
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }
            item {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(version, style = MaterialTheme.typography.titleMedium)
                        Text(
                            plan?.let { "Folder ${it.folderName}" } ?: "Wybierz podfolder z plikiem SHA256SUMS i paczkami ZIP.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (state.sessionOnly) {
                            Text("Po ponownym otwarciu aplikacji wybierz ten folder jeszcze raz.", style = MaterialTheme.typography.bodyMedium)
                        }
                        OutlinedButton(onClick = onChoose, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.selected) "Zmień folder" else "Wybierz folder")
                        }
                    }
                }
            }
            if (state.work == MediaFolderWork.INSPECTING) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Sprawdzam folder i zapisane paczki…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
            if (plan != null) {
                item { MediaFolderProgress(plan, state.currentPack) }
                if (!plan.complete) {
                    item { MediaFolderStorage(plan) }
                }
            }
            if (state.paused || state.error != null) {
                item {
                    Text(
                        state.error ?: "Import wstrzymany. Ukończone paczki są zapisane.",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (state.error == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (state.work == MediaFolderWork.INSTALLING) {
                item {
                    OutlinedButton(onClick = onPause, modifier = Modifier.fillMaxWidth()) { Text("Wstrzymaj instalację") }
                }
            } else if (plan != null && !plan.complete) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val retry = plan.hasInstallFailures
                        val canRetry = retry && plan.missingCount == 0 && plan.availableBytes >= plan.requiredBytes
                        val label = when {
                            retry -> "Ponów nieudane"
                            state.paused || plan.installedCount > 0 -> "Wznów instalację"
                            else -> "Zainstaluj wszystkie paczki"
                        }
                        PrawkoPrimaryButton(
                            text = label,
                            onClick = onInstall,
                            enabled = !state.busy && (plan.readyToInstall || canRetry),
                            modifier = Modifier.fillMaxWidth(),
                            symbol = PrawkoSymbol.ARCHIVE,
                        )
                        Text(
                            "Zostaw ten ekran otwarty. Wyjście lub zablokowanie telefonu wstrzyma import.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (state.selected && !state.busy && (plan == null || !plan.complete)) {
                item {
                    OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) { Text("Sprawdź folder ponownie") }
                }
            }
            if (issues.isNotEmpty()) {
                item { PrawkoSectionLabel("Paczki do sprawdzenia") }
                items(issues) { (name, reason) ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(name, style = MaterialTheme.typography.titleSmall)
                            Text(reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaFolderProgress(plan: MediaImportPlan, currentPack: String?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (plan.complete) colors.secondaryContainer else colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "${plan.installedCount}/${plan.packs.size} paczek",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineSmall,
            )
            LinearProgressIndicator(progress = { plan.installedCount.toFloat() / plan.packs.size }, modifier = Modifier.fillMaxWidth())
            Text("Pliki w sprawdzonych paczkach · ${plan.verifiedFileCount}", style = MaterialTheme.typography.bodyMedium)
            if (currentPack != null) {
                Text(currentPack, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (plan.complete) {
                Text(
                    "Wszystkie paczki zapisane. Możesz usunąć skopiowane ZIP-y z folderu na telefonie.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun MediaFolderStorage(plan: MediaImportPlan) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pliki i pamięć", style = MaterialTheme.typography.titleMedium)
            val size = if (plan.hasUnknownSizes) "do ${mediaSize(plan.archiveBytes)}" else mediaSize(plan.archiveBytes)
            Text("ZIP-y w folderze · ${plan.zipCount}", style = MaterialTheme.typography.bodyMedium)
            Text("Rozmiar paczek ze spisu · $size", style = MaterialTheme.typography.bodyMedium)
            Text("Brakujące · ${plan.missingCount}  |  Błędne · ${plan.invalidCount}", style = MaterialTheme.typography.bodyMedium)
            Text("Wolne miejsce · ${mediaSize(plan.availableBytes)}", style = MaterialTheme.typography.bodyMedium)
            Text("Szacowane miejsce na pozostałe paczki · ${mediaSize(plan.requiredBytes)}", style = MaterialTheme.typography.bodyMedium)
            if (plan.availableBytes < plan.requiredBytes) {
                Text(
                    "Zwolnij miejsce lub użyj mniejszego folderu z paczkami i odpowiadającym im plikiem SHA256SUMS.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
