package pl.prawko.app.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.domain.study.ReviewInsights
import pl.prawko.app.ui.exam.title
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.ScreenTitle
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.learning.ReviewStatusCounts
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProgressScreen(
    model: ProgressViewModel,
    isDemo: Boolean,
    onBack: (() -> Unit)?,
    onAttemptClick: (String) -> Unit,
    onStudy: () -> Unit,
    modifier: Modifier = Modifier,
    showHistoryInitially: Boolean = false,
    insights: ReviewInsights? = null,
    onReadiness: (() -> Unit)? = null,
    onPremiumStats: (() -> Unit)? = null,
) {
    val study by model.study.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    var showHistory by rememberSaveable(showHistoryInitially) { mutableStateOf(showHistoryInitially) }
    val studyScroll = rememberLazyListState()
    val historyScroll = rememberLazyListState()

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 940.dp).fillMaxWidth(),
            state = if (showHistory) historyScroll else studyScroll,
            contentPadding = PaddingValues(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (onBack == null) ScreenTitle("Twój postęp", description = "Nauka i wyniki egzaminów")
                    else ProgressHeader("Historia egzaminów", isDemo, onBack)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            onClick = { showHistory = false },
                            selected = !showHistory,
                            label = { Text("Statystyki") },
                        )
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            onClick = { showHistory = true },
                            selected = showHistory,
                            label = { Text("Historia") },
                        )
                    }
                }
            }

            if (showHistory) {
                when (val state = history) {
                    ProgressLoad.Loading -> item { ProgressLoading() }
                    ProgressLoad.Failed -> item {
                        ProgressMessage(
                            "Nie udało się wczytać historii",
                            "Spróbuj ponownie odczytać zapisane wyniki.",
                            PrawkoSymbol.ARCHIVE,
                            "Spróbuj ponownie",
                            model::reloadHistory,
                        )
                    }
                    is ProgressLoad.Ready -> if (state.data.isEmpty()) {
                        item {
                            ProgressMessage(
                                "Brak zapisanych egzaminów",
                                "Po zakończeniu pierwszej próby zobaczysz tutaj jej wynik.",
                                PrawkoSymbol.EXAM,
                            )
                        }
                    } else {
                        val scored = state.data.filter { it.session.isScoredAttempt() }.take(6).asReversed()
                        if (scored.size >= 2) item("chart") { ResultsChart(scored) }
                        item("recent") { PrawkoSectionLabel("Ostatnie próby") }
                        items(state.data, key = { "attempt:${it.session.id}" }) { attempt ->
                            HistoryCard(attempt, onClick = { onAttemptClick(attempt.session.id) })
                        }
                    }
                }
            } else {
                when (val state = study) {
                    ProgressLoad.Loading -> item { ProgressLoading() }
                    ProgressLoad.Failed -> item {
                        ProgressMessage(
                            "Nie udało się wczytać postępu",
                            "Spróbuj ponownie odczytać dane nauki.",
                            PrawkoSymbol.PROGRESS,
                            "Spróbuj ponownie",
                            model::reloadStudy,
                        )
                    }
                    is ProgressLoad.Ready -> item {
                        val totals = state.data
                        when {
                            totals == null || totals.types.all { it.total == 0 } -> ProgressMessage(
                                "Brak aktywnego katalogu",
                                "Po dodaniu katalogu i rozwiązaniu pytań pojawią się tutaj statystyki nauki.",
                                PrawkoSymbol.ARCHIVE,
                            )
                            else -> StudyStatistics(totals, onStudy)
                        }
                    }
                }
            }
            if (!showHistory && insights != null) item("mastery") { ReviewStatusCounts(insights) }
            if (!showHistory && onReadiness != null) item("readiness") {
                ActionTile("Gotowość do egzaminu", PrawkoSymbol.TARGET, onReadiness, Modifier.fillMaxWidth(), accent = true)
            }
            if (!showHistory && onPremiumStats != null) item("premium") {
                ActionTile("Statystyki Premium", PrawkoSymbol.PROGRESS, onPremiumStats, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun StudyStatistics(totals: StudyTotals, onStudy: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 700.dp && LocalDensity.current.fontScale <= 1.3f
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudyProgressCard(totals, Modifier.weight(1f))
                    StudyMetrics(totals, Modifier.weight(1f))
                }
            } else {
                StudyProgressCard(totals)
                StudyMetrics(totals)
            }
            PrawkoSectionLabel("Postęp według rodzaju pytań")
            ContentCard {
                totals.types.forEach { type ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(type.type.progressLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Text("${type.answered} z ${type.total}", style = MaterialTheme.typography.labelLarge)
                        }
                        ProgressTrack(type.answered.toFloat() / type.total.coerceAtLeast(1), "${type.answered} z ${type.total} pytań")
                    }
                }
            }
            PrawkoPrimaryButton(
                text = if (totals.attempts == 0L) "Rozpocznij naukę" else "Wróć do nauki",
                onClick = onStudy, modifier = Modifier.fillMaxWidth(), symbol = PrawkoSymbol.BOOK,
            )
        }
    }
}

@Composable
private fun StudyProgressCard(totals: StudyTotals, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = PrawkoPalette.Hero, contentColor = PrawkoPalette.Mint, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrawkoIcon(PrawkoSymbol.TARGET, Modifier.size(24.dp))
            Text("Przerobione pytania", style = MaterialTheme.typography.titleMedium, color = PrawkoPalette.HeroMuted)
            Text(
                "${totals.answeredQuestions} z ${totals.totalQuestions}",
                style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
            )
            ProgressTrack(
                totals.answeredQuestions.toFloat() / totals.totalQuestions.coerceAtLeast(1),
                "${totals.answeredQuestions} z ${totals.totalQuestions} pytań",
                color = PrawkoPalette.Mint, track = PrawkoPalette.HeroRaised,
            )
        }
    }
}

@Composable
private fun StudyMetrics(totals: StudyTotals, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyMetric(totals.accuracyPercentage?.let { "$it%" } ?: "—", "Skuteczność", PrawkoSymbol.TARGET, Modifier.weight(1f))
            StudyMetric((totals.attempts - totals.correct).toString(), "Błędne odpowiedzi", PrawkoSymbol.CLOSE, Modifier.weight(1f))
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyMetric(totals.mistakes.toString(), "Do powtórki", PrawkoSymbol.REPLAY, Modifier.weight(1f))
            StudyMetric(totals.favorites.toString(), "Ulubione", PrawkoSymbol.STAR, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StudyMetric(value: String, label: String, icon: PrawkoSymbol, modifier: Modifier) {
    ContentCard(modifier.fillMaxHeight()) {
        IconTile(icon)
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ResultsChart(attempts: List<ExamHistoryItem>, title: String = "Wyniki ostatnich prób") {
    val colors = MaterialTheme.colorScheme
    val description = attempts.joinToString { attempt -> "${attempt.session.score} z ${ExamRules.MAX_SCORE}" }
    ContentCard {
        PrawkoSectionLabel(title)
        Text("Od najstarszej do najnowszej · próg ${ExamRules.PASS_SCORE} pkt", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Canvas(Modifier.fillMaxWidth().height(100.dp).semantics { contentDescription = "Wyniki punktowe: $description" }) {
            val width = size.width / attempts.size
            for ((index, attempt) in attempts.withIndex()) {
                val bar = size.height * (attempt.session.score.toFloat() / ExamRules.MAX_SCORE).coerceIn(0f, 1f)
                drawRect(colors.surfaceContainer, Offset(width * (index + 0.18f), 0f), Size(width * 0.64f, size.height))
                drawRect(
                    if (attempt.session.passed) colors.primary else colors.tertiary,
                    Offset(width * (index + 0.18f), size.height - bar),
                    Size(width * 0.64f, bar),
                )
            }
            val threshold = size.height * (1f - ExamRules.PASS_SCORE.toFloat() / ExamRules.MAX_SCORE)
            drawLine(colors.outline, Offset(0f, threshold), Offset(size.width, threshold), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
        }
        Row(Modifier.fillMaxWidth()) {
            attempts.forEach { attempt ->
                Text(
                    attempt.session.score.toString(), Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun HistoryCard(attempt: ExamHistoryItem, onClick: () -> Unit) {
    val session = attempt.session
    val isScored = session.isScoredAttempt()
    val date = remember(attempt.completedAtEpochMillis) { formatAttemptDate(attempt.completedAtEpochMillis) }
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(PrawkoSymbol.EXAM, accent = session.passed)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isScored) "${session.score} / ${ExamRules.MAX_SCORE} pkt • ${session.outcomeLabel()}" else "Egzamin przerwany",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "${session.mode.title} · $date",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, modifier = Modifier.size(18.dp))
        }
    }
}

@Preview(name = "Postępy — pierwsze uruchomienie", showBackground = true, widthDp = 390, heightDp = 800)
@Composable
private fun ProgressPreview() {
    PrawkoTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            StudyStatistics(
                StudyTotals(0, 0, 0, 0, 0, pl.prawko.app.domain.QuestionType.entries.map { StudyTypeTotal(it, 0, 0) }),
                {},
            )
        }
    }
}
