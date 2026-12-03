package pl.prawko.app.ui.premium

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.domain.study.MasteryDay
import pl.prawko.app.domain.study.MaxStudyQuestions
import pl.prawko.app.domain.study.PremiumAnalytics
import pl.prawko.app.domain.study.PremiumPlanSettings
import pl.prawko.app.domain.study.StudyReviewRepository
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.learning.LearningLoading
import pl.prawko.app.ui.learning.LearningMessage
import pl.prawko.app.ui.learning.formatStudyDay
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.progress.ResultsChart
import pl.prawko.app.ui.progress.isScoredAttempt
import pl.prawko.app.ui.study.StudyHeader
import kotlin.math.roundToInt

@Composable
internal fun PremiumPage(
    title: String,
    onBack: () -> Unit,
    tag: String,
    content: LazyListScope.(LazyListState) -> Unit,
) {
    val scroll = rememberLazyListState()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 780.dp).fillMaxWidth().testTag(tag),
            state = scroll,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("title") { StudyHeader(title, onBack) }
            content(scroll)
        }
    }
}

@Composable
internal fun PremiumPlanScreen(
    saved: PremiumPlanSettings,
    onSave: (PremiumPlanSettings) -> Unit,
    onErrors: () -> Unit,
    errorSessionOpening: Boolean,
    onBack: () -> Unit,
    errorsAvailable: Boolean,
) {
    var enabled by rememberSaveable(saved.enabled) { mutableStateOf(saved.enabled) }
    var count by rememberSaveable(saved.count) { mutableStateOf(saved.count.toString()) }
    var percent by rememberSaveable(saved.newPercent) { mutableFloatStateOf(saved.newPercent.toFloat()) }
    val goal = count.toIntOrNull()?.takeIf { it in 1..MaxStudyQuestions }
    val chosenShare = percent.roundToInt()
    val draft = goal?.let { PremiumPlanSettings(enabled, it, chosenShare) }

    PremiumPage("Własny plan nauki", onBack, "premium-plan") {
        item("preferences") {
            ContentCard {
                PrawkoSectionLabel("Sesja dzienna")
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Używaj własnego planu", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = enabled, onCheckedChange = { enabled = it },
                        modifier = Modifier.semantics { contentDescription = "Używaj własnego planu" },
                    )
                }
                StudyCountField(count, { count = it }, "Dzienny cel")
                Text("Nowe · $chosenShare%    Powtórki · ${100 - chosenShare}%", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = percent, onValueChange = { percent = it }, valueRange = 0f..100f,
                    modifier = Modifier.semantics { contentDescription = "Udział nowych pytań" },
                )
                Text(
                    "Ustawienia zastosujemy od następnej dziennej sesji. Przy celu 0% lub 100% sesja obejmie tylko wskazany rodzaj.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PrawkoPrimaryButton(
                    "Zapisz plan", { draft?.let(onSave) }, Modifier.fillMaxWidth(),
                    enabled = draft != null && draft != saved,
                )
            }
        }
        item("errors") {
            ContentCard {
                PrawkoSectionLabel("Sesja na błędy")
                Text("Powtórz pytania z błędnymi odpowiedziami. Często popełniane błędy mają pierwszeństwo.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onErrors, enabled = errorsAvailable && !errorSessionOpening, modifier = Modifier.fillMaxWidth()) {
                    Text(if (errorSessionOpening) "Otwieranie sesji…" else "Przećwicz błędy")
                }
            }
        }
    }
}

@Composable
internal fun PremiumAnalyticsScreen(
    catalog: ProgressLoad<List<Question>>,
    history: ProgressLoad<List<ExamHistoryItem>>,
    reviews: StudyReviewRepository,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onPlan: () -> Unit,
    onErrors: () -> Unit,
    errorSessionOpening: Boolean,
) {
    var reload by remember { mutableIntStateOf(0) }
    val questions = (catalog as? ProgressLoad.Ready)?.data.orEmpty()
    val state by produceState<ProgressLoad<PremiumAnalytics?>>(ProgressLoad.Loading, questions, reviews, reload) {
        value = ProgressLoad.Loading
        if (questions.isEmpty()) {
            value = ProgressLoad.Ready(null)
        } else {
            try {
                value = ProgressLoad.Ready(reviews.analytics(questions))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                value = ProgressLoad.Failed
            }
        }
    }
    PremiumPage("Statystyki Premium", onBack, "premium-statistics") {
        when {
            catalog == ProgressLoad.Failed || history == ProgressLoad.Failed || state == ProgressLoad.Failed -> item {
                LearningMessage("Nie udało się odczytać statystyk.") { reload++; onReload() }
            }
            catalog == ProgressLoad.Loading || history == ProgressLoad.Loading || state == ProgressLoad.Loading -> item { LearningLoading() }
            else -> {
                val data = (state as? ProgressLoad.Ready)?.data
                if (data == null) {
                    item { LearningMessage("Statystyki pojawią się po wczytaniu katalogu pytań.") }
                } else {
                    val results = (history as? ProgressLoad.Ready)?.data.orEmpty()
                    for (mode in ExamMode.entries) {
                        val attempts = results.filter { it.session.mode == mode && it.session.isScoredAttempt() }.take(6).asReversed()
                        val title = if (mode == ExamMode.WORD) "Wyniki WORD" else "Wyniki szybkich egzaminów"
                        item("trend-$mode") {
                            if (attempts.size > 1) ResultsChart(attempts, title)
                            else ContentCard {
                                PrawkoSectionLabel(title)
                                if (attempts.isEmpty()) Text("Wykres pojawi się po co najmniej dwóch ocenionych próbach.")
                                else Text("Ostatni wynik · ${attempts.single().session.score} z ${ExamRules.MAX_SCORE} pkt")
                            }
                        }
                    }
                    item("mastery") { MasteryChart(data.mastery) }
                    item("types") {
                        ContentCard {
                            PrawkoSectionLabel("Skuteczność według typu")
                            data.accuracy.forEach { area ->
                                val label = if (area.type == QuestionType.BASIC) "Podstawowe" else "Specjalistyczne"
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                if (area.attempts == 0L) {
                                    Text("Brak odpowiedzi", style = MaterialTheme.typography.bodyMedium)
                                } else {
                                    val fraction = area.correct.toFloat() / area.attempts
                                    Text("${(fraction * 100).roundToInt()}% · ${area.correct} z ${area.attempts} poprawnych", style = MaterialTheme.typography.bodyMedium)
                                    ProgressTrack(fraction, "$label. ${area.correct} z ${area.attempts} poprawnych odpowiedzi")
                                }
                            }
                        }
                    }
                    item("sessions") {
                        ContentCard {
                            PrawkoSectionLabel("Ostatnie sesje nauki")
                            if (data.recentSessions.isEmpty()) Text("Rozpocznij inteligentne powtórki lub trening PRO, aby zbierać wyniki sesji.")
                            for (session in data.recentSessions) {
                                Text(formatStudyDay(session.day), style = MaterialTheme.typography.titleSmall)
                                val ratio = (100.0 * session.correct / session.solved).roundToInt()
                                Text("$ratio% · ${session.correct} z ${session.solved} poprawnych", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    item("mistakes") {
                        ContentCard {
                            PrawkoSectionLabel("Najczęściej mylone pytania")
                            if (data.mistakes.isEmpty()) Text("Brak zapisanych błędnych odpowiedzi w nauce.")
                            data.mistakes.forEach {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(it.question.prompt, style = MaterialTheme.typography.titleSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    Text("Błędy · ${it.errors} z ${it.attempts} odpowiedzi", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    item("recommendation") {
                        ContentCard {
                            PrawkoSectionLabel("Kolejna powtórka")
                            when {
                                data.mistakes.isNotEmpty() -> {
                                    Text("Zacznij od zestawu pytań, w których zdarzały się błędy. W kolejce zaplanowanych powtórek czeka ${data.due} pytań.")
                                    PrawkoPrimaryButton("Przećwicz błędy", onErrors, Modifier.fillMaxWidth(), enabled = !errorSessionOpening)
                                }
                                data.due > 0 -> {
                                    Text("Otwórz plan, żeby utrwalić materiał z bieżącym terminem powtórki.")
                                    PrawkoPrimaryButton("Otwórz plan nauki", onPlan, Modifier.fillMaxWidth())
                                }
                                else -> Text("Wskazówki pojawią się wraz z pierwszymi powtórkami i odpowiedziami.")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MasteryChart(days: List<MasteryDay>) {
    ContentCard {
        PrawkoSectionLabel("Opanowanie w ostatnich 14 dniach")
        if (days.size < 2) {
            Text("Potrzeba co najmniej dwóch dni historii, aby pokazać zmianę.", style = MaterialTheme.typography.bodyMedium)
        } else {
            val color = MaterialTheme.colorScheme.primary
            val guide = MaterialTheme.colorScheme.outlineVariant
            val max = days.maxOf { it.mastered }.coerceAtLeast(1)
            val summary = days.joinToString { "${formatStudyDay(it.day)} · ${it.mastered}" }
            Text("Opanowane pytania dziś · ${days.last().mastered}", style = MaterialTheme.typography.titleMedium)
            Canvas(Modifier.fillMaxWidth().height(116.dp).semantics { contentDescription = summary }) {
                val bottom = size.height - 4.dp.toPx()
                val height = bottom - 4.dp.toPx()
                drawLine(guide, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
                for (i in 1 until days.size) {
                    val step = (size.width - 8.dp.toPx()) / days.lastIndex
                    drawLine(
                        color,
                        Offset(4.dp.toPx() + (i - 1) * step, bottom - days[i - 1].mastered.toFloat() / max * height),
                        Offset(4.dp.toPx() + i * step, bottom - days[i].mastered.toFloat() / max * height),
                        2.dp.toPx(), StrokeCap.Round,
                    )
                }
            }
            Text("${formatStudyDay(days.first().day)} – dzisiaj", style = MaterialTheme.typography.bodySmall)
        }
    }
}


@Composable
internal fun PremiumLocked(title: String, onPremium: () -> Unit, onBack: () -> Unit) {
    PremiumPage(title, onBack, "premium-locked") {
        item("locked") {
            ContentCard {
                Text("Ta funkcja jest dostępna z aktywnym Premium.")
                PrawkoPrimaryButton("Zobacz Zdajko Premium", onPremium, Modifier.fillMaxWidth())
            }
        }
    }
}
