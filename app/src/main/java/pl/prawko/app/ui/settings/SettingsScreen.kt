package pl.prawko.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pl.prawko.app.R
import pl.prawko.app.domain.Appearance
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.PrawkoMark
import pl.prawko.app.ui.components.ScreenTitle
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.theme.PrawkoTheme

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
    onPrivacyPolicy: (() -> Unit)? = null,
    onPremium: (() -> Unit)? = null,
    premiumActive: Boolean = false,
    showOffline: Boolean = true,
    category: LicenseCategory = LicenseCategory.B,
    onCategories: (() -> Unit)? = null,
    premiumDetails: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 640.dp && LocalDensity.current.fontScale <= 1.3f
        Column(
            modifier = Modifier
                .widthIn(max = if (wide) 960.dp else 640.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            ScreenTitle("Ustawienia")
            if (onPremium != null) {
                ActionTile(
                    "Zdajko Premium", PrawkoSymbol.STAR, onPremium, Modifier.fillMaxWidth(),
                    if (premiumActive) "Premium aktywne" else "Pełny dostęp, pakiety czasowe i przywracanie zakupu", accent = true,
                )
            }
            premiumDetails?.invoke()
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        AppearanceSettings(appearance, onAppearanceChange)
                        if (showOffline) OfflineSettings(offlineMedia, onDownload)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CatalogSettings(questionCount, category, onCategories)
                        AboutSettings(appVersion, onTestTools, onPrivacyPolicy)
                    }
                }
            } else {
                AppearanceSettings(appearance, onAppearanceChange)
                if (showOffline) OfflineSettings(offlineMedia, onDownload)
                CatalogSettings(questionCount, category, onCategories)
                AboutSettings(appVersion, onTestTools, onPrivacyPolicy)
            }
        }
    }
}

@Composable
private fun AppearanceSettings(appearance: Appearance, onChange: (Appearance) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PrawkoSectionLabel("Wygląd")
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.selectableGroup().padding(4.dp)) {
                AppearanceOption("Zgodny z systemem", PrawkoSymbol.DISPLAY, appearance == Appearance.SYSTEM) {
                    onChange(Appearance.SYSTEM)
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                AppearanceOption("Jasny", PrawkoSymbol.SUN, appearance == Appearance.LIGHT) { onChange(Appearance.LIGHT) }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                AppearanceOption("Ciemny", PrawkoSymbol.MOON, appearance == Appearance.DARK) { onChange(Appearance.DARK) }
            }
        }
    }
}

@Composable
private fun OfflineSettings(offlineMedia: OfflineSettingsSummary, onDownload: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PrawkoSectionLabel("Multimedia offline")
        ContentCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconTile(if (offlineMedia.description == null) PrawkoSymbol.CHECK else PrawkoSymbol.DOWNLOAD, accent = true)
                Text(
                    if (offlineMedia.description == null) "Multimedia offline — gotowe" else "Zdjęcia i filmy",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            offlineMedia.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (offlineMedia.action != null) {
                TextButton(onClick = onDownload, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp)) {
                    Text(offlineMedia.action, Modifier.weight(1f, fill = false).padding(end = 8.dp))
                    PrawkoIcon(PrawkoSymbol.ARROW_RIGHT, Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun CatalogSettings(questionCount: Int?, category: LicenseCategory, onCategories: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PrawkoSectionLabel("Katalog pytań")
        ContentCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconTile(PrawkoSymbol.BOOK)
                Column(Modifier.weight(1f)) {
                    Text(
                        when (questionCount) {
                            null -> "Kategoria ${category.name}"
                            0 -> "Kategoria ${category.name} · brak pytań"
                            else -> "Kategoria ${category.name} · $questionCount pytań"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        when (questionCount) {
                            null -> "Sprawdzam dostępność pytań…"
                            0 -> "Brak aktywnego katalogu."
                            else -> "Pytania dostępne na tym urządzeniu."
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (onCategories != null) TextButton(onClick = onCategories) { Text("Zmień kategorię") }
    }
}

@Composable
private fun AboutSettings(appVersion: String, onTestTools: (() -> Unit)?, onPrivacyPolicy: (() -> Unit)?) {
    var versionTaps by remember { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PrawkoSectionLabel("O aplikacji")
        ContentCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrawkoMark(Modifier.size(38.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.about_name), style = MaterialTheme.typography.titleMedium)
                    Text("Niezależna aplikacja edukacyjna", style = MaterialTheme.typography.bodySmall)
                }
            }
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
            if (onPrivacyPolicy != null) {
                HorizontalDivider()
                TextButton(onClick = onPrivacyPolicy, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp)) {
                    PrawkoIcon(PrawkoSymbol.SHIELD, Modifier.size(17.dp))
                    Text("Polityka prywatności", Modifier.padding(start = 8.dp))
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
        IconTile(icon, accent = selected)
        Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        RadioButton(selected = selected, onClick = null)
    }
}


@Preview(name = "Ustawienia — tablet, ciemny", widthDp = 900, heightDp = 850, showBackground = true, uiMode = 0x20)
@Composable
private fun SettingsPreview() {
    PrawkoTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            SettingsScreen(
                Appearance.DARK, {}, "1.1.0", null,
                OfflineSettingsSummary("Zapisz zdjęcia i filmy do nauki bez internetu.", "Pobierz multimedia"), {},
                onPrivacyPolicy = {},
            )
        }
    }
}
