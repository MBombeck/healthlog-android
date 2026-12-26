package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.LifeCircumstancesFixtures
import dev.healthlog.android.util.HLClock
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One request with its body taken apart. */
class Recorded(val method: String, val path: String, val body: JsonObject)

fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull

/**
 * `LifeServerStub` of the iOS tests: a small server whose answers follow what
 * was written to it. It stands in for the usual answers of [world].
 */
class LifeServerStub(private val world: HealthRecordWorld) {
    private class Fact(val id: String, val kind: String, val value: JsonElement, val validFrom: String)

    /** One filled in questionnaire. [readable] is false for one the server cannot open any more. */
    class Entry(val id: String, val takenAt: String, val items: List<Int>, val locale: String, val externalId: String?, val readable: Boolean = true)

    private val facts = mutableListOf<Fact>()
    private val aiIncluded = mutableSetOf("SMOKING_STATUS", "ACTIVITY", "WORK", "HABITS", "GOALS")
    private var counter = 0

    /** What `GET /api/coach/about-me` names as the state of the switches. */
    var aboutMeToken: String? = "2026-11-01T08:00:00.000Z"
    var offeredLocale = "de"
    var entries = listOf<Entry>()

    /** While true an entry arrives and its answer is lost. */
    var losesAnswers = false

    /** False is a server from before the questionnaire. */
    var offersAuditC = true

    init {
        world.handler = { method, path, body -> synchronized(this) { route(method, path, if (body.isEmpty()) JsonObject(emptyMap()) else Json.parseToJsonElement(body).jsonObject) } }
    }

    val requests: List<Recorded>
        get() = world.asked.map { Recorded(it.method, it.path, if (it.body.isEmpty()) JsonObject(emptyMap()) else Json.parseToJsonElement(it.body).jsonObject) }

    fun seed(kind: String, valueJSON: String, id: String) {
        facts += Fact(id, kind, Json.parseToJsonElement(valueJSON), "2026-03-01T12:00:00.000Z")
    }

    fun override(route: String, status: Int, body: String) {
        world.overrides[route] = status to body
    }

    fun clearOverride(route: String) {
        world.overrides.remove(route)
    }

    private fun route(method: String, path: String, body: JsonObject): Pair<Int, String>? = when ("$method $path") {
        "GET /api/anamnesis/life-circumstances" -> 200 to envelope(payload())
        "GET /api/anamnesis/facts" -> 200 to envelope(legacyFacts())
        "GET /api/coach/about-me" -> 200 to envelope("""{"aboutMe":"","updatedAt":${aboutMeToken?.let { "\"$it\"" }}}""")
        "POST /api/anamnesis/facts" -> {
            val kind = body.text("kind").orEmpty()
            if (facts.any { it.kind == kind }) {
                409 to """{"data":null,"error":"exists","meta":{"errorCode":"anamnesis.fact.currentExists"}}"""
            } else {
                201 to envelope(revision(next(kind, body).also { facts += it }))
            }
        }
        "PATCH /api/anamnesis/life-circumstances/ai-sections" -> {
            for ((key, on) in body.getValue("sections").jsonObject) if (on.jsonPrimitive.boolean) aiIncluded += key else aiIncluded -= key
            200 to envelope("""{"aiSections":{},"updatedAt":"2026-11-04T09:00:00.000Z"}""")
        }
        "POST /api/anamnesis/life-circumstances/confirm" -> 200 to envelope("""{"section":"activity","lastConfirmedAt":"2026-11-04T09:00:00.000Z"}""")
        "POST $AUDIT_C" -> submit(body)
        else -> when {
            method == "DELETE" && path.startsWith("$AUDIT_C/") -> remove(path.substringAfterLast('/'))
            path.startsWith("/api/anamnesis/facts/") -> factRoute(method, path.substringAfterLast('/'), body)
            else -> null
        }
    }

    private fun factRoute(method: String, id: String, body: JsonObject): Pair<Int, String> {
        val index = facts.indexOfFirst { it.id == id }
        if (index < 0) return 404 to """{"data":null,"error":"not found","meta":{"errorCode":"http.not_found"}}"""
        if (method == "DELETE") {
            val old = facts.removeAt(index)
            return 200 to envelope("""{"id":"${old.id}","kind":"${old.kind}"}""")
        }
        facts[index] = next(facts[index].kind, body)
        return 200 to envelope(revision(facts[index]))
    }

    private fun next(kind: String, body: JsonObject): Fact {
        counter += 1
        return Fact("rev-$counter", kind, body.getValue("value"), body.text("validFrom")?.let { "${it}T12:00:00.000Z" } ?: "2026-11-04T09:00:00.000Z")
    }

    /** Refuses another wording than the one on offer and a time in the future, and knows a second try by its external id. */
    private fun submit(body: JsonObject): Pair<Int, String> {
        val known = entries.firstOrNull { it.externalId == body.text("externalId") }
        val isAhead = Instant.parse(body.text("takenAt")).isAfter(HLClock.now().plusSeconds(300))
        if (body.text("locale") != offeredLocale || isAhead) return 422 to """{"data":null,"error":"invalid","meta":{"errorCode":"anamnesis.auditC.invalid"}}"""
        val entry = known ?: Entry(
            "audit-${entries.size + 1}", body.text("takenAt").orEmpty(), body.getValue("items").jsonArray.map { it.jsonPrimitive.int }, offeredLocale, body.text("externalId"),
        ).also { entries = listOf(it) + entries }
        if (losesAnswers) return 502 to ""
        return (if (known == null) 201 else 200) to envelope("""{"result":${result(entry)}}""")
    }

    private fun remove(id: String): Pair<Int, String> {
        if (entries.none { it.id == id }) return 404 to """{"data":null,"error":"not found","meta":{"errorCode":"http.not_found"}}"""
        entries = entries.filter { it.id != id }
        return 200 to envelope("""{"id":"$id"}""")
    }

    private fun result(entry: Entry) =
        """{"id":"${entry.id}","takenAt":"${entry.takenAt}","items":${entry.items},"totalScore":${entry.items.sum()},"locale":"${entry.locale}","cutoff":{"value":4,"sex":"female","source":"S3_ALCOHOL_DE","sourceLabel":"S3-Leitlinie","sourceUrl":"https://example.org/audit"},"aboveCutoff":${entry.items.sum() >= 4},"validatedLocale":true}"""

    private fun auditC(): String {
        val latest = entries.firstOrNull { it.readable }?.let(::result)
        val history = entries.joinToString(",") { """{"id":"${it.id}","takenAt":"${it.takenAt}","totalScore":${it.items.sum()}}""" }
        val item = """{"stem":"Stem","options":[{"value":0,"label":"Never"},{"value":1,"label":"Rarely"},{"value":4,"label":"Daily"}]}"""
        return """{"latest":$latest,"history":[$history],"offerDue":${entries.isEmpty()},"instrument":{"items":[$item,$item,$item],"locale":"$offeredLocale","validatedLocale":true,"standardDrink":"One drink.","attribution":"WHO."}}"""
    }

    private fun revision(fact: Fact): String = LifeCircumstancesFixtures.fact(fact.id, fact.kind, fact.value.toString()).replace("2026-03-01T12:00:00.000Z", fact.validFrom)

    private fun payload(): String {
        val layout = mapOf(
            LifeSectionKey.tobacco to "SMOKING_STATUS", LifeSectionKey.alcohol to "ALCOHOL_PATTERN", LifeSectionKey.activity to "ACTIVITY",
            LifeSectionKey.work to "WORK", LifeSectionKey.habits to "HABITS", LifeSectionKey.goals to "GOALS",
        )
        val sections = LifeSectionKey.entries.map { key ->
            val kinds = key.kinds.map { it.rawValue }
            LifeCircumstancesFixtures.section(
                key.rawValue, layout.getValue(key), facts = facts.filter { it.kind in kinds }.map(::revision), aiIncluded = layout.getValue(key) in aiIncluded,
            )
        }
        return LifeCircumstancesFixtures.payload(sections, extra = """{"SHIFT_SCHEDULE":${"SHIFT_SCHEDULE" in aiIncluded}}""", auditC = if (offersAuditC) auditC() else null)
    }

    /** The three facts of one word, every key present. */
    private fun legacyFacts(): String {
        val current = listOf("SMOKING_STATUS", "ALCOHOL_PATTERN", "SHIFT_SCHEDULE").joinToString(",") { kind -> "\"$kind\":${facts.lastOrNull { it.kind == kind }?.let(::revision)}" }
        return """{"current":{$current},"history":[]}"""
    }

    private fun envelope(data: String) = """{"data":$data,"error":null}"""

    companion object {
        const val AUDIT_C = "/api/anamnesis/audit-c"
    }
}
