package pl.prawko.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pl.prawko.app.domain.Appearance
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol

internal data class OfflineSettingsSummary(val description: String? = null, val action: String? = null)

@Composable
internal fun SettingsScreen(
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
    appVersion: String,
    questionCount: Int?,
    offlineMedia: OfflineSettingsSummary,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
    onTestTools: (() -> Unit)? = null,
) {
    var versionTaps by remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Text(
                text = "Ustawienia",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrawkoSectionLabel("Motyw aplikacji")
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.selectableGroup().padding(4.dp)) {
                        AppearanceOption("Zgodny z systemem", PrawkoSymbol.DISPLAY, appearance == Appearance.SYSTEM) {
                            onAppearanceChange(Appearance.SYSTEM)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        AppearanceOption("Jasny", PrawkoSymbol.SUN, appearance == Appearance.LIGHT) {
                            onAppearanceChange(Appearance.LIGHT)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        AppearanceOption("Ciemny", PrawkoSymbol.MOON, appearance == Appearance.DARK) {
                            onAppearanceChange(Appearance.DARK)
                        }
                    }
                }
            }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (offlineMedia.description == null) "Multimedia offline — gotowe" else "Multimedia offline",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    offlineMedia.description?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (offlineMedia.action != null) {
                        TextButton(onClick = onDownload, modifier = Modifier.align(Alignment.Start)) {
                            Text(offlineMedia.action)
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrawkoSectionLabel("O aplikacji")
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Prawko 2027", style = MaterialTheme.typography.titleMedium)
                        Text("Niezależna aplikacja do nauki teorii na prawo jazdy.", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            when (questionCount) {
                                null -> "Kategoria B"
                                0 -> "Kategoria B · brak pytań"
                                else -> "Kategoria B · $questionCount pytań"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val versionModifier = if (onTestTools == null) Modifier else Modifier.clickable {
                            versionTaps++
                            if (versionTaps == 7) {
                                versionTaps = 0
                                onTestTools()
                            }
                        }
                        Text(
                            "Wersja $appVersion",
                            modifier = versionModifier.fillMaxWidth().padding(vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceOption(
    text: String,
    icon: PrawkoSymbol,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(
                color = if (selected) colors.secondaryContainer else colors.surface,
                shape = MaterialTheme.shapes.small,
            )
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrawkoIcon(symbol = icon, modifier = Modifier.size(22.dp))
        Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        RadioButton(selected = selected, onClick = null)
    }
}
