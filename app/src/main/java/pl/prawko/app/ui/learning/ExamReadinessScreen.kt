package pl.prawko.app.ui.learning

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.study.ExamReadiness
import pl.prawko.app.domain.study.MinimumStudiedQuestions
import pl.prawko.app.domain.study.MinimumWordAttempts
import pl.prawko.app.domain.study.ReviewInsights
import pl.prawko.app.domain.study.ReviewStatus
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.progress.ResultsChart
import pl.prawko.app.ui.study.StudyHeader
import pl.prawko.app.ui.study.questionCount
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@Composable
internal fun ReadinessLink(result: ProgressLoad<ExamReadiness?>, onClick: () -> Unit) {
    val readiness = (result as? ProgressLoad.Ready)?.data
    val detail = when {
        result == ProgressLoad.Loading -> "Wczytywanie postępów…"
        result == ProgressLoad.Failed -> "Wyniki chwilowo niedostępne"
        readiness?.learningScore == null -> "Potrzeba więcej odpowiedzi i prób WORD"
        else -> "Wskaźnik nauki · ${readiness.learningScore}/100"
    }
    ActionTile("Gotowość do egzaminu", PrawkoSymbol.TARGET, onClick, Modifier.fillMaxWidth(), detail, accent = true)
}

@Composable
internal fun ExamReadinessScreen(
    state: ProgressLoad<ExamReadiness?>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlan: () -> Unit,
    onExam: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 780.dp).fillMaxWidth().testTag("exam-readiness"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("title") { StudyHeader("Gotowość do egzaminu", onBack) }
            when (state) {
                ProgressLoad.Loading -> item { LearningLoading() }
                ProgressLoad.Failed -> item { LearningMessage("Nie udało się odczytać wyników i postępów.", onRetry) }
                is ProgressLoad.Ready -> {
                    val data = state.data
                    if (data == null) {
                        item { LearningMessage("Analiza będzie dostępna po wczytaniu katalogu pytań.") }
                    } else {
                        item("score") { ReadinessOverview(data) }
                        item("indicators") {
                            ContentCard {
                                PrawkoSectionLabel("Egzaminy i nauka")
                                Text(
                                    "Analiza obejmuje do sześciu ostatnich ocenionych prób WORD.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Metric("Zaliczone próby WORD", data.passed.toString())
                                Metric("Niezaliczone próby WORD", (data.recent.size - data.passed).toString())
                                Metric("Skuteczność nauki", data.insights.accuracy?.let { "$it%" } ?: "Brak odpowiedzi")
                                Metric("Opanowane pytania", data.insights.count(ReviewStatus.MASTERED).toString())
                                Metric("Pytania do powtórki", data.insights.count(ReviewStatus.DUE).toString())
                            }
                        }
                        if (data.recent.size >= 2) {
                            item("trend") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ResultsChart(data.recent, title = "Ostatnie wyniki WORD")
                                    val trend = requireNotNull(data.trendPoints)
                                    val change = when {
                                        trend > 0 -> "Wzrost o $trend pkt"
                                        trend < 0 -> "Spadek o ${-trend} pkt"
                                        else -> "Wynik bez zmian"
                                    }
                                    Text("$change od pierwszej pokazanej próby.", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        item("areas") { PracticeAreas(data.insights) }
                        item("action") {
                            if (data.recent.size < MinimumWordAttempts && data.insights.answered >= MinimumStudiedQuestions) {
                                PrawkoPrimaryButton("Przejdź do egzaminu WORD", onExam, Modifier.fillMaxWidth())
                            } else PrawkoPrimaryButton("Otwórz plan nauki", onPlan, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadinessOverview(data: ExamReadiness) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = PrawkoPalette.Hero, contentColor = Color.White) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            val score = data.learningScore
            Text("Wskaźnik nauki", style = MaterialTheme.typography.titleMedium, color = PrawkoPalette.HeroMuted)
            if (score == null) {
                Text("Za mało danych do oceny", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Rozwiąż co najmniej $MinimumStudiedQuestions różnych pytań w nauce i ukończ $MinimumWordAttempts próbne egzaminy WORD.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "${minOf(data.insights.answered, MinimumStudiedQuestions)}/$MinimumStudiedQuestions pytań · ${minOf(data.recent.size, MinimumWordAttempts)}/$MinimumWordAttempts prób",
                    color = PrawkoPalette.Mint, style = MaterialTheme.typography.labelLarge,
                )
            } else {
                Text("$score / 100", style = MaterialTheme.typography.displaySmall, color = PrawkoPalette.Mint)
                ProgressTrack(score / 100f, "Wskaźnik nauki $score na 100", color = PrawkoPalette.Mint, track = PrawkoPalette.HeroRaised)
                Text("Uwzględnia wyniki prób WORD, skuteczność, opanowanie katalogu i terminy powtórek.", style = MaterialTheme.typography.bodyMedium)
            }
            Text("Wskazówka do planowania nauki. Wynik egzaminu zależy od przebiegu konkretnej próby.", color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PracticeAreas(insights: ReviewInsights) {
    ContentCard {
        PrawkoSectionLabel("Co warto przećwiczyć")
        for (area in insights.byType.sortedByDescending { it.due }) {
            val label = if (area.type == QuestionType.BASIC) "Pytania podstawowe" else "Pytania specjalistyczne"
            val new = area.count(ReviewStatus.NEW)
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(
                "Do powtórki · ${questionCount(area.due)}\nNowe · $new    Opanowane · ${area.mastered}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(name = "Gotowość bez historii", showBackground = true, widthDp = 393, heightDp = 850)
@Composable
private fun ReadinessPreview() {
    val data = ExamReadiness(ReviewInsights(emptyList(), 0, 0), emptyList(), 0, null, null)
    PrawkoTheme { Surface { ExamReadinessScreen(ProgressLoad.Ready(data), {}, {}, {}, {}) } }
}
