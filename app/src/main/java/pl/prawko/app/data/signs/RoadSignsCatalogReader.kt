package pl.prawko.app.data.signs

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import pl.prawko.app.domain.signs.RoadSign
import pl.prawko.app.domain.signs.RoadSignsCatalog
import pl.prawko.app.domain.signs.SignCitation
import pl.prawko.app.domain.signs.SignClaim
import pl.prawko.app.domain.signs.SignExercises
import pl.prawko.app.domain.signs.SignGraphic
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.domain.signs.normalizedSignText

internal const val SignAssetRoot = "road-signs"
internal const val MaxSignGraphicBytes = 512 * 1_024
private const val MaxCatalogBytes = 4 * 1_024 * 1_024
private const val MaxSigns = 2_000
private val OfficialDomains = setOf("eli.gov.pl", "api.sejm.gov.pl", "isap.sejm.gov.pl", "dziennikustaw.gov.pl", "www.gov.pl")
private val Identifier = Regex("(?:[A-Z]{1,3}-[0-9]{1,3}[a-z]?(?:-[a-z0-9]{1,20})?|SB|ST|STK)")
private val Version = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,47}")
private val Day = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val Sha256 = Regex("[0-9a-f]{64}")

internal fun readRoadSigns(input: InputStream): RoadSignsCatalog {
    val bytes = input.use { it.readBoundedBytes(MaxCatalogBytes) }
    val root = JsonReader(bytes.inputStream().reader(Charsets.UTF_8)).use {
        it.strictness = Strictness.STRICT
        val parsed = JsonParser.parseReader(it).asJsonObject
        require(it.peek() == JsonToken.END_DOCUMENT) { "Unexpected data after signs catalog" }
        parsed
    }
    require(root["schemaVersion"].asInt == 1) { "Unsupported signs catalog schema" }
    val version = root.text("version", 48).also { require(Version.matches(it)) }
    val reviewedOn = root.text("reviewedOn", 10).also { require(Day.matches(it)) }
    val items = root.getAsJsonArray("signs")
    require(items.size() in 1..MaxSigns) { "Invalid number of road signs" }
    val signs = items.map { parseSign(it.asJsonObject) }
    val catalog = RoadSignsCatalog(version, reviewedOn, signs, root["complete"].asBoolean)
    require(catalog.byId.size == signs.size && signs.distinctBy(RoadSign::code).size == signs.size) { "Duplicate sign code" }
    if (catalog.isComplete) {
        val inventory = root.getAsJsonObject("inventory")
        inventory.text("source").also { checkUrl(it, official = true) }
        val codes = inventory.strings("codes", MaxSigns)
        require(codes.size == signs.size && codes.toSet() == signs.mapTo(hashSetOf(), RoadSign::code)) { "Missing signs from inventory" }
        val inventoryDigest = codes.joinToString("\n", postfix = "\n").toByteArray(Charsets.US_ASCII).signSha256()
        require(inventory.text("sha256", 64) == inventoryDigest) { "Incorrect sign inventory checksum" }
    }
    val labels = signs.associate { it.id to it.exercises?.answerLabel?.let(::normalizedSignText) }
    for (sign in signs) {
        val exercise = sign.exercises ?: continue
        val alternatives = exercise.distractorIds.map { id -> requireNotNull(catalog.byId[id]) { "Unknown sign for ${sign.code}" } }
        require(alternatives.none { it.id == sign.id || it.exercises == null }) { "Invalid alternatives for ${sign.code}" }
        val choices = alternatives + sign
        require(choices.distinctBy { it.graphic.sha256 }.size == choices.size) { "Ambiguous graphics for ${sign.code}" }
        val answerLabels = choices.map { requireNotNull(labels[it.id]) }
        require(answerLabels.none(String::isBlank) && answerLabels.toSet().size == choices.size) {
            "Ambiguous answers for ${sign.code}"
        }
    }
    return catalog
}

private fun parseSign(objectJson: JsonObject): RoadSign {
    val id = objectJson.text("id", 32).also { require(Identifier.matches(it)) }
    val code = objectJson.text("code", 32).also { require(Identifier.matches(it)) }
    require(objectJson.text("verification", 16) == "VERIFIED") { "Unreviewed sign $code" }
    val graphic = objectJson.getAsJsonObject("graphic")
    val digest = graphic.text("sha256", 64).also { require(Sha256.matches(it)) }
    val path = graphic.text("path", 76).also { require(it == "images/$digest.png") }
    val basis = graphic.text("basis", 32)
    require(basis in setOf("PL_ART_4_OFFICIAL_SIGN", "EXPLICIT_LICENSE")) { "Unverified rights for $code" }
    val graphicSource = graphic.text("source").also { checkUrl(it, official = basis == "PL_ART_4_OFFICIAL_SIGN") }
    val citation = objectJson.getAsJsonObject("citation")
    val exercises = objectJson.optionalObject("exercises")?.let { quiz ->
        val alternatives = quiz.strings("distractors", 12)
        require(alternatives.isEmpty() || alternatives.size >= 3) { "Insufficient distractors for $code" }
        val correct = quiz.optionalObject("trueClaim")?.claim()
        val incorrect = quiz.optionalObject("falseClaim")?.claim()
        require((correct == null) == (incorrect == null)) { "Incomplete statements for $code" }
        require(correct == null || normalizedSignText(correct.statement) != normalizedSignText(requireNotNull(incorrect).statement)) {
            "Duplicate statements for $code"
        }
        SignExercises(quiz.text("answerLabel", 240), alternatives, correct, incorrect)
    }
    return RoadSign(
        id, code, objectJson.text("name", 240), SignGroup.valueOf(objectJson.text("group", 32)),
        objectJson.text("summary", 1_200), objectJson.text("meaning", 5_000), objectJson.optionalText("conditions", 5_000),
        objectJson["relatedToCycling"].asBoolean,
        SignCitation(citation.text("publication", 140), citation.text("reference", 300), citation.text("url").also { checkUrl(it, official = true) }),
        SignGraphic(path, digest, graphicSource, basis, graphic.text("rights", 1_000), graphic.optionalText("visualDescription", 300)),
        exercises,
    )
}

private fun JsonObject.claim() = SignClaim(text("statement", 1_000), text("explanation", 1_600))

private fun JsonObject.text(name: String, max: Int = 1_000): String = requireNotNull(this[name]?.asJsonPrimitive)
    .also { require(it.isString) { "Invalid text for $name" } }.asString
    .also { require(it.isNotBlank() && it.length <= max && it.none { char -> char.isISOControl() && char != '\n' }) }

private fun JsonObject.optionalText(name: String, max: Int): String? =
    if (this[name] == null || this[name] == JsonNull.INSTANCE) null else text(name, max)

private fun JsonObject.optionalObject(name: String): JsonObject? =
    this[name]?.takeUnless { it.isJsonNull }?.asJsonObject

private fun JsonObject.strings(name: String, max: Int): List<String> = getAsJsonArray(name)
    .also { require(it.size() <= max) }.map { item ->
        require(item.asJsonPrimitive.isString)
        item.asString.also { require(Identifier.matches(it)) }
    }.also { require(it.toSet().size == it.size) }

private fun checkUrl(value: String, official: Boolean) {
    val url = URI.create(value)
    require(url.scheme == "https" && url.host != null && url.userInfo == null && (url.port == -1 || url.port == 443)) { "Invalid source URL" }
    require(!official || url.host in OfficialDomains) { "Expected an official source" }
}

internal fun InputStream.readBoundedBytes(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val size = read(buffer)
        if (size < 0) break
        require(size <= limit - output.size()) { "Asset exceeds its allowed size" }
        output.write(buffer, 0, size)
    }
    return output.toByteArray()
}

internal fun ByteArray.signSha256(): String = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }
