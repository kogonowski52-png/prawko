package pl.prawko.app.ui.study

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.MediaRepository
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionMediaType
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.StudyProgressRepository
import pl.prawko.app.domain.correctChoice
import pl.prawko.app.domain.primaryMediaReference
import pl.prawko.app.ui.components.AnswerChoices
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.QuestionWorkspace
import pl.prawko.app.ui.components.ScreenTitle
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.media.QuestionMediaContent
import pl.prawko.app.ui.signs.RoadSignsShortcut
import pl.prawko.app.data.theory.TheoryContent
import pl.prawko.app.ui.theory.TheoryAnswerExplanation
import pl.prawko.app.ui.theory.TheoryShortcut
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@Composable
internal fun StudyScreen(
    questions: List<Question>,
    progressRepository: StudyProgressRepository,
    mediaRepository: MediaRepository,
    isDemo: Boolean,
    onBack: () -> Unit,
    onStats: () -> Unit,
    modifier: Modifier = Modifier,
    initialMistakeIds: Set<String>? = null,
    requestedCollection: StudyCollection? = null,
    onCollectionHandled: () -> Unit = {},
    resumeStudy: Boolean = false,
    onPlan: (() -> Unit)? = null,
    onTraining: (() -> Unit)? = null,
    category: LicenseCategory = LicenseCategory.B,
    onSigns: (() -> Unit)? = null,
    onTheory: (() -> Unit)? = null,
    onTheoryTopics: (() -> Unit)? = null,
    theory: TheoryContent? = null,
    topicTitle: String? = null,
    speech: StudySpeechControlsConfig? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val content = Modifier.widthIn(max = 1_040.dp).fillMaxWidth()
        if (questions.isEmpty()) {
            StudyMessage(
                title = "Brak bazy pytań",
                detail = "Do nauki potrzebny jest katalog pytań.",
                action = "Wróć",
                onAction = onBack,
                modifier = content,
            )
        } else {
            val factory = remember(questions, initialMistakeIds, progressRepository) {
                viewModelFactory {
                    initializer {
                        StudyViewModel(questions, initialMistakeIds, progressRepository, createSavedStateHandle())
                    }
                }
            }
            val model: StudyViewModel = viewModel(
                key = "study-${questions.first().datasetVersion}",
                factory = factory,
            )
            StudyContent(
                model, mediaRepository, isDemo, initialMistakeIds != null, onBack, onStats, content,
                requestedCollection, onCollectionHandled, resumeStudy, onPlan, onTraining, category, onSigns, onTheory,
                onTheoryTopics, theory, topicTitle, speech,
            )
        }
    }
}

@Composable
private fun StudyContent(
    model: StudyViewModel,
    mediaRepository: MediaRepository,
    isDemo: Boolean,
    reviewExam: Boolean,
    onBack: () -> Unit,
    onStats: () -> Unit,
    modifier: Modifier,
    requestedCollection: StudyCollection?,
    onCollectionHandled: () -> Unit,
    resumeStudy: Boolean,
    onPlan: (() -> Unit)?,
    onTraining: (() -> Unit)?,
    category: LicenseCategory,
    onSigns: (() -> Unit)?,
    onTheory: (() -> Unit)?,
    onTheoryTopics: (() -> Unit)?,
    theory: TheoryContent?,
    topicTitle: String?,
    speech: StudySpeechControlsConfig?,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val series = state.series
    val speechPlayer = if (speech != null && series != null && !series.completed) rememberStudySpeechPlayer() else null
    var askToLeave by rememberSaveable { mutableStateOf(false) }
    val selectRequested = {
        requestedCollection?.let { model.updateFilters(state.filters.copy(collection = it, type = null, points = null)) }
        onCollectionHandled()
    }
    LaunchedEffect(requestedCollection, series == null) {
        if (requestedCollection != null && series == null) selectRequested()
    }
    LaunchedEffect(resumeStudy, state.progressReady, state.progressFailed) {
        if (resumeStudy && state.progressReady && !state.progressFailed) {
            model.resumeLearning()
            onCollectionHandled()
        }
    }

    if (requestedCollection != null && series != null) {
        AlertDialog(
            onDismissRequest = onCollectionHandled,
            title = { Text("Otworzyć inny zestaw?") },
            text = { Text("Bieżąca seria się zakończy. Sprawdzone odpowiedzi zostaną zapisane.") },
            confirmButton = {
                TextButton(enabled = !state.saving, onClick = {
                    model.clearSeries()
                    selectRequested()
                }) { Text("Otwórz zestaw") }
            },
            dismissButton = { TextButton(onClick = onCollectionHandled) { Text("Zostań w serii") } },
        )
    }

    val closeSeries = {
        if (state.saving) {
            Unit
        } else if (series != null && !series.completed) {
            askToLeave = true
        } else {
            model.clearSeries()
        }
    }
    BackHandler(enabled = series != null) { closeSeries() }

    if (askToLeave) {
        AlertDialog(
            onDismissRequest = { askToLeave = false },
            title = { Text("Zakończyć tę serię?") },
            text = { Text("Sprawdzone odpowiedzi i ulubione pytania pozostaną zapisane.") },
            confirmButton = {
                TextButton(onClick = {
                    model.clearSeries()
                    askToLeave = false
                }) { Text("Zakończ serię") }
            },
            dismissButton = { TextButton(onClick = { askToLeave = false }) { Text("Kontynuuj naukę") } },
        )
    }

    when {
        series != null && series.completed -> StudyComplete(
            series = series,
            onBack = model::clearSeries,
            onStats = onStats,
            modifier = modifier,
        )
        series != null -> model.currentQuestion(series)?.let { question ->
            key(question.id, series.index) {
                StudyQuestion(
                    question = question,
                    state = StudyQuestionState(
                        index = series.index,
                        total = series.questionIndices.size,
                        selection = series.selected,
                        checked = series.checked,
                        selectionLocked = series.attemptId != null,
                        saving = state.saving,
                        answerSaveFailed = state.answerSaveFailed,
                        favorite = state.progress[question.id]?.isFavorite == true,
                        favoriteEnabled = state.progressReady && question.id !in state.favoriteChanges,
                        favoriteError = state.favoriteError == question.id,
                    ),
                    mediaRepository = mediaRepository,
                    onBack = closeSeries,
                    onSelect = model::select,
                    onCheck = model::checkAnswer,
                    onNext = model::next,
                    onFavorite = { model.toggleFavorite(question) },
                    modifier = modifier,
                    theory = theory,
                    speech = speech,
                    speechPlayer = speechPlayer,
                )
            }
        }
        state.progressFailed -> StudyMessage(
            title = "Postęp chwilowo niedostępny",
            detail = "Spróbuj ponownie wczytać postęp nauki.",
            action = "Spróbuj ponownie",
            onAction = model::observeProgress,
            modifier = modifier,
            onBack = onBack,
        )
        !state.progressReady -> Column(
            modifier = modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            StudyHeader("Nauka", onBack)
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Text("Wczytuję postęp nauki")
            }
        }
        else -> StudySetup(
            pool = model.pool,
            state = state,
            isDemo = isDemo,
            reviewExam = reviewExam,
            onFilters = model::updateFilters,
            onStart = model::start,
            onBack = onBack,
            onStats = onStats,
            modifier = modifier,
            onPlan = onPlan,
            onTraining = onTraining,
            category = category,
            onSigns = onSigns,
            onTheory = onTheory,
            onTheoryTopics = onTheoryTopics,
            topicTitle = topicTitle,
        )
    }
}

private enum class StudySet(
    val title: String,
    val icon: PrawkoSymbol,
    val collection: StudyCollection,
    val type: QuestionType? = null,
) {
    ALL("Wszystkie pytania", PrawkoSymbol.LAYERS, StudyCollection.ALL),
    BASIC("Podstawowe", PrawkoSymbol.BOOK, StudyCollection.ALL, QuestionType.BASIC),
    SPECIALIST("Specjalistyczne", PrawkoSymbol.EXAM, StudyCollection.ALL, QuestionType.SPECIALIST),
    MISTAKES("Błędne odpowiedzi", PrawkoSymbol.REPLAY, StudyCollection.MISTAKES),
    FAVORITES("Ulubione", PrawkoSymbol.STAR, StudyCollection.FAVORITES),
    UNANSWERED("Nierozwiązane", PrawkoSymbol.TARGET, StudyCollection.UNANSWERED),
}

@Composable
private fun StudySetup(
    pool: List<Question>,
    state: StudyState,
    isDemo: Boolean,
    reviewExam: Boolean,
    onFilters: (StudyFilters) -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
    onStats: () -> Unit,
    modifier: Modifier,
    onPlan: (() -> Unit)? = null,
    onTraining: (() -> Unit)? = null,
    category: LicenseCategory = LicenseCategory.B,
    onSigns: (() -> Unit)? = null,
    onTheory: (() -> Unit)? = null,
    onTheoryTopics: (() -> Unit)? = null,
    topicTitle: String? = null,
) {
    val filters = state.filters
    val counts = remember(pool, state.progress) {
        StudySet.entries.associateWith { set ->
            studyQuestionIndices(pool, state.progress, StudyFilters(collection = set.collection, type = set.type)).size
        }
    }
    val remaining = remember(pool, filters, state.progress) { studyQuestionIndices(pool, state.progress, filters).size }
    val done = pool.size - counts.getValue(StudySet.UNANSWERED)
    val noMatches = when {
        pool.isEmpty() -> "W tym katalogu nie ma pytań do powtórki."
        filters.points != null || filters.type != null -> "Brak pytań spełniających wybrane filtry."
        filters.collection == StudyCollection.MISTAKES -> "Tutaj pojawią się pytania, na które ostatnio udzielisz błędnej odpowiedzi."
        filters.collection == StudyCollection.FAVORITES -> "Dotknij gwiazdki przy pytaniu, żeby je tu zapisać."
        filters.collection == StudyCollection.UNANSWERED -> "Wszystkie pytania w tym zestawie mają już zapisaną odpowiedź."
        else -> "Brak pytań spełniających wybrane filtry."
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = when {
            LocalDensity.current.fontScale > 1.45f || maxWidth < 338.dp -> 1
            maxWidth >= 740.dp -> 3
            else -> 2
        }
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                val title = when {
                    topicTitle != null -> "Nauka działami"
                    reviewExam -> "Powtórka błędów"
                    isDemo -> "Nauka DEMO"
                    else -> "Nauka pytań"
                }
                if (reviewExam || topicTitle != null) StudyHeader(title, onBack)
                else ScreenTitle(title, description = "Kategoria ${category.name}")
                if (topicTitle != null) Text("$topicTitle · kategoria ${category.name}", style = MaterialTheme.typography.titleMedium)
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("Przerobiono $done z ${pool.size} pytań", style = MaterialTheme.typography.titleMedium)
                        ProgressTrack(done.toFloat() / pool.size.coerceAtLeast(1), "$done z ${pool.size} pytań")
                        TextButton(onClick = onStats, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text("Zobacz statystyki", Modifier.padding(end = 8.dp))
                            PrawkoIcon(PrawkoSymbol.ARROW_RIGHT, Modifier.size(16.dp))
                        }
                    }
                }
                if (onPlan != null) {
                    ActionTile(
                        "Inteligentne powtórki", PrawkoSymbol.REPLAY, onPlan, Modifier.fillMaxWidth(),
                        "Plan na 7 dni z nowymi pytaniami i utrwalaniem materiału.", accent = true,
                    )
                }
                if (onSigns != null) RoadSignsShortcut(onSigns)
                if (onTheory != null) TheoryShortcut(onTheory)
                if (onTheoryTopics != null) {
                    ActionTile("Nauka działami", PrawkoSymbol.LAYERS, onTheoryTopics, Modifier.fillMaxWidth(),
                        "Rozwiązuj pytania z wybranego tematu.")
                }
                PrawkoSectionLabel("Wybierz zestaw")
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    StudySet.entries.chunked(columns).forEach { group ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            group.forEach { set ->
                                ActionTile(
                                    title = set.title, icon = set.icon,
                                    onClick = { onFilters(filters.copy(collection = set.collection, type = set.type)) },
                                    modifier = Modifier.weight(1f),
                                    detail = questionCount(counts.getValue(set)),
                                    selected = set.collection == filters.collection && set.type == filters.type,
                                    accent = set in listOf(StudySet.ALL, StudySet.MISTAKES, StudySet.UNANSWERED),
                                )
                            }
                        }
                    }
                }
                if (onTraining != null) {
                    ActionTile("Trening PRO", PrawkoSymbol.LAYERS, onTraining, Modifier.fillMaxWidth(), "Własne zestawy · Premium")
                }
                ContentCard {
                    StudyFiltersGroup(
                        label = "Typ pytania",
                        values = listOf(null to "Wszystkie typy", QuestionType.BASIC to "Tylko podstawowe", QuestionType.SPECIALIST to "Tylko specjalistyczne"),
                        selected = filters.type,
                        onSelect = { onFilters(filters.copy(type = it)) },
                    )
                    StudyFiltersGroup(
                        label = "Punktacja",
                        values = listOf(null to "Każda", 1 to "1 pkt", 2 to "2 pkt", 3 to "3 pkt"),
                        selected = filters.points,
                        onSelect = { onFilters(filters.copy(points = it)) },
                    )
                    StudyFiltersGroup(
                        label = "Kolejność",
                        values = listOf(StudyOrder.SEQUENTIAL to "Po kolei", StudyOrder.RANDOM to "Losowo"),
                        selected = filters.order,
                        onSelect = { onFilters(filters.copy(order = it)) },
                    )
                }
            }
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (remaining > 0) {
                            Text(
                                questionCount(remaining), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            StudyAction("Rozpocznij naukę", onStart)
                        } else {
                            Text(noMatches, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            if (pool.isNotEmpty()) TextButton(onClick = { onFilters(StudyFilters()) }) { Text("Wyczyść filtry") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> StudyFiltersGroup(label: String, values: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PrawkoSectionLabel(label)
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            values.forEach { (value, text) ->
                val matches = value == selected
                FilterChip(
                    selected = matches,
                    onClick = { onSelect(value) },
                    label = { Text(text) },
                    leadingIcon = if (matches) {
                        { PrawkoIcon(PrawkoSymbol.CHECK, Modifier.size(16.dp)) }
                    } else null,
                )
            }
        }
    }
}

internal data class StudyQuestionState(
    val index: Int,
    val total: Int,
    val selection: AnswerChoice?,
    val checked: Boolean,
    val selectionLocked: Boolean,
    val saving: Boolean,
    val answerSaveFailed: Boolean,
    val favorite: Boolean,
    val favoriteEnabled: Boolean,
    val favoriteError: Boolean,
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun StudyQuestion(
    question: Question,
    state: StudyQuestionState,
    mediaRepository: MediaRepository,
    onBack: () -> Unit,
    onSelect: (AnswerChoice) -> Unit,
    onCheck: () -> Unit,
    onNext: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier,
    reviewLabel: String? = null,
    theory: TheoryContent? = null,
    speech: StudySpeechControlsConfig? = null,
    speechPlayer: StudySpeechPlayer? = null,
) {
    val feedback = remember { BringIntoViewRequester() }
    val correct = question.answers.correctChoice
    val pickedCorrect = correct == state.selection

    Column(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StudyHeader(
                title = "Pytanie ${state.index + 1} z ${state.total}",
                onBack = onBack,
                backEnabled = !state.saving,
                trailing = {
                    FavoriteQuestionButton(
                        checked = state.favorite,
                        enabled = state.favoriteEnabled,
                        onToggle = onFavorite,
                    )
                },
            )
            val answered = state.index + if (state.checked) 1 else 0
            ProgressTrack(
                fraction = answered.toFloat() / state.total,
                description = "Rozwiązano $answered z ${state.total} pytań w serii",
            )
        }
        QuestionWorkspace(
            modifier = Modifier.weight(1f),
            context = {
                ContentCard {
                    val type = if (question.type == QuestionType.BASIC) "Podstawowe" else "Specjalistyczne"
                    LabelPill("$type · ${question.points} pkt")
                    reviewLabel?.let { label ->
                        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(question.prompt, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge.copy(lineHeight = 32.sp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (speech != null && speechPlayer != null) StudySpeechButtons(question, speechPlayer, speech)
                        QuestionReportButton(question)
                    }
                    if (speechPlayer != null) StudySpeechMessage(speechPlayer.status)
                }
                question.primaryMediaReference?.let { reference ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val label = when (reference.type) {
                            QuestionMediaType.VIDEO -> "Film do pytania"
                            QuestionMediaType.IMAGE -> "Zdjęcie do pytania"
                            null -> "Materiał do pytania"
                        }
                        PrawkoSectionLabel(label)
                        QuestionMediaContent(question = question, repository = mediaRepository, controls = true)
                    }
                }
            },
            answers = {
                PrawkoSectionLabel(if (state.checked) "Sprawdzenie odpowiedzi" else "Wybierz odpowiedź")
                AnswerChoices(
                    answers = question.answers,
                    selection = state.selection,
                    enabled = !state.selectionLocked,
                    checked = state.checked,
                    onSelect = onSelect,
                    spacious = true,
                )
                if (state.checked) {
                    StudyFeedback(pickedCorrect, correct.label, Modifier.bringIntoViewRequester(feedback))
                    LaunchedEffect(Unit) { feedback.bringIntoView() }
                    TheoryAnswerExplanation(question, theory)
                }
                if (state.favoriteError) {
                    Text(
                        "Nie udało się zmienić ulubionych. Spróbuj ponownie.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            },
        )
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.answerSaveFailed) {
                        Text(
                            if (state.checked) "Nie udało się przejść dalej. Spróbuj ponownie."
                            else "Nie zapisano odpowiedzi. Spróbuj ponownie.",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    val label = when {
                        state.saving -> "Zapisywanie odpowiedzi…"
                        state.answerSaveFailed && state.checked -> "Przejdź dalej ponownie"
                        state.answerSaveFailed && state.selection != null -> "Zapisz odpowiedź ponownie"
                        !state.checked -> "Sprawdź odpowiedź"
                        state.index == state.total - 1 -> "Zakończ serię"
                        else -> "Następne pytanie"
                    }
                    StudyAction(
                        label = label,
                        onClick = if (state.checked) onNext else onCheck,
                        enabled = state.selection != null && !state.saving,
                    )
                }
            }
        }
    }
}

@Preview(name = "Zestawy nauki", showBackground = true, widthDp = 393, heightDp = 850)
@Composable
private fun StudySetupPreview() {
    PrawkoTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            StudySetup(emptyList(), StudyState(StudyFilters(), null), true, false, {}, {}, {}, {}, Modifier.fillMaxSize())
        }
    }
}

private val FavoritePath = PathParser().parsePathString(
    "M12 2.8 L14.9 8.7 L21.4 9.6 L16.7 14.2 L17.8 20.7 L12 17.6 L6.2 20.7 L7.3 14.2 L2.6 9.6 L9.1 8.7 Z",
).toPath()

@Composable
private fun FavoriteQuestionButton(checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val tint = MaterialTheme.colorScheme.primary
    IconToggleButton(
        checked = checked,
        onCheckedChange = { onToggle() },
        enabled = enabled,
        modifier = Modifier.semantics {
            contentDescription = if (checked) "Usuń z ulubionych" else "Dodaj do ulubionych"
        },
    ) {
        Canvas(Modifier.size(24.dp)) {
            with(drawContext.canvas) {
                save()
                scale(size.width / 24f, size.height / 24f)
            }
            if (checked) drawPath(FavoritePath, tint)
            else drawPath(FavoritePath, tint, style = Stroke(width = 1.65f))
            drawContext.canvas.restore()
        }
    }
}

@Composable
private fun StudyFeedback(correct: Boolean, correctAnswer: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val color = if (correct) colors.primaryContainer else colors.errorContainer
    val contentColor = if (correct) colors.onPrimaryContainer else colors.onErrorContainer
    Surface(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        shape = MaterialTheme.shapes.medium,
        color = color,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrawkoIcon(if (correct) PrawkoSymbol.CHECK else PrawkoSymbol.CLOSE, Modifier.size(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (correct) "Dobra odpowiedź" else "Niepoprawna odpowiedź",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (!correct) Text("Poprawna odpowiedź to $correctAnswer.", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StudyComplete(
    series: StudySeries,
    onBack: () -> Unit,
    onStats: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        StudyHeader("Ukończono serię", onBack)
        Surface(
            color = PrawkoPalette.Hero,
            contentColor = Color.White,
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "${series.correctCount} z ${series.questionIndices.size}",
                    style = MaterialTheme.typography.displaySmall,
                    color = PrawkoPalette.Mint,
                )
                Text("poprawnych odpowiedzi", style = MaterialTheme.typography.titleMedium)
            }
        }
        StudyAction("Wybierz kolejną serię", onBack)
        TextButton(onClick = onStats) { Text("Zobacz statystyki") }
    }
}

@Composable
internal fun StudyHeader(
    title: String,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            enabled = backEnabled,
            modifier = Modifier.background(MaterialTheme.colorScheme.surface, CircleShape),
        ) {
            PrawkoIcon(PrawkoSymbol.ARROW_LEFT, contentDescription = "Wróć")
        }
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        trailing()
    }
}

@Composable
private fun StudyMessage(
    title: String,
    detail: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier,
    onBack: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (onBack != null) {
            StudyHeader(title, onBack)
        } else {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        }
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StudyAction(action, onAction)
    }
}

@Composable
private fun StudyAction(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = MaterialTheme.shapes.medium,
        enabled = enabled,
    ) {
        Text(label)
        Spacer(Modifier.size(8.dp))
        PrawkoIcon(PrawkoSymbol.ARROW_RIGHT, Modifier.size(18.dp))
    }
}

internal fun questionCount(count: Int): String = when {
    count == 1 -> "1 pytanie"
    count % 10 in 2..4 && count % 100 !in 12..14 -> "$count pytania"
    else -> "$count pytań"
}
