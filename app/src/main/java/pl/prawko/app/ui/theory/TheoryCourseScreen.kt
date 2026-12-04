package pl.prawko.app.ui.theory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pl.prawko.app.data.theory.TheoryFeature
import pl.prawko.app.data.theory.TheoryOverview
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.theory.TheoryIndex
import pl.prawko.app.domain.theory.TheoryReview
import pl.prawko.app.domain.theory.TheoryTopic
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.study.StudyHeader
import pl.prawko.app.ui.theme.PrawkoPalette

@Composable
internal fun TheoryCourseDestination(
    feature: TheoryFeature,
    category: LicenseCategory,
    questions: QuestionRepository,
    datasetVersion: String?,
    startWithTopics: Boolean,
    onLesson: (String) -> Unit,
    onTopic: (String) -> Unit,
    onBack: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(if (startWithTopics) 1 else 0) }
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<TheoryIndex>?>(null, feature, retry) {
        value = null
        value = theoryLoad { feature.content.index() }
    }
    val loaded = result ?: return TheoryLoading("Kurs teorii", onBack)
    val index = loaded.getOrNull() ?: return TheoryUnavailable("Kurs teorii", "Nie udało się odczytać kursu.", onBack) { retry++ }
    val topics = index.topicsFor(category)
    val progressFlow = remember(feature, category, retry) {
        val updates: Flow<TheoryOverview?> = feature.progress.observe(category)
        updates.catch { emit(null) }
    }
    val progress by progressFlow.collectAsStateWithLifecycle(TheoryOverview(emptyMap(), emptyMap()))
    val overview = progress ?: return TheoryUnavailable("Kurs teorii", "Nie udało się odczytać postępu kursu.", onBack) { retry++ }
    val ready = topics.flatMap(TheoryTopic::lessons).filter { it.review == TheoryReview.VERIFIED }
    val completed = ready.count { (overview.completed[it.id] ?: 0) >= it.revision }
    val resume = ready.filter { (overview.completed[it.id] ?: 0) < it.revision }
        .mapNotNull { lesson -> overview.progress[lesson.id]?.takeIf { it.revision == lesson.revision }?.let { lesson to it } }
        .maxByOrNull { it.second.updatedAt }?.first
    val topicCounts = if (tab == 1) topicQuestionCounts(feature, questions, datasetVersion, topics, category, retry) else null

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxWidth().testTag("theory-course"),
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item("header") {
                StudyHeader("Kurs teorii", onBack)
                Surface(Modifier.fillMaxWidth().padding(top = 12.dp), color = PrawkoPalette.Hero, contentColor = Color.White,
                    shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Kategoria ${category.name}", color = PrawkoPalette.Mint, style = MaterialTheme.typography.labelLarge)
                        Text("Ukończone lekcje · $completed z ${ready.size}", style = MaterialTheme.typography.titleLarge)
                        ProgressTrack(completed.toFloat() / ready.size.coerceAtLeast(1), "$completed z ${ready.size} działających lekcji",
                            color = PrawkoPalette.Mint, track = PrawkoPalette.HeroRaised)
                    }
                }
            }
            item("tabs") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Lekcje") })
                    FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Nauka działami") })
                }
            }
            if (tab == 0) {
                if (resume != null) item("resume") {
                    ActionTile("Kontynuuj lekcję", PrawkoSymbol.REPLAY, { onLesson(resume.id) }, Modifier.fillMaxWidth(), resume.title, accent = true)
                }
                items(topics, key = TheoryTopic::id) { topic -> TheoryTopicLessons(topic, overview, onLesson) }
            } else {
                if (topicCounts == null) item("loading") { Text("Wczytuję pytania przypisane do działów…") }
                else if (topicCounts.isFailure) item("failed") {
                    ContentCard {
                        Text("Nie udało się odczytać przypisań pytań.")
                        androidx.compose.material3.TextButton(onClick = { retry++ }) { Text("Spróbuj ponownie") }
                    }
                } else {
                    val counts = topicCounts.getOrThrow()
                    if (datasetVersion == null) item("missing") { Text("Do ćwiczeń potrzebny jest katalog pytań kategorii ${category.name}.") }
                    items(topics, key = TheoryTopic::id) { topic ->
                        val count = counts[topic.id] ?: 0
                        if (count > 0) ActionTile(topic.title, PrawkoSymbol.LAYERS, { onTopic(topic.id) }, Modifier.fillMaxWidth(),
                            "Pytania ze sprawdzonym przypisaniem · $count")
                        else ContentCard {
                            Text(topic.title, style = MaterialTheme.typography.titleMedium)
                            Text("Przypisania czekają na weryfikację", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TheoryTopicLessons(topic: TheoryTopic, overview: TheoryOverview, onLesson: (String) -> Unit) {
    val ready = topic.lessons.count { it.review == TheoryReview.VERIFIED }
    val finished = topic.lessons.count { it.review == TheoryReview.VERIFIED && (overview.completed[it.id] ?: 0) >= it.revision }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(topic.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (ready > 0) {
            Text("Ukończono $finished z $ready", style = MaterialTheme.typography.bodySmall)
            ProgressTrack(finished.toFloat() / ready, "Postęp działu ${topic.title}. $finished z $ready")
        }
        topic.lessons.forEach { lesson ->
            if (lesson.review == TheoryReview.REVIEW_REQUIRED) ContentCard {
                Text(lesson.title, style = MaterialTheme.typography.titleMedium)
                Text("Wymaga weryfikacji", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val revision = overview.completed[lesson.id] ?: 0
                val label = when {
                    revision >= lesson.revision -> "Ukończona"
                    revision > 0 -> "Ukończono poprzednią wersję"
                    overview.progress[lesson.id]?.revision == lesson.revision -> "W trakcie"
                    else -> "Lekcja ze sprawdzianem"
                }
                ActionTile(lesson.title, if (revision >= lesson.revision) PrawkoSymbol.CHECK else PrawkoSymbol.BOOK,
                    { onLesson(lesson.id) }, Modifier.fillMaxWidth(), label)
            }
        }
    }
}

@Composable
private fun topicQuestionCounts(
    feature: TheoryFeature,
    repository: QuestionRepository,
    version: String?,
    topics: List<TheoryTopic>,
    category: LicenseCategory,
    retry: Int,
): Result<Map<String, Int>>? {
    val counts by produceState<Result<Map<String, Int>>?>(null, feature, repository, version, category, retry) {
        value = null
        value = theoryLoad {
            val available = version?.let { repository.observeQuestions(it).first() }.orEmpty()
            val materials = feature.content.questions()
            withContext(Dispatchers.Default) { topics.associate { it.id to materials.questionIds(it, category, available).size } }
        }
    }
    return counts
}
