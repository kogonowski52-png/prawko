package pl.prawko.app.ui.exam

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.MediaRepository
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.exam.ExamRepository
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamTrialQuota
import pl.prawko.app.domain.exam.FreeWordExamLimit
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.ScreenTitle
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@Composable
internal fun ExamScreen(
    questionRepository: QuestionRepository,
    examRepository: ExamRepository,
    mediaRepository: MediaRepository,
    isDemo: Boolean,
    onBack: () -> Unit,
    onResult: (String) -> Unit,
    modifier: Modifier = Modifier,
    category: LicenseCategory = LicenseCategory.B,
    preferredMode: ExamMode = ExamMode.WORD,
    onModeSelected: (ExamMode) -> Unit = {},
    requestedMode: ExamMode? = null,
    onModeRequestHandled: () -> Unit = {},
    onRunningChanged: (Boolean) -> Unit = {},
    allowQuick: Boolean = true,
    quota: ExamTrialQuota? = null,
    onPremium: (() -> Unit)? = null,
) {
    val application = LocalContext.current.applicationContext
    val factory = remember(questionRepository, examRepository, mediaRepository, category, application) {
        viewModelFactory {
            initializer {
                ExamViewModel(
                    questionRepository,
                    examRepository,
                    mediaRepository,
                    category,
                    AndroidExamTimeSource(application),
                    createSavedStateHandle(),
                )
            }
        }
    }
    val viewModel: ExamViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(preferredMode) }
    val runningChanged by rememberUpdatedState(onRunningChanged)
    SideEffect { runningChanged(state is ExamScreenState.Running) }
    DisposableEffect(Unit) { onDispose { runningChanged(false) } }
    LaunchedEffect(requestedMode) {
        if (requestedMode != null) {
            mode = requestedMode
            onModeSelected(requestedMode)
            onModeRequestHandled()
        }
    }
    val selectedMode = if (allowQuick) mode else ExamMode.WORD
    val completed = state as? ExamScreenState.Result
    LaunchedEffect(completed?.sessionId) {
        completed?.let { onResult(it.sessionId) }
    }

    ExamContent(
        state = state,
        mediaRepository = mediaRepository,
        category = category,
        isDemo = isDemo,
        onBack = onBack,
        onRetry = viewModel::refresh,
        onStart = { viewModel.start(selectedMode) },
        onChoose = viewModel::choose,
        onSubmit = viewModel::submit,
        onAbandon = viewModel::abandon,
        onMediaUnavailable = viewModel::mediaUnavailable,
        onMediaReady = viewModel::mediaReady,
        modifier = modifier,
        mode = selectedMode,
        onPremium = onPremium,
        quota = quota,
        onModeSelected = {
            mode = it
            onModeSelected(it)
        },
    )
}

@Composable
internal fun ExamContent(
    state: ExamScreenState,
    mediaRepository: MediaRepository,
    category: LicenseCategory,
    isDemo: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onStart: () -> Unit,
    onChoose: (String, AnswerChoice) -> Unit,
    onSubmit: (String) -> Unit,
    onAbandon: () -> Unit,
    onMediaUnavailable: (String) -> Unit,
    modifier: Modifier = Modifier,
    mode: ExamMode = ExamMode.WORD,
    onModeSelected: (ExamMode) -> Unit = {},
    onMediaReady: (String) -> Unit = {},
    quota: ExamTrialQuota? = null,
    onPremium: (() -> Unit)? = null,
) {
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val running = state as? ExamScreenState.Running
    BackHandler(enabled = running != null) { confirmLeave = true }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        when (state) {
            is ExamScreenState.Running -> RunningExam(
                state = state,
                mediaRepository = mediaRepository,
                onLeave = { confirmLeave = true },
                onChoose = onChoose,
                onSubmit = onSubmit,
                onMediaUnavailable = onMediaUnavailable,
                onMediaReady = onMediaReady,
            )
            else -> ExamOverview(
                state = state,
                category = category,
                isDemo = isDemo,
                onBack = onBack,
                onRetry = onRetry,
                onStart = onStart,
                mode = mode,
                onModeSelected = onModeSelected,
                quota = quota,
                onPremium = onPremium,
            )
        }
    }

    if (confirmLeave && running != null) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Opuścić egzamin?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (running.session.mode == ExamMode.WORD && running.session.waitingForMediaSinceMs == null) {
                            "Czas rozpoczętego pytania płynie także po wyjściu. Próbę możesz wznowić z ekranu egzaminu."
                        } else {
                            "Twoje odpowiedzi są zapisane. Próbę możesz wznowić z ekranu egzaminu."
                        },
                    )
                    TextButton(
                        onClick = {
                            confirmLeave = false
                            onAbandon()
                        },
                    ) {
                        Text("Przerwij próbę", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        onBack()
                    },
                ) { Text("Opuść ekran") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text("Kontynuuj") }
            },
        )
    }
}

@Composable
private fun ExamOverview(
    state: ExamScreenState,
    category: LicenseCategory,
    isDemo: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onStart: () -> Unit,
    mode: ExamMode,
    onModeSelected: (ExamMode) -> Unit,
    quota: ExamTrialQuota? = null,
    onPremium: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .widthIn(max = 900.dp)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ExamToolbar(onBack)
            ScreenTitle(if (isDemo) "Egzamin DEMO" else "Egzamin próbny", Modifier.weight(1f), "Kategoria ${category.name}")
        }
        when (state) {
            ExamScreenState.Loading -> ExamNotice("Przygotowywanie egzaminu") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text("Sprawdzamy dostępność pytań i mediów.")
                }
            }
            ExamScreenState.MissingCatalog -> ExamNotice("Brak bazy pytań") {
                Text("Aby rozpocząć egzamin, potrzebujesz aktywnego katalogu pytań dla tej kategorii.")
                TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.Start)) { Text("Sprawdź ponownie") }
            }
            ExamScreenState.Failed -> ExamNotice("Nie udało się otworzyć egzaminu") {
                Text("Spróbuj ponownie. Zatwierdzone odpowiedzi są zapisywane w trakcie próby.")
                TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.Start)) { Text("Spróbuj ponownie") }
            }
            is ExamScreenState.Intro -> ExamPlan(state, mode, onModeSelected, onRetry, onStart, quota, onPremium)
            is ExamScreenState.Result -> ExamNotice("Wynik zapisany") {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            is ExamScreenState.Running -> Unit
        }
    }
}

@Composable
private fun ExamPlan(
    state: ExamScreenState.Intro,
    mode: ExamMode,
    onModeSelected: (ExamMode) -> Unit,
    onRetry: () -> Unit,
    onStart: () -> Unit,
    quota: ExamTrialQuota?,
    onPremium: (() -> Unit)?,
) {
    val trial = onPremium != null
    Surface(
        color = PrawkoPalette.Hero,
        contentColor = Color.White,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LabelPill("Zasady egzaminu", PrawkoPalette.HeroRaised, PrawkoPalette.Mint)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExamMetric(ExamRules.QUESTION_COUNT.toString(), "pytania", Modifier.weight(1f))
                ExamMetric("${ExamRules.PASS_SCORE}/${ExamRules.MAX_SCORE}", "próg punktów", Modifier.weight(1.25f))
            }
        }
    }
    if (trial) {
        ExamNotice(when (quota?.remaining) {
            null -> "Wczytywanie darmowych prób"
            0 -> "Wykorzystano darmowe egzaminy"
            else -> "Darmowe próby · ${quota.remaining} z $FreeWordExamLimit"
        }) {
            Text("WORD · 25 minut. W podstawowych 20 s na zapoznanie się i 15 s na odpowiedź. W specjalistycznych 50 s.")
            when {
                quota == null || quota.remaining == 0 -> Unit
                !quota.canReserve -> Text("Wznów otwarte próby w ich kategoriach. Po zapisaniu pierwszej odpowiedzi próba zostanie zaliczona do limitu.")
                else -> Text("Limit jest wspólny dla wszystkich kategorii. Próbę wykorzystasz po zapisaniu pierwszej odpowiedzi.")
            }
        }
    }
    if (state.shortages.isEmpty() && !trial) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Wybierz tryb", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            val quick: @Composable (Modifier) -> Unit = { modifier ->
                ExamModeOption(ExamMode.QUICK, "Odpowiadaj od razu, we własnym tempie.", mode, onModeSelected, modifier)
            }
            val word: @Composable (Modifier) -> Unit = { modifier ->
                ExamModeOption(ExamMode.WORD, "25 minut. W podstawowych 20 s na zapoznanie się i 15 s na odpowiedź. W specjalistycznych 50 s.", mode, onModeSelected, modifier)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= 680.dp && LocalDensity.current.fontScale <= 1.3f) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        word(Modifier.weight(1f))
                        quick(Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        word(Modifier.fillMaxWidth())
                        quick(Modifier.fillMaxWidth())
                    }
                }
            }
        }
        Text("Po przejściu dalej odpowiedź zostaje zapisana.", style = MaterialTheme.typography.bodySmall)
    } else if (state.shortages.isNotEmpty()) {
        ExamNotice("Za mało gotowych pytań") {
            if (state.shortages.any { it.unavailableMedia > 0 }) {
                Text(
                    if (trial) "Brakuje zdjęć lub filmów. Połącz się z internetem i sprawdź ponownie."
                    else "Brakuje zdjęć lub filmów. Połącz się z internetem i sprawdź ponownie albo zapisz multimedia offline w Ustawieniach.",
                )
            } else {
                Text("Egzamin uruchomi się, gdy katalog będzie zawierał wystarczającą liczbę pytań w poniższych grupach.")
            }
            state.shortages.forEach { shortage ->
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val type = if (shortage.type == QuestionType.BASIC) "Podstawowe" else "Specjalistyczne"
                    Text("$type · ${shortage.points} pkt", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Gotowych ${shortage.available} z ${shortage.required}. Brakuje ${shortage.missing}.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (shortage.unavailableMedia > 0) {
                        Text(
                            "Z niedostępnymi mediami: ${shortage.unavailableMedia}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    val showOffer = quota?.remaining == 0 && onPremium != null
    Button(
        onClick = if (showOffer) requireNotNull(onPremium) else onStart,
        enabled = showOffer || state.shortages.isEmpty() && (!trial || quota?.canReserve == true),
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(if (showOffer) "Odblokuj pełną aplikację" else "Rozpocznij egzamin")
    }
    if (state.shortages.isNotEmpty()) {
        OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Sprawdź ponownie")
        }
    }
}

@Composable
private fun ExamModeOption(mode: ExamMode, details: String, selected: ExamMode, onSelect: (ExamMode) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val checked = mode == selected
    Surface(
        color = if (checked) colors.secondaryContainer else colors.surface,
        contentColor = if (checked) colors.onSecondaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, if (checked) colors.primary else colors.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier,
    ) {
        Row(
            Modifier.selectable(checked, role = Role.RadioButton, onClick = { onSelect(mode) }).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(if (mode == ExamMode.WORD) PrawkoSymbol.CLOCK else PrawkoSymbol.BOLT, accent = checked)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(mode.title, style = MaterialTheme.typography.titleMedium)
                Text(details, style = MaterialTheme.typography.bodySmall)
            }
            RadioButton(selected = checked, onClick = null)
        }
    }
}

internal val ExamMode.title: String
    get() = when (this) {
        ExamMode.QUICK -> "Szybki egzamin"
        ExamMode.WORD -> "Egzamin jak w WORD"
    }

@Composable
private fun ExamMetric(value: String, label: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = PrawkoPalette.Mint)
        Text(label, style = MaterialTheme.typography.bodySmall, color = PrawkoPalette.HeroMuted)
    }
}

@Composable
private fun ExamToolbar(onBack: () -> Unit) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
        IconButton(onClick = onBack) {
            PrawkoIcon(PrawkoSymbol.ARROW_LEFT, contentDescription = "Wróć")
        }
    }
}

@Composable
private fun ExamNotice(title: String, content: @Composable ColumnScope.() -> Unit) {
    ContentCard {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        content()
    }
}

@Preview(name = "Egzamin — wybór trybu", showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun ExamOverviewPreview() {
    PrawkoTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ExamOverview(ExamScreenState.Intro("DEMO", emptyList()), LicenseCategory.B, true, {}, {}, {}, ExamMode.WORD, {})
        }
    }
}
