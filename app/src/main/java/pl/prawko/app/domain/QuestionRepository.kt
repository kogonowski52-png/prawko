package pl.prawko.app.domain

import kotlinx.coroutines.flow.Flow

enum class QuestionAvailability {
    UNAVAILABLE,
    AVAILABLE,
}

interface QuestionRepository {
    /** The active verified category-specific version, available as the exam's dataset identifier. */
    val activeDatasetVersion: Flow<String?>

    /** Reports whether the active dataset contains verified official questions. */
    val availability: Flow<QuestionAvailability>

    fun observeQuestions(datasetVersion: String): Flow<List<Question>>
}
