package pl.prawko.app.data.theory

import android.graphics.Bitmap
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.prawko.app.data.signs.RoadSignsAssets
import pl.prawko.app.domain.theory.TheoryFigure
import pl.prawko.app.domain.theory.TheoryLessonSummary

internal class TheoryContent(private val open: (String) -> InputStream, private val roadSigns: RoadSignsAssets) {
    private val manifest by lazy { open("theory/lessons.json").bufferedReader().use(::readTheoryIndex) }
    private val questionMaterials by lazy {
        open("theory/explanations.json").bufferedReader().use { explanations ->
            open("theory/topics-questions.json").bufferedReader().use { mappings ->
                readTheoryQuestionMaterials(explanations, mappings, manifest)
            }
        }
    }

    suspend fun index() = withContext(Dispatchers.IO) { manifest }
    suspend fun questions() = withContext(Dispatchers.IO) { questionMaterials }
    suspend fun lesson(summary: TheoryLessonSummary) = withContext(Dispatchers.IO) {
        open("theory/lessons/${summary.id}.json").bufferedReader().use { readTheoryLesson(it, manifest, summary) }
    }

    suspend fun illustration(figure: TheoryFigure): Bitmap {
        val sign = requireNotNull(roadSigns.catalog()?.byId?.get(figure.signId))
        return roadSigns.bitmap(sign.graphic)
    }
}

internal data class TheoryFeature(val content: TheoryContent, val progress: TheoryProgressRepository)
