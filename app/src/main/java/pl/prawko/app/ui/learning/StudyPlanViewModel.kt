package pl.prawko.app.ui.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionRepository
import pl.prawko.app.domain.study.ExamReadiness
import pl.prawko.app.domain.study.ReviewInsights
import pl.prawko.app.domain.study.ReviewProgress
import pl.prawko.app.domain.study.ReviewPlanOptions
import pl.prawko.app.domain.study.StudyPlan
import pl.prawko.app.domain.study.StudyReviewRepository
import pl.prawko.app.domain.study.examReadiness
import pl.prawko.app.domain.study.makeStudyPlan
import pl.prawko.app.domain.study.reviewInsights
import pl.prawko.app.domain.study.studyDay
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.progress.ProgressViewModel
import pl.prawko.app.ui.progress.loadProgress
import pl.prawko.app.ui.study.studyPool

private data class CurrentReviews(
    val day: Long,
    val questions: List<Question>,
    val progress: Map<String, ReviewProgress>,
    val insights: ReviewInsights,
)

@OptIn(ExperimentalCoroutinesApi::class)
internal class StudyPlanViewModel(
    datasetVersion: String?,
    questions: QuestionRepository,
    private val reviews: StudyReviewRepository,
    private val progress: ProgressViewModel,
    initialGoal: ReviewPlanOptions,
) : ViewModel() {
    private val retry = MutableStateFlow(0)
    private val goal = MutableStateFlow(initialGoal)
    private val subscription = SharingStarted.WhileSubscribed(5_000)
    private val day = flow {
        while (true) {
            emit(studyDay())
            delay(10_000)
        }
    }.distinctUntilChanged().stateIn(viewModelScope, subscription, studyDay())

    val catalog: StateFlow<ProgressLoad<List<Question>>> = retry.loadProgress {
        if (datasetVersion == null) flowOf(emptyList())
        else combineCatalog(questions, datasetVersion)
    }.stateIn(viewModelScope, subscription, ProgressLoad.Loading)

    private val currentReviews = retry.loadProgress {
        if (datasetVersion == null) flowOf<CurrentReviews?>(null)
        else combine(catalog, reviews.observeReviews(datasetVersion), day) { source, progress, date ->
            when (source) {
                ProgressLoad.Failed -> error("Study catalog is unavailable")
                ProgressLoad.Loading -> null
                is ProgressLoad.Ready -> source.data.takeIf { it.isNotEmpty() }?.let {
                    CurrentReviews(date, it, progress, reviewInsights(it, progress, date))
                }
            }
        }.flowOn(Dispatchers.Default)
    }.stateIn(viewModelScope, subscription, ProgressLoad.Loading)

    private val records = retry.loadProgress {
        if (datasetVersion == null) flowOf(null) else day.flatMapLatest { reviews.observePlan(datasetVersion, it) }
    }

    val plan: StateFlow<ProgressLoad<StudyPlan?>> = combine(currentReviews, records, goal, catalog) { current, plan, target, questions ->
        when {
            current == ProgressLoad.Failed || plan == ProgressLoad.Failed || questions == ProgressLoad.Failed -> ProgressLoad.Failed
            current !is ProgressLoad.Ready || plan !is ProgressLoad.Ready || questions == ProgressLoad.Loading -> ProgressLoad.Loading
            current.data == null || plan.data == null -> ProgressLoad.Ready(null)
            current.data.day != plan.data.today -> ProgressLoad.Loading
            else -> ProgressLoad.Ready(makeStudyPlan(current.data.questions, current.data.progress, plan.data, current.data.insights, target))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, subscription, ProgressLoad.Loading)

    val readiness: StateFlow<ProgressLoad<ExamReadiness?>> = combine(currentReviews, progress.history, catalog) { current, history, questions ->
        when {
            current == ProgressLoad.Failed || history == ProgressLoad.Failed || questions == ProgressLoad.Failed -> ProgressLoad.Failed
            current !is ProgressLoad.Ready || history !is ProgressLoad.Ready || questions == ProgressLoad.Loading -> ProgressLoad.Loading
            else -> ProgressLoad.Ready(current.data?.let { examReadiness(it.insights, history.data) })
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, subscription, ProgressLoad.Loading)

    fun setGoal(value: ReviewPlanOptions) { goal.value = value }

    fun reload() {
        retry.update { it + 1 }
        progress.reloadHistory()
    }

    suspend fun openToday(target: ReviewPlanOptions): String? =
        reviews.openToday((catalog.value as? ProgressLoad.Ready)?.data.orEmpty(), target)
}

private fun combineCatalog(repository: QuestionRepository, version: String) =
    repository.observeQuestions(version).map { studyPool(it, null) }.flowOn(Dispatchers.Default)
