package pl.prawko.app.ui.navigation

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import pl.prawko.app.domain.theory.TheoryTopic
import pl.prawko.app.ui.theory.TheoryLoading
import pl.prawko.app.ui.theory.TheoryShortcut
import pl.prawko.app.ui.theory.theoryLoad
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.Question
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.study.StudyScreen
import pl.prawko.app.ui.signs.RoadSignsShortcut
import pl.prawko.app.ui.study.StudyCollection
import pl.prawko.app.ui.study.StudySpeechControlsConfig

private sealed interface StudyCatalog {
    data object Loading : StudyCatalog
    data object Failed : StudyCatalog
    data class Loaded(val questions: List<Question>) : StudyCatalog
}

@Composable
internal fun StudyDestination(
    datasetVersion: String?,
    features: PrawkoFeatures,
    onBack: () -> Unit,
    onStats: () -> Unit,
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
    topic: TheoryTopic? = null,
    speech: StudySpeechControlsConfig? = null,
) {
    if (datasetVersion == null) {
        StudyMessage(
            title = "Brak bazy pytań",
            description = if (features.catalogPreviewSettings != null) {
                "Wczytaj plik questions.json dla kategorii ${category.name} w Ustawieniach."
            } else {
                "Do rozpoczęcia nauki potrzebny jest zweryfikowany katalog kategorii ${category.name}."
            },
            onBack = onBack,
            onSigns = onSigns,
            onTheory = onTheory,
            onTheoryTopics = onTheoryTopics,
        )
        return
    }

    var retry by remember(datasetVersion) { mutableIntStateOf(0) }
    val catalog by produceState<StudyCatalog>(StudyCatalog.Loading, datasetVersion, features.questionRepository, retry, topic) {
        value = StudyCatalog.Loading
        features.questionRepository.observeQuestions(datasetVersion)
            .map { questions ->
                if (topic == null) questions else {
                    val materials = requireNotNull(features.theory).content.questions()
                    withContext(Dispatchers.Default) {
                        val ids = materials.questionIds(topic, category, questions)
                        questions.filter { it.id in ids }
                    }
                }
            }
            .catch { error ->
                Log.e("PrawkoStudy", "Nie udało się wczytać katalogu do nauki.", error)
                value = StudyCatalog.Failed
            }
            .collect { value = StudyCatalog.Loaded(it) }
    }
    when (val loaded = catalog) {
        StudyCatalog.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.semantics { stateDescription = "Wczytywanie pytań" })
        }
        StudyCatalog.Failed -> StudyMessage(
            title = "Nie udało się wczytać pytań",
            description = "Spróbuj ponownie.",
            onBack = onBack,
            onRetry = { retry++ },
            onSigns = onSigns,
            onTheory = onTheory,
            onTheoryTopics = onTheoryTopics,
        )
        is StudyCatalog.Loaded -> {
            if (loaded.questions.isEmpty()) {
                StudyMessage(
                    title = "Brak bazy pytań",
                    description = if (topic != null) "W tym katalogu brak pytań ze sprawdzonym przypisaniem do tego działu."
                        else "Wybrana wersja katalogu jest niedostępna.",
                    onBack = onBack,
                    onSigns = onSigns,
                    onTheory = onTheory,
                    onTheoryTopics = onTheoryTopics,
                )
            } else {
                StudyScreen(
                    questions = loaded.questions,
                    progressRepository = features.studyProgressRepository,
                    mediaRepository = features.mediaRepository,
                    isDemo = features.isDemo,
                    onBack = onBack,
                    onStats = onStats,
                    initialMistakeIds = initialMistakeIds,
                    requestedCollection = requestedCollection,
                    onCollectionHandled = onCollectionHandled,
                    resumeStudy = resumeStudy,
                    onPlan = onPlan,
                    onTraining = onTraining,
                    category = category,
                    theory = features.theory?.content,
                    topicTitle = topic?.title,
                    onSigns = onSigns,
                    onTheory = onTheory,
                    onTheoryTopics = onTheoryTopics,
                    speech = speech,
                )
            }
        }
    }
}

@Composable
private fun StudyMessage(
    title: String, description: String, onBack: () -> Unit, onRetry: (() -> Unit)? = null,
    onSigns: (() -> Unit)? = null, onTheory: (() -> Unit)? = null, onTheoryTopics: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Nauka", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    Text(description, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (onRetry != null) {
                PrawkoPrimaryButton("Spróbuj ponownie", onRetry, Modifier.fillMaxWidth())
            }
            if (onSigns != null) RoadSignsShortcut(onSigns)
            if (onTheory != null) TheoryShortcut(onTheory)
            if (onTheoryTopics != null) TextButton(onClick = onTheoryTopics) { Text("Nauka działami") }
            PrawkoPrimaryButton("Wróć", onBack, Modifier.fillMaxWidth(), symbol = PrawkoSymbol.ARROW_LEFT)
        }
    }
}

@Composable
internal fun TopicStudyDestination(
    datasetVersion: String?, features: PrawkoFeatures, category: LicenseCategory, id: String,
    onBack: () -> Unit, onStats: () -> Unit,
    speech: StudySpeechControlsConfig? = null,
) {
    val result by produceState<Result<TheoryTopic>?>(null, features.theory, category, id) {
        value = theoryLoad {
            requireNotNull(features.theory).content.index().topicsFor(category).single { it.id == id }
        }
    }
    val loaded = result ?: return TheoryLoading("Nauka działami", onBack)
    val topic = loaded.getOrNull() ?: return StudyMessage("Dział niedostępny", "Wybierz inny dział dla tej kategorii.", onBack)
    StudyDestination(datasetVersion, features, onBack, onStats, category = category, topic = topic, speech = speech)
}
