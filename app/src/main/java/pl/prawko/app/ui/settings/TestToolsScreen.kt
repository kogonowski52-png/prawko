package pl.prawko.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pl.prawko.app.data.media.MediaDownloader
import pl.prawko.app.data.media.mediaDownloadMessage
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSymbol

@Composable
internal fun TestToolsScreen(
    catalogSettings: @Composable () -> Unit,
    downloader: MediaDownloader?,
    onMediaPacks: () -> Unit,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onBack) { PrawkoIcon(PrawkoSymbol.ARROW_LEFT, contentDescription = "Wróć") }
                Text("Narzędzia testowe", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            }
            catalogSettings()
            OutlinedButton(onClick = onMediaPacks, modifier = Modifier.fillMaxWidth()) { Text("Lokalne paczki multimediów") }
            if (downloader != null && downloader.pinnedIndexSha == null) IndexSettings(downloader)
        }
    }
}

@Composable
private fun IndexSettings(downloader: MediaDownloader) {
    val scope = rememberCoroutineScope()
    var trusting by remember(downloader) { mutableStateOf(false) }
    var result by remember(downloader) { mutableStateOf<String?>(null) }
    var trusted by remember(downloader) { mutableStateOf(false) }
    var failed by remember(downloader) { mutableStateOf(false) }
    LaunchedEffect(downloader) {
        try {
            trusted = downloader.hasTrust()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            result = mediaDownloadMessage(error)
            failed = true
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !trusting) {
            trusting = true
            scope.launch {
                try {
                    downloader.trustLocalIndex(uri)
                    trusted = true
                    failed = false
                    result = "Spis zapisany. Pobieranie uruchomisz w ustawieniach multimediów offline."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failed = true
                    result = mediaDownloadMessage(error)
                } finally {
                    trusting = false
                }
            }
        }
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Spis SHA256SUMS", style = MaterialTheme.typography.titleMedium)
            if (!trusted) Text("Wybierz oryginalny spis potrzebny do weryfikacji paczek z serwera.")
            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !trusting, modifier = Modifier.fillMaxWidth()) {
                Text(if (trusted) "Zmień plik SHA256SUMS" else "Wybierz oryginalny SHA256SUMS")
            }
            result?.let {
                Text(
                    it,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
