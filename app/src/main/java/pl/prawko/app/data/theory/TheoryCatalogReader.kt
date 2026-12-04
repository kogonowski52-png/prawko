package pl.prawko.app.data.theory

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.Reader
import java.time.LocalDate
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.theory.ReviewedQuestionMaterial
import pl.prawko.app.domain.theory.TheoryCheck
import pl.prawko.app.domain.theory.TheoryCitation
import pl.prawko.app.domain.theory.TheoryExplanation
import pl.prawko.app.domain.theory.TheoryFigure
import pl.prawko.app.domain.theory.TheoryIndex
import pl.prawko.app.domain.theory.TheoryLesson
import pl.prawko.app.domain.theory.TheoryLessonSummary
import pl.prawko.app.domain.theory.TheoryQuestionMaterials
import pl.prawko.app.domain.theory.TheoryReview
import pl.prawko.app.domain.theory.TheorySection
import pl.prawko.app.domain.theory.TheorySectionKind
import pl.prawko.app.domain.theory.TheorySource
import pl.prawko.app.domain.theory.TheoryTopic

private val Slug = Regex("[a-z][a-z0-9-]{0,59}")
private val ELI = Regex("https://eli\\.gov\\.pl/eli/DU/[0-9]{4}/[1-9][0-9]*/ogl")
private val Number = Regex("[1-9][0-9]{0,11}")
private val Digest = Regex("[0-9a-f]{64}")
private val Date = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

internal fun readTheoryIndex(input: Reader): TheoryIndex {
    val root = theoryJson(input)
    val version = root.envelope()
    val sources = root.items("sources", 80).associateUnique {
        it.slug("id") to TheorySource(it.text("title", 220), it.text("url", 160).also { uri -> require(ELI.matches(uri)) })
    }
    val topics = root.items("topics", 40).map { entry ->
        val topicsFor = entry.texts("categories", LicenseCategory.entries.size).map(LicenseCategory::valueOf).toSet()
        require(topicsFor.isNotEmpty())
        TheoryTopic(entry.slug("id"), entry.text("title", 100), entry.text("description", 240), topicsFor,
            entry.items("lessons", 40).map {
                TheoryLessonSummary(it.slug("id"), it.text("title", 100), it.text("intro", 320),
                    it.integer("revision", 1..10_000), TheoryReview.valueOf(it.text("status", 30)))
            },
        )
    }
    require(topics.isNotEmpty() && topics.map { it.id }.distinct().size == topics.size)
    val ids = topics.flatMap { it.lessons }.map { it.id }
    require(ids.size == ids.distinct().size) { "Duplicate lesson ID" }
    return TheoryIndex(version, sources, topics)
}

internal fun readTheoryLesson(input: Reader, index: TheoryIndex, summary: TheoryLessonSummary): TheoryLesson {
    val root = theoryJson(input)
    require(summary.review == TheoryReview.VERIFIED && root.slug("id") == summary.id)
    require(root.integer("revision", 1..10_000) == summary.revision)
    val sections = root.items("sections", 12).map {
        TheorySection(TheorySectionKind.valueOf(it.text("kind", 30)), it.text("title", 90), it.text("body", 650), it.figure())
    }
    require(TheorySectionKind.entries.all { kind -> sections.any { it.kind == kind } })
    val checks = root.items("quiz", 8).map {
        val options = it.texts("options", 4, 150)
        require(options.size in 2..4 && options.distinct().size == options.size)
        TheoryCheck(it.text("prompt", 220), options, it.integer("answer", options.indices),
            it.integer("section", sections.indices), it.text("feedback", 320))
    }
    require(checks.size >= 2)
    return TheoryLesson(summary, root.citation(index), sections, checks)
}

internal fun readTheoryQuestionMaterials(explanations: Reader, mappings: Reader, index: TheoryIndex): TheoryQuestionMaterials {
    val explanationRoot = theoryJson(explanations)
    val mappingRoot = theoryJson(mappings)
    require(explanationRoot.envelope() == index.version && mappingRoot.envelope() == index.version)
    val byQuestion = explanationRoot.items("entries", 10_000).associateUnique { entry ->
        val explanation = TheoryExplanation(entry.text("body", 650), entry.text("rule", 250), entry.citation(index), entry.figure())
        entry.questionId() to entry.material(explanation)
    }
    val topics = index.topics.map { it.id }.toSet()
    val byTopicQuestion = mappingRoot.items("entries", 10_000).associateUnique { entry ->
        val assigned = entry.texts("topics", 40, 60)
        require(assigned.isNotEmpty() && assigned.distinct().size == assigned.size && topics.containsAll(assigned))
        entry.citation(index)
        entry.questionId() to entry.material(assigned.toSet())
    }
    return TheoryQuestionMaterials(byQuestion, byTopicQuestion)
}

private fun theoryJson(input: Reader): JsonObject = JsonReader(input).use { reader ->
    reader.strictness = Strictness.STRICT
    val result = JsonParser.parseReader(reader).asJsonObject
    require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing data in theory catalog" }
    result
}

private fun JsonObject.envelope(): String {
    integer("schemaVersion", 1..1)
    return slug("version")
}

private fun JsonObject.citation(index: TheoryIndex): TheoryCitation {
    val citation = getAsJsonObject("citation")
    val source = requireNotNull(index.sources[citation.slug("source")]) { "Unknown legal source" }
    val provision = citation.text("provision", 120)
    require(provision.startsWith("§ ") || provision.startsWith("art. ") || provision.startsWith("Załącznik"))
    val date = citation.text("checkedOn", 10).also { require(Date.matches(it)) }
    return TheoryCitation(source, provision, LocalDate.parse(date))
}

private fun JsonObject.figure(): TheoryFigure? = getAsJsonObject("figure")?.let {
    val signId = it.text("signId", 36)
    require(signId.matches(Regex("[A-Za-z0-9-]+")))
    TheoryFigure(signId, it.text("caption", 180))
}

private fun JsonObject.questionId() = text("questionId", 12).also { require(Number.matches(it)) }
private fun JsonObject.slug(name: String) = text(name, 60).also { require(Slug.matches(it)) }
private fun <T> JsonObject.material(value: T) = ReviewedQuestionMaterial(
    text("questionDigest", 64).also { require(Digest.matches(it)) }, TheoryReview.valueOf(text("status", 30)), value,
)

private fun JsonObject.text(name: String, limit: Int): String {
    val value = getAsJsonPrimitive(name)
    require(value != null && value.isString) { "Expected text: $name" }
    return value.asString.checkedText(limit)
}

private fun String.checkedText(limit: Int): String = also {
    require(length in 1..limit && isNotBlank() && none(Char::isISOControl))
}

private fun JsonObject.integer(name: String, range: IntRange): Int {
    val value = getAsJsonPrimitive(name)
    require(value != null && value.isNumber)
    return requireNotNull(value.asString.toIntOrNull()).also { require(it in range) }
}

private fun JsonObject.array(name: String, limit: Int): JsonArray = getAsJsonArray(name).also { require(it.size() <= limit) }
private fun JsonObject.items(name: String, limit: Int): List<JsonObject> = array(name, limit).map { it.asJsonObject }
private fun JsonObject.texts(name: String, limit: Int, length: Int = 20): List<String> = array(name, limit).map {
    require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
    it.asString.checkedText(length)
}

private fun <T, K, V> List<T>.associateUnique(transform: (T) -> Pair<K, V>): Map<K, V> =
    associate(transform).also { require(it.size == size) { "Duplicate key in theory catalog" } }
