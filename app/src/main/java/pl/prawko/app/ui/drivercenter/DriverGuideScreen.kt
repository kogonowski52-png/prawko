package pl.prawko.app.ui.drivercenter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverPortalAction
import pl.prawko.app.domain.drivercenter.guideSteps
import pl.prawko.app.domain.drivercenter.instructions
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.ProgressTrack

@Composable
internal fun DriverGuideScreen(
    state: DriverCenterState, activeCategory: LicenseCategory, model: DriverCenterViewModel, saving: Boolean,
    onBack: () -> Unit, onPortal: (DriverPortalAction) -> Unit,
) {
    var category by rememberSaveable { mutableStateOf(DriverCategory.forLearning(activeCategory)) }
    val steps = category.guideSteps()
    val checked = state.guideProgress[category].orEmpty()
    val count = steps.count { it in checked }
    DriverCenterLayout("Jak zdobyć prawo jazdy", "Zaznacz wykonane etapy. Kolejność i wymagania zależą od Twojej sprawy.", onBack) { _ ->
        item("category") {
            ContentCard {
                DriverCategoryField(category) { category = it }
                Text("Wykonane etapy · $count z ${steps.size}", style = MaterialTheme.typography.titleMedium)
                ProgressTrack(count.toFloat() / steps.size, "$count z ${steps.size} etapów wykonanych")
                if (category.learningCategory == null) {
                    Text("Ścieżka dla kategorii ${category.label} obejmuje praktykę.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        items(steps, key = { it.name }) { step ->
            val block = step.instructions(category)
            ContentCard {
                val complete = step in checked
                Row(Modifier.fillMaxWidth().toggleable(complete, enabled = !saving, role = Role.Checkbox, onValueChange = { value ->
                    val selectedCategory = category
                    model.write { model.service.setGuideStep(selectedCategory, step, value) }
                }), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(complete, onCheckedChange = null)
                    Column(Modifier.weight(1f)) { PrawkoSectionLabel(block.title) }
                }
                Text(block.text, style = MaterialTheme.typography.bodyMedium)
                DriverSourceButton(block.source, onPortal)
            }
        }
        item("verification") { DriverGuidanceStatus() }
    }
}
