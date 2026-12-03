package pl.prawko.app.ui.signs

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.prawko.app.data.signs.RoadSignsRepository
import pl.prawko.app.domain.signs.RoadSignsCatalog
import pl.prawko.app.domain.signs.SignGraphic
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.domain.signs.SignQuiz
import pl.prawko.app.domain.signs.SignQuizGenerator
import pl.prawko.app.domain.signs.SignQuizMode
import pl.prawko.app.domain.signs.signsToReview
import pl.prawko.app.domain.study.studyDay

internal class RoadSignsFeature(
    val repository: RoadSignsRepository,
    val loadCatalog: suspend () -> RoadSignsCatalog?,
    val loadGraphic: suspend (SignGraphic) -> Bitmap,
)

internal sealed interface SignCatalogState {
    data object Loading : SignCatalogState
    data object Missing : SignCatalogState
    data object Invalid : SignCatalogState
    data class Ready(val catalog: RoadSignsCatalog) : SignCatalogState
}

internal class RoadSignsViewModel(private val feature: RoadSignsFeature) : ViewModel() {
    private val repository = feature.repository
    private val catalogState = MutableStateFlow<SignCatalogState>(SignCatalogState.Loading)
    val catalog = catalogState.asStateFlow()
    val progress = repository.progress.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    // Outer null represents a starting observation; Ready(null) means a new quiz can start.
    val active: StateFlow<ActiveSignQuiz?> = repository.activeQuiz.map(::ActiveSignQuiz)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val history = repository.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val loadGraphic = feature.loadGraphic
    private val writing = MutableStateFlow(false)
    val busy = writing.asStateFlow()
    private val errorState = MutableStateFlow<String?>(null)
    val error = errorState.asStateFlow()
    private val currentDay = MutableStateFlow(studyDay())
    val today = currentDay.asStateFlow()

    init { load() }

    fun load() = viewModelScope.launch {
        catalogState.value = SignCatalogState.Loading
        catalogState.value = try {
            feature.loadCatalog()?.let(SignCatalogState::Ready) ?: SignCatalogState.Missing
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Log.w("ZdajkoSigns", "Road sign catalog could not be validated", failure)
            SignCatalogState.Invalid
        }
    }

    fun refreshDay() { currentDay.value = studyDay() }

    fun acknowledgeError() { errorState.value = null }

    fun quiz(id: String) = repository.observeQuiz(id)

    fun viewed(id: String) = viewModelScope.launch {
        if (readyCatalog()?.byId?.containsKey(id) == true) {
            try {
                repository.viewed(id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                report(failure)
            }
        }
    }

    fun favorite(id: String) = write { if (readyCatalog()?.byId?.containsKey(id) == true) repository.toggleFavorite(id) }

    fun start(
        mode: SignQuizMode,
        group: SignGroup?,
        count: Int,
        onOpen: () -> Unit,
        reviewedIds: Set<String>? = null,
        mistakesOnly: Boolean = true,
    ) = write {
        val source = readyCatalog() ?: return@write
        val pool = when {
            reviewedIds != null -> source.signs.filter { it.id in reviewedIds }
            mode == SignQuizMode.REVIEW -> source.signsToReview(progress.value, studyDay(), mistakesOnly)
            else -> source.signs
        }.filter { group == null || it.group == group }
        val builder = SignQuizGenerator(source)
        val available = builder.eligible(mode, pool).size
        if (count !in 1..available) {
            errorState.value = "W tym zestawie dostępnych jest $available zadań. Zmień liczbę pytań."
        } else if (repository.start(source.version, mode, group, builder.generate(mode, pool, count))) {
            onOpen()
        } else {
            errorState.value = "Masz już rozpoczęty quiz. Wznów go z ekranu znaków drogowych."
        }
    }

    fun select(session: SignQuiz, index: Int) = write { repository.select(session.id, session.position, index) }

    fun check(session: SignQuiz) = write { repository.check(session.id, session.position) }

    fun advance(session: SignQuiz, onFinish: (String) -> Unit) = write {
        if (repository.advance(session.id, session.position)) onFinish(session.id)
    }

    fun discard(session: SignQuiz, onDiscarded: () -> Unit) = write {
        repository.discard(session.id)
        onDiscarded()
    }

    private fun readyCatalog() = (catalogState.value as? SignCatalogState.Ready)?.catalog

    private fun write(block: suspend () -> Unit) {
        if (writing.value) return
        writing.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                report(failure)
            } finally {
                writing.value = false
            }
        }
    }

    private fun report(failure: Exception) {
        Log.w("ZdajkoSigns", "Road sign activity could not be recorded", failure)
        errorState.value = "Nie udało się zapisać zmiany. Spróbuj ponownie."
    }
}

internal data class ActiveSignQuiz(val quiz: SignQuiz?)
