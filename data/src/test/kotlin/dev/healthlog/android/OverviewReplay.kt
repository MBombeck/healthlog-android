package dev.healthlog.android

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals

/** Runs a flow of `tools/overview` and compares the requests and, field by field, what was made of the answers. */
abstract class OverviewReplay : ReplayTest() {
    protected val features = "daily.asks\ndaily.morning\ndaily.scores-short-labels\nsleep.night-rating\ndashboard.hero-rings"
    protected val noon: Instant = Instant.parse("2026-12-23T11:00:00Z")
    protected val berlin = Calendar(ZoneId.of("Europe/Berlin"))
    private val told = mutableListOf<Pair<String, Map<String, String>>>()

    protected fun word(error: HLError?): String = when (error) {
        null -> "-"
        is HLError.Server -> "server ${error.status} ${error.code ?: "-"}"
        else -> "other"
    }

    protected fun tellStep(name: String, value: Any?) {
        told += name to tell(value)
    }

    /** Says the value, or that it failed. */
    protected suspend fun said(name: String, body: suspend () -> Any?) {
        val value = try {
            body().let { if (it == Unit) "done" else it }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            "failed"
        }
        tellStep(name, value)
    }

    /** The requests and the answers are both reported: one of them wrong hides the other otherwise. */
    protected fun overview(name: String, run: suspend (World) -> Unit) {
        val requests = runCatching { flow(name, folder = "overview") { w, _ -> run(w) } }.exceptionOrNull()?.message.orEmpty()
        val recording = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/overview/$name.json")).readText()).jsonObject
        val ios = recording.getValue("told").jsonArray.map { it.jsonObject }.map { row ->
            row.getValue("name").jsonPrimitive.content to row.getValue("told").jsonObject.mapValues { it.value.jsonPrimitive.content }
        }
        val answers = ios.flatMapIndexed { index, (step, wanted) ->
            val (here, values) = told.getOrNull(index) ?: ("nothing" to emptyMap())
            if (here != step) listOf("$step: here $here") else differences(wanted, values).map { "$step.$it" }
        }
        assertEquals("", (listOf(requests).filter { it.isNotEmpty() } + answers).joinToString("\n"))
    }
}
