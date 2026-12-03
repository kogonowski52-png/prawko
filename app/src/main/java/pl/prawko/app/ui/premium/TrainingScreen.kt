package pl.prawko.app.ui.premium

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.study.MaxStudyQuestions
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.ReviewStatus
import pl.prawko.app.domain.study.StudyReviewRepository
import pl.prawko.app.domain.study.TrainingOptions
import pl.prawko.app.domain.study.TrainingPreset
import pl.prawko.app.domain.study.studyDay
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.learning.LearningLoading
import pl.prawko.app.ui.learning.LearningMessage
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.study.questionCount

private data class TrainingData(val progress: Map<String, ReviewProgress>, val presets: List<TrainingPreset>)

@Composable
internal fun TrainingScreen(
    questions: ProgressLoad<List<Question>>,
    reviews: StudyReviewRepository,
    onOpenSession: (String) -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
) {
    val catalog = (questions as? ProgressLoad.Ready)?.data.orEmpty()
    val version = catalog.firstOrNull()?.datasetVersion
    var reload by remember { mutableIntStateOf(0) }
    val data by produceState<ProgressLoad<TrainingData?>>(ProgressLoad.Loading, version, reviews, reload) {
        value = ProgressLoad.Loading
        if (version == null) {
            value = ProgressLoad.Ready(null)
        } else {
            try {
                combine(reviews.observeReviews(version), reviews.observeTrainingPresets(version), ::TrainingData)
                    .collect { value = ProgressLoad.Ready(it) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                value = ProgressLoad.Failed
            }
        }
    }

    var countText by rememberSaveable(version) { mutableStateOf("20") }
    var type by rememberSaveable(version) { mutableStateOf<QuestionType?>(null) }
    var points by rememberSaveable(version) { mutableStateOf<Int?>(null) }
    var status by rememberSaveable(version) { mutableStateOf<ReviewStatus?>(null) }
    var randomOrder by rememberSaveable(version) { mutableStateOf(true) }
    var name by rememberSaveable(version) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val count = countText.toIntOrNull()?.takeIf { it in 1..MaxStudyQuestions }
    val options = count?.let { TrainingOptions(it, type, points, status, randomOrder) }
    val loaded = (data as? ProgressLoad.Ready)?.data
    val matches by produceState<Int?>(null, options, loaded?.progress, catalog) {
        value = null
        if (options != null && loaded != null) {
            value = withContext(Dispatchers.Default) {
                val today = studyDay()
                catalog.count { options.matches(it, loaded.progress[it.id], today) }
            }
        }
    }
    fun write(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notice = "Nie udało się zapisać zmiany. Spróbuj ponownie."
            } finally {
                busy = false
            }
        }
    }

    PremiumPage("Trening PRO", onBack, "training-pro") { scroll ->
        when {
            questions == ProgressLoad.Failed || data == ProgressLoad.Failed -> item {
                LearningMessage("Nie udało się wczytać pytań lub konfiguracji.") { reload++; onReload() }
            }
            questions == ProgressLoad.Loading || data == ProgressLoad.Loading -> item { LearningLoading() }
            version == null || loaded == null -> item { LearningMessage("Trening będzie dostępny po wczytaniu katalogu pytań.") }
            else -> {
                item("filters") {
                    ContentCard {
                        PrawkoSectionLabel("Własny zestaw")
                        StudyCountField(countText, { countText = it }, "Liczba pytań")
                        TrainingChips(
                            "Typ pytania",
                            listOf(null to "Wszystkie", QuestionType.BASIC to "Podstawowe", QuestionType.SPECIALIST to "Specjalistyczne"),
                            type, { type = it },
                        )
                        TrainingChips(
                            "Punktacja", listOf(null to "Dowolna", 1 to "1 pkt", 2 to "2 pkt", 3 to "3 pkt"),
                            points, { points = it },
                        )
                        TrainingChips(
                            "Stan nauki",
                            listOf(
                                null to "Wszystkie", ReviewStatus.NEW to "Nowe", ReviewStatus.LEARNING to "W trakcie nauki",
                                ReviewStatus.DUE to "Do powtórki", ReviewStatus.MASTERED to "Opanowane",
                            ),
                            status, { status = it },
                        )
                        TrainingChips("Kolejność", listOf(true to "Losowo", false to "Po kolei"), randomOrder, { randomOrder = it })
                        matches?.let {
                            Text(
                                if (it == 0) "Brak pytań spełniających te warunki."
                                else "Dostępne · ${questionCount(it)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        PrawkoPrimaryButton(
                            "Rozpocznij trening",
                            onClick = {
                                if (options != null) write {
                                    val id = reviews.openTraining(catalog, options)
                                    if (id == null) notice = "Brak pytań spełniających te warunki."
                                    else onOpenSession(id)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && (matches ?: 0) > 0,
                        )
                    }
                }
                item("save") {
                    ContentCard {
                        PrawkoSectionLabel("Zapisz konfigurację")
                        OutlinedTextField(
                            value = name, onValueChange = { name = it.take(36) },
                            label = { Text("Nazwa zestawu") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            enabled = options != null && name.isNotBlank() && !busy,
                            onClick = {
                                if (options != null) write {
                                    reviews.savePreset(version, TrainingPreset(name.trim(), options))
                                    notice = "Zapisano konfigurację."
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Zapisz zestaw") }
                        notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (loaded.presets.isNotEmpty()) item("presets") { PrawkoSectionLabel("Zapisane zestawy") }
                items(loaded.presets, key = TrainingPreset::name) { preset ->
                    ContentCard {
                        Text(preset.name, style = MaterialTheme.typography.titleMedium)
                        Text("Cel · ${questionCount(preset.options.count)}", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                name = preset.name
                                countText = preset.options.count.toString()
                                type = preset.options.type
                                points = preset.options.points
                                status = preset.options.status
                                randomOrder = preset.options.randomOrder
                                scope.launch { scroll.scrollToItem(1) }
                            },
                        ) { Text("Wczytaj zestaw") }
                        TextButton(
                            enabled = !busy, onClick = { write { reviews.deletePreset(version, preset.name) } },
                        ) { Text("Usuń zestaw") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StudyCountField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter { char -> char in '0'..'9' }.take(3)) },
        label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        supportingText = { Text("Od 1 do $MaxStudyQuestions pytań") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = value.isNotEmpty() && value.toIntOrNull()?.let { it !in 1..MaxStudyQuestions } != false,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> TrainingChips(label: String, values: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        FlowRow(
            Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            values.forEach { (value, text) ->
                FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(text) })
            }
        }
    }
}
