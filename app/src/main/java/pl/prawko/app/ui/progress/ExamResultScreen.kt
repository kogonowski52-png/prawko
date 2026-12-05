package pl.prawko.app.ui.progress

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionAnswers
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.exam.ExamCompletion
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamRepository
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.ui.exam.title
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.ProgressRing
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.theme.PrawkoPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamResultScreen(
    attemptId: String,
    examRepository: ExamRepository,
    questionRepository: QuestionRepository,
    isDemo: Boolean,
    onBack: () -> Unit,
    onHistory: () -> Unit,
    onPracticeMistakes: (String, Set<String>) -> Unit,
    modifier: Modifier = Modifier,
    onNewExam: (ExamMode) -> Unit,
    onStudy: () -> Unit,
    trialReview: Boolean = false,
) {
    val model: ExamResultViewModel = viewModel(
        key = "result:$attemptId",
        factory = viewModelFactory {
            initializer { ExamResultViewModel(attemptId, examRepository, questionRepository) }
        },
    )
    val review by model.review.collectAsStateWithLifecycle()
    var showAll by rememberSaveable(attemptId) { mutableStateOf(false) }
    var showReview by rememberSaveable(attemptId) { mutableStateOf(false) }
    var scrollToReview by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(scrollToReview) {
        if (scrollToReview) {
            list.animateScrollToItem(3)
            scrollToReview = false
        }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().testTag("exam-result"),
            state = list,
            contentPadding = PaddingValues(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Column { ProgressHeader("Wynik egzaminu", isDemo, onBack) }
            }
            when (val state = review) {
                ProgressLoad.Loading -> item { ProgressLoading() }
                ProgressLoad.Failed -> item {
                    ProgressMessage(
                        "Nie udało się wczytać wyniku",
                        "Spróbuj ponownie odczytać szczegóły próby.",
                        PrawkoSymbol.EXAM,
                        "Spróbuj ponownie",
                        model::reload,
                    )
                }
                is ProgressLoad.Ready -> {
                    val result = state.data
                    if (result == null) {
                        item {
                            ProgressMessage(
                                "Brak zapisanego wyniku",
                                if (trialReview) "Wróć do ekranu głównego." else "Zakończone próby znajdziesz w historii egzaminów.",
                                PrawkoSymbol.ARCHIVE,
                                if (trialReview) "Wróć" else "Zobacz historię",
                                if (trialReview) onBack else onHistory,
                            )
                        }
                    } else {
                        item(key = "summary") {
                            ResultSummary(result)
                        }
                        item(key = "actions") {
                            ResultActions(
                                result = result,
                                trialReview = trialReview,
                                onReview = {
                                    showReview = true
                                    scrollToReview = true
                                },
                                onNewExam = { onNewExam(result.session.mode) },
                                onStudy = onStudy,
                                onHistory = onHistory,
                                onPractice = {
                                    onPracticeMistakes(result.session.datasetVersion, result.reviewableMistakeIds)
                                },
                            )
                        }
                        if (showReview) {
                            item(key = "review-filter") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    PrawkoSectionLabel("Przegląd odpowiedzi")
                                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                        SegmentedButton(
                                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                            selected = !showAll,
                                            onClick = { showAll = false },
                                            label = { Text("Do powtórki") },
                                        )
                                        SegmentedButton(
                                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                            selected = showAll,
                                            onClick = { showAll = true },
                                            label = { Text("Wszystkie") },
                                        )
                                    }
                                }
                            }
                            val reviewable = if (showAll) result.answers else result.mistakes
                            val answers = if (trialReview) reviewable.filter { it.chosen != null } else reviewable
                            if (answers.isEmpty()) {
                                item(key = "all-correct") {
                                    ProgressMessage(
                                        "Brak odpowiedzi do przejrzenia",
                                        "W tej próbie nie ma zapisanych odpowiedzi pasujących do tego widoku.",
                                        PrawkoSymbol.CHECK,
                                    )
                                }
                            }
                            items(answers, key = { "question:${it.questionId}" }) { answer ->
                                AnswerReviewCard(answer, isScored = result.isScored)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ResultActions(
    result: ExamReview,
    trialReview: Boolean,
    onReview: () -> Unit,
    onNewExam: () -> Unit,
    onStudy: () -> Unit,
    onHistory: () -> Unit,
    onPractice: () -> Unit,
) {
    ContentCard {
        PrawkoPrimaryButton("Przejrzyj odpowiedzi", onReview, Modifier.fillMaxWidth(), PrawkoSymbol.LIST)
        if (trialReview) {
            OutlinedButton(onClick = onNewExam, modifier = Modifier.fillMaxWidth()) { Text("Wróć do egzaminów") }
            return@ContentCard
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.3f) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onNewExam, modifier = Modifier.weight(1f)) { Text("Nowy egzamin") }
                    OutlinedButton(onClick = onStudy, modifier = Modifier.weight(1f)) { Text("Wróć do nauki") }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onNewExam, modifier = Modifier.fillMaxWidth()) { Text("Nowy egzamin") }
                    OutlinedButton(onClick = onStudy, modifier = Modifier.fillMaxWidth()) { Text("Wróć do nauki") }
                }
            }
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (result.isScored && result.reviewableMistakeIds.isNotEmpty()) {
                TextButton(onClick = onPractice) { Text("Przećwicz błędy") }
            }
            TextButton(onClick = onHistory) { Text("Historia egzaminów") }
        }
    }
}

@Composable
private fun ResultSummary(review: ExamReview) {
    val session = review.session
    var visible by remember(session.id) { mutableStateOf(false) }
    val opacity by animateFloatAsState(if (visible) 1f else 0.82f, tween(200), label = "Wynik egzaminu")
    LaunchedEffect(session.id) { visible = true }
    val whenCompleted = session.completedAtEpochMs ?: session.startedAtEpochMs
    val date = remember(whenCompleted) { formatAttemptDate(whenCompleted) }
    Column(Modifier.alpha(opacity), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = PrawkoPalette.Hero,
            contentColor = Color.White,
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                ResultBadge(
                    label = session.outcomeLabel(),
                    color = if (session.passed) PrawkoPalette.Mint else PrawkoPalette.HeroRaised,
                    textColor = if (session.passed) PrawkoPalette.Hero else Color.White,
                )
                if (review.isScored) {
                    val fraction = session.score.toFloat() / review.maxScore.coerceAtLeast(1)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${session.score} / ${review.maxScore} pkt", style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"))
                            Text("Próg zaliczenia ${ExamRules.PASS_SCORE} pkt", color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (LocalDensity.current.fontScale <= 1.3f) {
                            ProgressRing(fraction, PrawkoPalette.Mint, PrawkoPalette.HeroRaised, Modifier.size(80.dp)) {
                                PrawkoIcon(if (session.passed) PrawkoSymbol.TROPHY else PrawkoSymbol.TARGET, Modifier.size(30.dp), tint = PrawkoPalette.Mint)
                            }
                        }
                    }
                    ProgressTrack(fraction, "${session.score} z ${review.maxScore} punktów", color = PrawkoPalette.Mint, track = PrawkoPalette.HeroRaised)
                }
                val reason = when (session.completion) {
                    ExamCompletion.TIME_EXPIRED -> "Upłynął czas egzaminu."
                    ExamCompletion.DEVICE_RESTARTED -> "Urządzenie uruchomiło się ponownie podczas egzaminu."
                    ExamCompletion.MEDIA_UNAVAILABLE -> "Materiał potrzebny do pytania nie był dostępny."
                    ExamCompletion.ABANDONED -> "Zakończono próbę przed ostatnim pytaniem."
                    ExamCompletion.COMPLETED, null -> null
                }
                if (reason != null) Text(reason, color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${session.mode.title} · kat. ${session.category.name} · $date",
                    color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        ContentCard {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnswerCount(review.correctCount, "Poprawne", Modifier.weight(1f))
                VerticalDivider(Modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.outlineVariant)
                AnswerCount(review.incorrectCount, "Błędne", Modifier.weight(1f))
                VerticalDivider(Modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.outlineVariant)
                AnswerCount(review.noAnswerCount, "Bez odpowiedzi", Modifier.weight(1.15f).padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
private fun AnswerCount(count: Int, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(count.toString(), style = MaterialTheme.typography.titleLarge)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun AnswerReviewCard(answer: ReviewedAnswer, isScored: Boolean) {
    val colors = MaterialTheme.colorScheme
    val isCorrect = answer.chosen == answer.correct
    val caption = when {
        isCorrect -> "Poprawna"
        answer.chosen == null -> "Pominięta"
        else -> "Błędna"
    }
    OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Pytanie ${answer.number}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        answer.type.progressLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                ResultBadge(
                    label = caption,
                    color = when {
                        isCorrect -> colors.secondaryContainer
                        answer.chosen == null -> colors.surfaceVariant
                        else -> colors.errorContainer
                    },
                    textColor = when {
                        isCorrect -> colors.onSecondaryContainer
                        answer.chosen == null -> colors.onSurfaceVariant
                        else -> colors.onErrorContainer
                    },
                )
            }
            Text(
                answer.question?.prompt ?: "Treść z katalogu niedostępna · ID ${answer.questionId}",
                style = MaterialTheme.typography.bodyLarge,
            )
            HorizontalDivider(color = colors.outlineVariant)
            ReviewAnswer(
                label = "Twój wybór",
                value = answer.chosen?.let { choiceLabel(answer.question, it) } ?: "Brak odpowiedzi",
            )
            ReviewAnswer(
                label = "Poprawna odpowiedź",
                value = choiceLabel(answer.question, answer.correct),
                color = colors.primary,
            )
            if (isScored) {
                Text(
                    "${answer.earned} / ${answer.points} pkt",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReviewAnswer(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun ResultBadge(label: String, color: Color, textColor: Color) {
    Surface(color = color, contentColor = textColor, shape = CircleShape) {
        Text(label, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
    }
}

private fun choiceLabel(question: Question?, choice: AnswerChoice): String {
    val options = question?.answers as? QuestionAnswers.MultipleChoice ?: return choice.label
    val text = when (choice) {
        AnswerChoice.A -> options.optionA
        AnswerChoice.B -> options.optionB
        AnswerChoice.C -> options.optionC
        AnswerChoice.YES, AnswerChoice.NO -> return choice.label
    }
    return "${choice.label} · $text"
}
