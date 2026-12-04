package pl.prawko.app.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.study.StudySpeechRate
import pl.prawko.app.domain.study.StudySpeechSettings
import pl.prawko.app.domain.study.studySpeechText

internal data class StudySpeechControlsConfig(
    val settings: StudySpeechSettings,
    val onRateChange: (StudySpeechRate) -> Unit,
    val onAutomaticChange: (Boolean) -> Unit,
)

@Composable
internal fun rememberStudySpeechPlayer(): StudySpeechPlayer {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(context, lifecycle) { StudySpeechPlayer(context) }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player.stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.close()
        }
    }
    return player
}

@Composable
internal fun StudySpeechButtons(question: Question, player: StudySpeechPlayer, controls: StudySpeechControlsConfig) {
    val text = remember(question) { question.studySpeechText() }
    val settings = controls.settings
    var showSettings by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(player, question) { onDispose { player.stop() } }
    LaunchedEffect(player, question) {
        if (settings.automatic) player.play(text, settings.rate)
    }

    val playing = player.status == StudySpeechStatus.SPEAKING || player.status == StudySpeechStatus.PREPARING
    TextButton(onClick = { if (playing) player.stop() else player.play(text, settings.rate) }) {
        Text(if (playing) "Zatrzymaj lektora" else "Odczytaj pytanie")
    }
    TextButton(onClick = { showSettings = true }) { Text("Ustawienia lektora") }
    if (showSettings) SpeechSettingsDialog(controls) { showSettings = false }
}

@Composable
internal fun StudySpeechMessage(status: StudySpeechStatus) {
    val message = when (status) {
        StudySpeechStatus.PREPARING -> "Przygotowywanie lektora…"
        StudySpeechStatus.NO_POLISH_VOICE -> "Pobierz polski głos offline w ustawieniach syntezy mowy Androida."
        StudySpeechStatus.FAILED -> "Lektor jest chwilowo niedostępny. Spróbuj ponownie."
        StudySpeechStatus.IDLE, StudySpeechStatus.SPEAKING -> return
    }
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeechSettingsDialog(controls: StudySpeechControlsConfig, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ustawienia lektora") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tempo czytania", style = MaterialTheme.typography.titleSmall)
                FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudySpeechRate.entries.forEach { rate ->
                        FilterChip(controls.settings.rate == rate, { controls.onRateChange(rate) }, label = { Text(rate.label) })
                    }
                }
                val automatic = "Automatycznie czytaj następne pytanie"
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(automatic, Modifier.weight(1f))
                    Switch(controls.settings.automatic, controls.onAutomaticChange, Modifier.semantics { contentDescription = automatic })
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Gotowe") } },
    )
}
