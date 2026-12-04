package pl.prawko.app.ui.study

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question

internal enum class QuestionProblem(val label: String) {
    MEDIA("Błędne zdjęcie lub film"),
    QUESTION("Nieczytelne pytanie"),
    EXPLANATION("Nieprawidłowe wyjaśnienie"),
    OTHER("Inny problem"),
}

internal fun questionReportText(id: String, category: LicenseCategory, datasetVersion: String, problem: QuestionProblem) =
    listOf("Pytanie $id", "Kategoria ${category.name}", "Katalog $datasetVersion", problem.label).joinToString("\n")

@Composable
internal fun QuestionReportButton(question: Question) {
    val context = LocalContext.current
    var open by rememberSaveable(question.id, question.datasetVersion) { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Zgłoś problem") }
    if (open) {
        QuestionReportDialog(question.id, question.category, onClose = { open = false }) { problem ->
            val message = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Zdajko · zgłoszenie pytania ${question.id}")
                putExtra(Intent.EXTRA_TEXT, questionReportText(question.id, question.category, question.datasetVersion, problem))
            }
            try {
                context.startActivity(Intent.createChooser(message, "Udostępnij zgłoszenie"))
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }
}

@Composable
internal fun QuestionReportDialog(id: String, category: LicenseCategory, onClose: () -> Unit, onShare: (QuestionProblem) -> Boolean) {
    var selection by rememberSaveable { mutableStateOf<QuestionProblem?>(null) }
    var shareFailed by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Zgłoś problem") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pytanie $id · Kategoria ${category.name}")
                Column(Modifier.selectableGroup()) {
                    QuestionProblem.entries.forEach { problem ->
                        val selected = problem == selection
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected, role = Role.RadioButton) { selection = problem },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected, onClick = null)
                            Text(problem.label, Modifier.weight(1f))
                        }
                    }
                }
                if (shareFailed) {
                    Text("Nie udało się otworzyć udostępniania.", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selection != null, onClick = {
                selection?.let { problem ->
                    if (onShare(problem)) onClose() else shareFailed = true
                }
            }) { Text("Udostępnij") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Anuluj") } },
    )
}
