package pl.prawko.app.ui.signs

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import pl.prawko.app.domain.signs.RoadSign
import pl.prawko.app.domain.signs.RoadSignsCatalog
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.domain.signs.SignQuiz
import pl.prawko.app.domain.signs.SignQuizMode
import pl.prawko.app.domain.signs.SignQuizQuestion
import pl.prawko.app.domain.signs.SignQuizSummary
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.progress.formatAttemptDate
import kotlin.math.roundToInt

private val PresetLengths = listOf(10 to "Szybki", 20 to "Standardowy", 40 to "Duży")

@Composable
internal fun SignQuizSetup(
    groups: List<SignGroup>,
    available: (SignQuizMode, SignGroup?) -> Int,
    busy: Boolean,
    onBack: () -> Unit,
    onStart: (SignQuizMode, SignGroup?, Int) -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(SignQuizMode.MEANING) }
    var group by rememberSaveable { mutableStateOf<SignGroup?>(null) }
    var length by rememberSaveable { mutableIntStateOf(10) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var customText by rememberSaveable { mutableStateOf("10") }
    val selectedGroup = group.takeIf { custom }
    val limit = available(mode, selectedGroup)
    val count = if (custom) customText.toIntOrNull() else length
    val valid = count != null && count in 1..limit
    SignsLayout("Quiz o znakach", onBack) {
        item("modes") {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrawkoSectionLabel("Wybierz tryb")
                SignQuizMode.entries.forEach { option ->
                    ActionTile(
                        title = option.title,
                        icon = if (option == SignQuizMode.REVIEW) PrawkoSymbol.REPLAY else PrawkoSymbol.TARGET,
                        onClick = { mode = option }, modifier = Modifier.fillMaxWidth(),
                        detail = option.description, selected = mode == option,
                    )
                }
            }
        }
        item("length") {
            ContentCard {
                PrawkoSectionLabel("Liczba pytań")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((preset, title) in PresetLengths) {
                        FilterChip(!custom && preset == length, onClick = { custom = false; length = preset }, label = { Text("$title · $preset") }, enabled = preset <= limit || preset == length && !custom)
                    }
                    FilterChip(custom, onClick = { custom = true }, label = { Text("Własny zestaw") })
                }
                if (custom) {
                    SignGroupMenu(groups, group) { group = it }
                    OutlinedTextField(
                        customText, { customText = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Liczba pytań") }, isError = customText.isNotEmpty() && !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                Text(if (limit == 0) "W tym trybie nie ma jeszcze zadań dla wybranej grupy." else "Dostępne zadania: $limit", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item("start") {
            PrawkoPrimaryButton("Rozpocznij quiz", { if (count != null) onStart(mode, selectedGroup, count) }, Modifier.fillMaxWidth(), enabled = valid && !busy)
        }
    }
}

@Composable
private fun SignGroupMenu(groups: List<SignGroup>, selected: SignGroup?, choose: (SignGroup?) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(selected?.title ?: "Wszystkie grupy") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Wszystkie grupy") }, onClick = { expanded = false; choose(null) })
            groups.forEach { group -> DropdownMenuItem(text = { Text(group.title) }, onClick = { expanded = false; choose(group) }) }
        }
    }
}

private sealed interface QuizGraphics {
    data object Loading : QuizGraphics
    data object Ready : QuizGraphics
    data object Missing : QuizGraphics
}

@Composable
internal fun SignQuizRun(
    source: RoadSignsCatalog,
    session: SignQuiz,
    loadGraphic: LoadSignGraphic,
    busy: Boolean,
    onBack: () -> Unit,
    onSelect: (Int) -> Unit,
    onCheck: () -> Unit,
    onAdvance: () -> Unit,
    onDiscard: () -> Unit,
) {
    val item = session.current ?: return
    val ids = if (item.mode == SignQuizMode.IMAGE) item.options else listOf(item.signId)
    var images by remember(session.id, session.position, source.version) { mutableStateOf<QuizGraphics>(QuizGraphics.Loading) }
    LaunchedEffect(session.id, session.position, source.version) {
        images = try {
            require(session.version == source.version)
            for (id in ids) loadGraphic(source.byId.getValue(id).graphic)
            QuizGraphics.Ready
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            QuizGraphics.Missing
        }
    }
    var confirmDiscard by rememberSaveable(session.id) { mutableStateOf(false) }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Zakończyć bieżący quiz?") },
            text = { Text("Odpowiedzi już sprawdzone nadal będą uwzględniane w powtórkach. Możesz też wrócić i wznowić quiz później.") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onDiscard() }) { Text("Zakończ quiz") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Kontynuuj") } },
        )
    }
    SignsLayout(if (session.mode == SignQuizMode.REVIEW) "Powtórka znaków" else "Quiz o znakach", onBack) {
        val total = session.questions.size
        item("position") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pytanie ${session.position + 1} z $total", style = MaterialTheme.typography.labelLarge)
                ProgressTrack((session.position + (if (item.checked) 1 else 0)).toFloat() / total, "Pytanie ${session.position + 1} z $total")
            }
        }
        when (images) {
            QuizGraphics.Loading -> item("loading") { SignsLoading("Wczytywanie grafiki quizu") }
            QuizGraphics.Missing -> item("missing") {
                SignsMessage("Pytanie chwilowo niedostępne", "Nie można wyświetlić sprawdzonych grafik tego quizu. Wróć do katalogu albo rozpocznij nowy zestaw.")
            }
            QuizGraphics.Ready -> {
                item("prompt") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (item.mode != SignQuizMode.IMAGE) {
                            val sign = source.byId.getValue(item.signId)
                            SignArtwork(
                                sign.graphic, loadGraphic, if (item.checked) "${sign.code}: ${sign.name}" else sign.graphic.visualDescription ?: "Grafika znaku do rozpoznania",
                                Modifier.fillMaxWidth().height(170.dp), 16,
                            )
                        }
                        PrawkoSectionLabel(item.prompt)
                    }
                }
                item("answers") {
                    val cells = item.options.indices.toList()
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (item.mode == SignQuizMode.IMAGE) {
                            for (row in cells.chunked(2)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    for (index in row) {
                                        QuizOption(item, index, source.byId[item.options[index]], loadGraphic, !busy, Modifier.weight(1f)) { onSelect(index) }
                                    }
                                }
                            }
                        } else {
                            for (index in cells) QuizOption(item, index, null, loadGraphic, !busy, Modifier.fillMaxWidth()) { onSelect(index) }
                        }
                    }
                }
                if (item.checked) item("explain") {
                    ContentCard {
                        val correct = if (item.mode != SignQuizMode.IMAGE) item.options[item.correctIndex] else source.byId.getValue(item.signId).name
                        PrawkoSectionLabel(if (item.isCorrect) "Dobra odpowiedź" else "Poprawna odpowiedź: $correct")
                        Text(item.explanation, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item("action") {
                    PrawkoPrimaryButton(
                        when {
                            !item.checked -> "Sprawdź odpowiedź"
                            session.position + 1 == total -> "Pokaż wynik"
                            else -> "Następne pytanie"
                        },
                        if (item.checked) onAdvance else onCheck, Modifier.fillMaxWidth(), enabled = item.selection != null && !busy,
                    )
                }
            }
        }
        item("discard") {
            TextButton(onClick = { confirmDiscard = true }, enabled = !busy) { Text("Zakończ quiz") }
        }
    }
}

@Composable
private fun QuizOption(
    question: SignQuizQuestion, index: Int, sign: RoadSign?, loadGraphic: LoadSignGraphic,
    enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val chosen = question.selection == index
    val correct = question.checked && question.correctIndex == index
    val mistake = question.checked && chosen && !correct
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        when {
            correct -> colors.secondaryContainer
            mistake -> colors.errorContainer
            chosen -> colors.primaryContainer
            else -> colors.surface
        }, tween(160), label = "Wybór odpowiedzi",
    )
    Surface(
        modifier, shape = MaterialTheme.shapes.large, color = background,
        border = BorderStroke(1.dp, if (chosen || correct) colors.primary else colors.outlineVariant),
    ) {
        val letter = "Opcja ${'A' + index}"
        Column(
            Modifier.selectable(chosen, enabled = !question.checked && enabled, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 60.dp).padding(10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            if (sign != null) SignArtwork(
                sign.graphic, loadGraphic,
                if (question.checked) "${sign.code}: ${sign.name}" else sign.graphic.visualDescription,
                Modifier.fillMaxWidth().height(104.dp), 8,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (sign != null) letter else question.options[index],
                    Modifier.weight(1f).semantics {
                        if (correct || mistake) stateDescription = if (correct) "Poprawna odpowiedź" else "Błędna odpowiedź"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (correct || mistake) PrawkoIcon(if (correct) PrawkoSymbol.CHECK else PrawkoSymbol.CLOSE, Modifier.size(19.dp))
            }
        }
    }
}

@Composable
internal fun SignQuizResult(
    quiz: SignQuiz, catalog: RoadSignsCatalog?, loadGraphic: LoadSignGraphic, canRepeat: Boolean, hasActiveQuiz: Boolean,
    onBack: () -> Unit, onNew: () -> Unit, onRepeat: () -> Unit, onSign: (RoadSign) -> Unit,
) {
    val total = quiz.questions.size
    val correct = quiz.correct
    val mistakes = quiz.mistakes
    val rate = if (total == 0) 0f else correct.toFloat() / total
    var target by rememberSaveable(quiz.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(rate) { target = rate }
    val animation by animateFloatAsState(target, tween(490), label = "Wynik quizu")
    SignsLayout("Wynik quizu", onBack) {
        item("score") {
            ContentCard {
                IconTile(PrawkoSymbol.TROPHY, accent = true)
                Text("${(rate * 100).roundToInt()}%", style = MaterialTheme.typography.displaySmall)
                Text("Poprawne odpowiedzi: $correct z $total", style = MaterialTheme.typography.titleMedium)
                Text("Błędy: ${mistakes.size}", style = MaterialTheme.typography.bodyMedium)
                ProgressTrack(animation, "Skuteczność ${(rate * 100).roundToInt()} procent", animated = false)
            }
        }
        item("actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRepeat) PrawkoPrimaryButton("Powtórz błędy", onRepeat, Modifier.fillMaxWidth(), PrawkoSymbol.REPLAY)
                if (catalog != null) OutlinedButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { Text(if (hasActiveQuiz) "Wznów quiz" else "Nowy quiz") }
            }
        }
        if (mistakes.isNotEmpty()) item("mistakes") { PrawkoSectionLabel("Znaki do powtórki") }
        items(mistakes, key = { it }) { id ->
            val sign = catalog?.byId?.get(id)
            if (sign != null) SignRow(sign, false, loadGraphic) { onSign(sign) }
            else ContentCard { Text(id, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
internal fun SignQuizHistory(history: List<SignQuizSummary>, onBack: () -> Unit, onOpen: (String) -> Unit) {
    SignsLayout("Historia quizów", onBack) {
        if (history.isEmpty()) item("empty") { SignsMessage("Brak ukończonych quizów", "Po ukończeniu pierwszego quizu znajdziesz tutaj wynik i znaki do powtórki.") }
        items(history, key = { it.id }) { quiz ->
            Surface(onClick = { onOpen(quiz.id) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(PrawkoSymbol.CLOCK)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(quiz.mode.title, style = MaterialTheme.typography.titleMedium)
                        Text("${quiz.correct}/${quiz.questionCount} poprawnych · ${formatAttemptDate(quiz.completedAt)}", style = MaterialTheme.typography.bodyMedium)
                    }
                    PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(17.dp))
                }
            }
        }
    }
}
