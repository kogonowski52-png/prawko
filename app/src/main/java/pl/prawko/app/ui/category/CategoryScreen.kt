package pl.prawko.app.ui.category

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import pl.prawko.app.domain.CategorySummary
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.availableQaCategories
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.learning.LearningLoading
import pl.prawko.app.ui.learning.LearningMessage
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.study.StudyHeader
import pl.prawko.app.ui.study.questionCount
import pl.prawko.app.ui.theme.PrawkoTheme

private data class CategoryOption(
    val category: LicenseCategory,
    val vehicles: String,
    val icon: PrawkoSymbol? = null,
)

private val QaCategoryOptions = listOf(
    CategoryOption(LicenseCategory.A, "Motocykle", PrawkoSymbol.MOTORCYCLE),
    CategoryOption(LicenseCategory.B, "Samochody osobowe", PrawkoSymbol.CAR),
    CategoryOption(LicenseCategory.C, "Samochody ciężarowe", PrawkoSymbol.TRUCK),
    CategoryOption(LicenseCategory.D, "Autobusy", PrawkoSymbol.BUS),
    CategoryOption(LicenseCategory.T, "Ciągniki rolnicze", PrawkoSymbol.TRACTOR),
).associateBy { it.category.name }

private val CategoryGroups = listOf(
    "Motorowery i motocykle" to listOf(
        CategoryOption(LicenseCategory.AM, "Motorowery i lekkie czterokołowce"),
        CategoryOption(LicenseCategory.A1, "Motocykle do 125 cm³ i 11 kW"),
        CategoryOption(LicenseCategory.A2, "Motocykle do 35 kW"),
        CategoryOption(LicenseCategory.A, "Motocykle"),
    ),
    "Samochody i czterokołowce" to listOf(
        CategoryOption(LicenseCategory.B1, "Czterokołowce"),
        CategoryOption(LicenseCategory.B, "Samochody osobowe"),
    ),
    "Pojazdy ciężarowe" to listOf(
        CategoryOption(LicenseCategory.C1, "Pojazdy ciężarowe do 7,5 t"),
        CategoryOption(LicenseCategory.C, "Pojazdy ciężarowe powyżej 3,5 t"),
    ),
    "Autobusy" to listOf(
        CategoryOption(LicenseCategory.D1, "Autobusy do 16 pasażerów i 8 m długości"),
        CategoryOption(LicenseCategory.D, "Autobusy"),
    ),
    "Pojazdy rolnicze" to listOf(CategoryOption(LicenseCategory.T, "Ciągniki rolnicze")),
)

@Composable
internal fun CategoryDestination(
    active: LicenseCategory,
    observeSummaries: () -> Flow<List<CategorySummary>>,
    qaPicker: Boolean,
    onSelect: (LicenseCategory) -> Unit,
    onBack: () -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    val state by produceState<ProgressLoad<List<CategorySummary>>>(ProgressLoad.Loading, observeSummaries, retry) {
        try {
            observeSummaries().collect { value = ProgressLoad.Ready(it) }
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (_: Exception) {
            value = ProgressLoad.Failed
        }
    }
    CategoryScreen(active, state, qaPicker, onSelect, onBack, onRetry = { retry++ })
}

@Composable
private fun CategoryScreen(
    active: LicenseCategory,
    state: ProgressLoad<List<CategorySummary>>,
    qaPicker: Boolean,
    onSelect: (LicenseCategory) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
) {
    val summaries = remember(state) { (state as? ProgressLoad.Ready)?.data.orEmpty().associateBy(CategorySummary::category) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val columns = if (maxWidth >= 680.dp && LocalDensity.current.fontScale <= 1.4f) 2 else 1
        LazyColumn(
            Modifier.widthIn(max = if (qaPicker) 560.dp else 920.dp).fillMaxWidth()
                .selectableGroup().testTag("driving-categories"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("title") { StudyHeader("Kategorie prawa jazdy", onBack) }
            when (state) {
                ProgressLoad.Loading -> item("loading") { LearningLoading() }
                ProgressLoad.Failed -> item("error") { LearningMessage("Nie udało się odczytać dostępnych kategorii.", onRetry) }
                is ProgressLoad.Ready -> if (qaPicker) {
                    val available = state.data.availableQaCategories()
                    if (available.isEmpty()) {
                        item("empty") { LearningMessage("Brak dostępnych kategorii w zainstalowanym katalogu.") }
                    }
                    items(available, key = CategorySummary::category) { summary ->
                        val option = QaCategoryOptions.getValue(summary.category)
                        CategoryCard(option, summary, active == option.category, { onSelect(option.category) }, Modifier.fillMaxWidth())
                    }
                } else for ((group, options) in CategoryGroups) {
                    item(group) { PrawkoSectionLabel(group, Modifier.padding(top = 8.dp)) }
                    options.chunked(columns).forEach { row ->
                        item(row.first().category.name) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                for (option in row) {
                                    CategoryCard(
                                        option, summaries[option.category.name], active == option.category,
                                        { onSelect(option.category) }, Modifier.weight(1f),
                                    )
                                }
                                if (columns == 2 && row.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryCard(
    option: CategoryOption,
    summary: CategorySummary?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = summary != null && summary.questionCount > 0
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier,
        shape = MaterialTheme.shapes.large,
        color = if (selected) colors.secondaryContainer else colors.surface,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Column(
            Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(option.icon ?: if (selected) PrawkoSymbol.CHECK else PrawkoSymbol.LAYERS, accent = selected)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Kategoria ${option.category.name}", style = MaterialTheme.typography.titleMedium)
                    Text(option.vehicles, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                if (selected && option.icon != null) PrawkoIcon(PrawkoSymbol.CHECK, Modifier.size(18.dp))
                else if (enabled && !selected) PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(18.dp))
            }
            if (enabled) {
                Text(
                    "${questionCount(summary.questionCount)} · przerobiono ${summary.answered}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ProgressTrack(summary.answered.toFloat() / summary.questionCount, "${summary.answered} z ${summary.questionCount} pytań")
            } else {
                Text("Katalog niedostępny", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Preview(name = "Kategorie", widthDp = 393, heightDp = 850, showBackground = true)
@Composable
private fun CategoryPreview() {
    PrawkoTheme {
        Surface {
            CategoryScreen(LicenseCategory.B, ProgressLoad.Ready(listOf(CategorySummary("B", 2_128, 0))), true, {}, {}, {})
        }
    }
}
