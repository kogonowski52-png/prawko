package pl.prawko.app.ui.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.prawko.app.domain.AnswerChoice
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.StudyProgressRepository
import pl.prawko.app.domain.study.ReviewSessionQuestion
import pl.prawko.app.domain.study.StudyReviewRepository
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.progress.loadProgress

internal data class ReviewWrites(val saving: Boolean = false, val answerError: Boolean = false, val favoriteError: Boolean = false)

@OptIn(ExperimentalCoroutinesApi::class)
internal class ReviewSessionViewModel(
    private val id: String,
    private val version: String,
    catalog: StateFlow<ProgressLoad<List<Question>>>,
    private val reviews: StudyReviewRepository,
    private val progress: StudyProgressRepository,
) : ViewModel() {
    private val retry = MutableStateFlow(0)
    private val subscription = SharingStarted.WhileSubscribed(5_000)
    val writes = MutableStateFlow(ReviewWrites())
    val session = retry.loadProgress { reviews.observeSession(version, id) }
        .stateIn(viewModelScope, subscription, ProgressLoad.Loading)

    val questions = catalog.map { state ->
        when (state) {
            is ProgressLoad.Ready -> ProgressLoad.Ready(state.data.associateBy(Question::id))
            ProgressLoad.Failed -> ProgressLoad.Failed
            ProgressLoad.Loading -> ProgressLoad.Loading
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, subscription, ProgressLoad.Loading)

    val favorite = session
        .map { (it as? ProgressLoad.Ready)?.data?.current?.questionId }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            if (key == null) flowOf(null)
            else reviews.observeFavorite(version, key)
                .map<Boolean, Pair<String, Boolean>?> { key to it }
                .catch { emit(null) }
        }
        .stateIn(viewModelScope, subscription, null)

    fun select(current: ReviewSessionQuestion, question: Question, choice: AnswerChoice) =
        write { reviews.select(id, current.position, question, choice) }

    fun check(current: ReviewSessionQuestion, question: Question) =
        write { reviews.check(id, current.position, question) }

    fun next(current: ReviewSessionQuestion) = write { reviews.advance(id, current.position) }

    fun toggleFavorite(question: Question) {
        val (key, saved) = favorite.value ?: return
        if (key != question.id) return
        write(favoriteChange = true) { progress.setFavorite(version, key, !saved) }
    }

    fun reload() { retry.update { it + 1 } }

    private fun write(favoriteChange: Boolean = false, action: suspend () -> Unit) {
        if (writes.value.saving) return
        writes.value = ReviewWrites(saving = true)
        viewModelScope.launch {
            try {
                action()
                writes.value = ReviewWrites()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                writes.value = ReviewWrites(answerError = !favoriteChange, favoriteError = favoriteChange)
            }
        }
    }
}
