package pl.prawko.app.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.domain.exam.ExamTrialQuota
import pl.prawko.app.domain.exam.FreeWordExamLimit
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.components.ScreenTitle
import pl.prawko.app.ui.progress.isScoredAttempt
import pl.prawko.app.ui.theme.PrawkoPalette

@Composable
internal fun TrialDashboard(
    category: LicenseCategory,
    quota: ExamTrialQuota?,
    results: List<ExamHistoryItem>,
    onCategories: (() -> Unit)?,
    onExam: () -> Unit,
    onPremium: () -> Unit,
    onResult: (String) -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenTitle("Zdajko", description = "Kategoria ${category.name}")
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = PrawkoPalette.Hero,
                contentColor = Color.White,
            ) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LabelPill("Egzamin WORD", PrawkoPalette.HeroRaised, PrawkoPalette.Mint)
                    Text(
                        when (quota?.remaining) {
                            null -> "Wczytywanie prób"
                            0 -> "Wykorzystano darmowe egzaminy"
                            1 -> "Pozostał 1 darmowy egzamin"
                            else -> "Masz $FreeWordExamLimit darmowe egzaminy próbne"
                        },
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    if (quota != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(FreeWordExamLimit) { slot ->
                                Surface(
                                    modifier = Modifier.weight(1f).height(5.dp),
                                    shape = MaterialTheme.shapes.small,
                                    color = if (slot < quota.remaining) PrawkoPalette.Mint else PrawkoPalette.HeroRaised,
                                    content = {},
                                )
                            }
                        }
                    }
                    Text("32 pytania · 25 minut", color = PrawkoPalette.HeroMuted)
                    Text("Darmowe próby są wspólne dla wszystkich kategorii.", color = PrawkoPalette.HeroMuted)
                }
            }
            if (quota?.remaining == 0) {
                PrawkoPrimaryButton("Odblokuj pełną aplikację", onPremium, Modifier.fillMaxWidth(), PrawkoSymbol.STAR)
                OutlinedButton(onClick = onExam, modifier = Modifier.fillMaxWidth()) { Text("Przejdź do egzaminu") }
            } else {
                PrawkoPrimaryButton("Przejdź do egzaminu", onExam, Modifier.fillMaxWidth(), PrawkoSymbol.EXAM)
            }
            if (onCategories != null) {
                ActionTile("Zmień kategorię", PrawkoSymbol.LAYERS, onCategories, Modifier.fillMaxWidth(), "Kategoria ${category.name}")
            }
            if (quota?.remaining != 0) {
                ContentCard {
                    Text("Zdajko Premium", style = MaterialTheme.typography.titleLarge)
                    Text("Egzaminy bez limitu, nauka, wyjaśnienia, znaki drogowe i kurs teorii.")
                    OutlinedButton(onClick = onPremium, modifier = Modifier.fillMaxWidth()) { Text("Odblokuj pełną aplikację") }
                }
            }
            if (results.isNotEmpty()) {
                PrawkoSectionLabel("Wyniki darmowych prób")
                results.forEach { result ->
                    val summary = if (result.session.isScoredAttempt()) {
                        "${result.session.score} z ${ExamRules.MAX_SCORE} punktów"
                    } else "Próba nieukończona"
                    ActionTile("Zobacz wynik", PrawkoSymbol.EXAM, { onResult(result.session.id) }, Modifier.fillMaxWidth(), summary)
                }
            }
        }
    }
}
