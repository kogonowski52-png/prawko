package pl.prawko.app.ui.theory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.prawko.app.data.theory.TheoryAttempt
import pl.prawko.app.data.theory.TheoryContent
import pl.prawko.app.data.theory.TheoryFeature
import pl.prawko.app.data.theory.TheoryProgressRepository
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.theory.TheoryCheck
import pl.prawko.app.domain.theory.TheoryLesson
import pl.prawko.app.domain.theory.TheoryReview
import pl.prawko.app.domain.theory.TheorySectionKind
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.study.StudyHeader

@Composable
internal fun TheoryLessonDestination(feature: TheoryFeature, category: LicenseCategory, lessonId: String, onBack: () -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<TheoryLesson>?>(null, feature, category, lessonId, retry) {
        value = null
        value = theoryLoad {
            val summary = feature.content.index().topicsFor(category).flatMap { it.lessons }
                .single { it.id == lessonId && it.review == TheoryReview.VERIFIED }
            feature.content.lesson(summary)
        }
    }
    val loaded = result ?: return TheoryLoading("Lekcja", onBack)
    val lesson = loaded.getOrNull() ?: return TheoryUnavailable("Lekcja", "Nie udało się otworzyć lekcji dla tej kategorii.", onBack) { retry++ }
    val factory = remember(feature, category, lesson) {
        viewModelFactory { initializer { TheoryLessonModel(feature.progress, category, lesson) } }
    }
    val model: TheoryLessonModel = viewModel(key = "theory:$category:$lessonId:${lesson.summary.revision}:$retry", factory = factory)
    val state by model.state.collectAsStateWithLifecycle()
    val read = state ?: return TheoryLoading("Lekcja", onBack)
    val (progress, history) = read.getOrNull()
        ?: return TheoryUnavailable("Lekcja", "Nie udało się odczytać postępu lekcji.", onBack) { retry++ }
    val step = progress?.step ?: 0
    val answers = progress?.answers() ?: List(lesson.checks.size) { -1 }
    val attempt = history.firstOrNull { it.id == progress?.resultId }
    TheoryLessonScreen(lesson, feature.content, step, answers, attempt, history, model.saving, model.failed,
        model::move, model::select, model::submit, model::restart, onBack)
}

private class TheoryLessonModel(
    private val repository: TheoryProgressRepository,
    private val category: LicenseCategory,
    private val lesson: TheoryLesson,
) : ViewModel() {
    val state = repository.observeLesson(category, lesson).map { Result.success(it) }
        .catch { emit(Result.failure(it)) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun move(step: Int) = write { repository.move(category, lesson, step) }
    fun select(index: Int, choice: Int) = write { repository.select(category, lesson, index, choice) }
    fun submit() = write { repository.submit(category, lesson) }
    fun restart(step: Int) = write { repository.restart(category, lesson, step) }

    private fun write(action: suspend () -> Unit) {
        if (saving) return
        saving = true
        failed = false
        viewModelScope.launch {
            try {
                failed = theoryLoad(action).isFailure
            } finally {
                saving = false
            }
        }
    }
}

@Composable
private fun TheoryLessonScreen(
    lesson: TheoryLesson, content: TheoryContent, step: Int, answers: List<Int>, attempt: TheoryAttempt?, history: List<TheoryAttempt>,
    saving: Boolean, failed: Boolean, onStep: (Int) -> Unit, onSelect: (Int, Int) -> Unit,
    onSubmit: () -> Unit, onRepeat: (Int) -> Unit, onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 740.dp).fillMaxSize().testTag("theory-lesson")) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyHeader(lesson.summary.title, onBack)
                ProgressTrack(if (attempt?.passed == true) 1f else step.toFloat() / (lesson.quizStep + 1),
                    "Postęp lekcji. Krok ${step + 1} z ${lesson.quizStep + 1}")
            }
            key(step, attempt?.id) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when {
                        attempt != null -> TheoryResult(lesson, attempt, saving, onRepeat)
                        step == 0 -> ContentCard {
                            LabelPill("Lekcja · ${lesson.sections.size} części")
                            Text(lesson.summary.intro, style = MaterialTheme.typography.titleLarge)
                            Text("Podstawa prawna", style = MaterialTheme.typography.titleSmall)
                            TheorySourceLink(lesson.citation)
                        }
                        step < lesson.quizStep -> {
                            val part = lesson.sections[step - 1]
                            ContentCard {
                                LabelPill(when (part.kind) {
                                    TheorySectionKind.CONCEPT -> "Zagadnienie"
                                    TheorySectionKind.RULE -> "Zasada"
                                    TheorySectionKind.SITUATION -> "Sytuacja na drodze"
                                })
                                Text(part.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                                Text(part.body, style = MaterialTheme.typography.bodyLarge)
                                part.figure?.let { TheoryIllustration(it, content) }
                                TheorySourceLink(lesson.citation)
                            }
                        }
                        else -> {
                            Text("Sprawdzian wiedzy", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                            Text("Zaliczysz lekcję, gdy poprawnie odpowiesz na wszystkie pytania sprawdzianu.")
                            lesson.checks.forEachIndexed { index, check ->
                                TheoryQuizQuestion(check, answers.getOrNull(index), !saving) { onSelect(index, it) }
                            }
                        }
                    }
                    if (history.isNotEmpty() && (step == 0 || attempt != null)) TheoryHistory(history)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (failed) Text("Nie udało się zapisać zmiany. Spróbuj ponownie.", color = MaterialTheme.colorScheme.error)
                if (attempt != null) {
                    PrawkoPrimaryButton("Wróć do kursu", onBack, Modifier.fillMaxWidth(), enabled = !saving)
                } else {
                    PrawkoPrimaryButton(when (step) {
                        0 -> "Rozpocznij lekcję"
                        lesson.quizStep - 1 -> "Przejdź do sprawdzianu"
                        lesson.quizStep -> "Sprawdź wynik"
                        else -> "Dalej"
                    }, if (step == lesson.quizStep) onSubmit else { { onStep(step + 1) } }, Modifier.fillMaxWidth(),
                        enabled = !saving && (step != lesson.quizStep || answers.all { it >= 0 }))
                    if (step > 0) TextButton(onClick = { onStep(step - 1) }, enabled = !saving, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Poprzednia część")
                    }
                }
            }
        }
    }
}

@Composable
private fun TheoryQuizQuestion(check: TheoryCheck, selected: Int?, enabled: Boolean, onSelect: (Int) -> Unit) {
    ContentCard {
        Text(check.prompt, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            check.options.forEachIndexed { index, option ->
                val checked = index == selected
                Surface(shape = MaterialTheme.shapes.medium, color = if (checked) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)
                        .selectable(selected = checked, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(index) })
                        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(option, color = if (checked) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun TheoryResult(lesson: TheoryLesson, attempt: TheoryAttempt, saving: Boolean, onRepeat: (Int) -> Unit) {
    ContentCard {
        Text(if (attempt.passed) "Lekcja ukończona" else "Wynik sprawdzianu", Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall)
        Text("Poprawne odpowiedzi · ${attempt.correct} z ${attempt.total}", style = MaterialTheme.typography.titleMedium)
        if (!attempt.passed) Text("Wróć do fragmentów związanych z błędami i spróbuj ponownie.")
    }
    val answers = attempt.selections.split(',').map(String::toInt)
    lesson.checks.forEachIndexed { index, check ->
        if (answers[index] != check.answer) ContentCard {
            Text(check.prompt, style = MaterialTheme.typography.titleMedium)
            Text("Poprawna odpowiedź · ${check.options[check.answer]}", color = MaterialTheme.colorScheme.primary)
            Text(check.feedback)
            TextButton(onClick = { onRepeat(check.section + 1) }, enabled = !saving) { Text("Powtórz ten fragment") }
        }
    }
    TextButton(onClick = { onRepeat(lesson.quizStep) }, enabled = !saving) { Text("Powtórz sprawdzian") }
}

@Composable
private fun TheoryHistory(history: List<TheoryAttempt>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ContentCard {
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Ukryj historię" else "Historia lekcji · ${history.size}") }
        if (expanded) history.forEach { attempt ->
            val date = Instant.ofEpochMilli(attempt.submittedAt).atZone(ZoneId.systemDefault()).format(AttemptDate)
            Text("$date · ${attempt.correct}/${attempt.total} · ${if (attempt.passed) "Zaliczona" else "Do powtórki"} · wersja ${attempt.revision}",
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val AttemptDate = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
