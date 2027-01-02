package dev.healthlog.android.testing.server

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * What the HealthLog server does with a dose, in memory: one medication, its
 * slots, and every route that writes to them. Several clients of a test share
 * it, so two phones can meet. Its rules are read from the server's main at
 * a7436c91c5 (1.51), read again at 04b83f29ba, and each names the file it stands in:
 *
 * - by the slot (`slot-upsert.ts`, `named-slot.ts`, `pin-conflict.ts`): a slot
 *   somebody has taken is never written again, the answer is `alreadyTaken`;
 * - by the row (`update-intake-status`, `update-intake-event.ts`): the row
 *   takes whatever is sent, also over a dose recorded since. That is the danger
 *   the rules of `DoseSafetyTest` are about, so the double must have it;
 * - a skip looks its slot up in the plan of now and takes the nearest one of
 *   that day (`resolve-slot-instant.ts`), a dose taken in the plan of its own
 *   day (`attribute-intake.ts` with the archived plans);
 * - a delete checks the version and the key it is given, also of a row that is
 *   deleted already (`delete-intake-event.ts`), and it is not idempotent;
 * - an edit writes unchecked, unless the server has `medication.edit-precondition`
 *   and is told the version the person saw; the word `status` in it means nothing;
 * - before 1.49 (read at v1.48.5) every slot is written over, the bulk route
 *   files a dose that was taken by its time alone and never by the slot it names
 *   (`entry-attribution.ts`), and "extra" is not known (`record-intake/attribution.ts`).
 */
class DoseServer(
    val medicationId: String = "med-1",
    slots: List<Instant>,
    /** How long before its time a dose can be taken. */
    private val opens: Duration = Duration.ofHours(1),
    private val now: () -> Instant,
    private val zone: ZoneId = ZoneId.of("Europe/Berlin"),
    /** How long after its time a dose counts, as the history says it with [EARLIER_SLOTS]. */
    private val counts: Duration = Duration.ofHours(6),
    /** Slots from before the medication was entered. They have no row, and only [EARLIER_SLOTS] names them. */
    private val earlier: List<Instant> = emptyList(),
) {
    /** Every slot there ever was, of the plan of now and of the ones before it. */
    var slots: List<Instant> = slots
        private set

    /** The slots as the plan of now has them, on every day. */
    private var plan: List<Instant> = slots

    data class Row(
        val id: String,
        val scheduledFor: Instant,
        val takenAt: Instant? = null,
        val skipped: Boolean = false,
        val autoRecorded: Boolean = false,
        val takenVia: String? = null,
        val key: String? = null,
        val version: Int = 0,
        val deleted: Boolean = false,
        val snoozedUntil: Instant? = null,
        val isExtra: Boolean = false,
    ) {
        /** `holds-take.ts`: one the server recorded by itself gives way to the person. */
        val holdsTake: Boolean get() = takenAt != null && !skipped && !autoRecorded
        val holdsAnswer: Boolean get() = holdsTake || (skipped && !autoRecorded)
    }

    /** `pin-conflict.ts`: also a slot the server booked as missed by itself. Since 1.51 a dose that was taken replaces a skip. */
    private val Row.holdsPin: Boolean get() = if (replacesSkips) holdsTake else skipped || takenAt != null

    data class Reply(val status: Int, val body: String)

    /** Every row there ever was. */
    val rows = mutableListOf<Row>()
    val live: List<Row>
        @Synchronized get() = rows.filter { !it.deleted }

    /** What `GET /api/version` would list. Without them a client sees a server before 1.49, which also behaves like one. */
    var features: Set<String> = ALL
    /** False: a server before 1.51 refuses a pin on a slot that was skipped or missed. */
    var replacesSkips = false
    val isBefore149: Boolean get() = "medication.bulk-already-taken" !in features

    /** How often "later" was written, and until when. */
    val snoozes = mutableListOf<Instant?>()
    private var nextId = 1

    init {
        slots.forEach { rows += Row(newId(), it) }
    }

    private fun newId() = "row-${nextId++}"
    fun at(slot: Instant): Row? = live.firstOrNull { it.scheduledFor == slot }

    // MARK: - Somebody else

    /** Another phone, a pill box or the web takes the dose of [slot]. */
    @Synchronized
    fun takenElsewhere(slot: Instant, at: Instant, via: String = "WEB") {
        val outcome = onto(slot, Write(takenAt = at, skipped = false, key = null, via = via))
        check(outcome.status == "updated" || outcome.status == "inserted") { "the slot was taken: $outcome" }
    }

    /** The same with "Skipped", on an open dose. */
    @Synchronized
    fun skippedElsewhere(slot: Instant) {
        onto(slot, Write(takenAt = null, skipped = true, key = null, via = "WEB"))
    }

    /** "Later", on an open dose. */
    @Synchronized
    fun snoozedElsewhere(slot: Instant, until: Instant) {
        change(checkNotNull(at(slot)).id) { it.copy(snoozedUntil = until) }
    }

    /** The hourly pass books a dose nobody answered as missed. */
    @Synchronized
    fun missed(slot: Instant) = change(checkNotNull(at(slot)).id) { it.copy(takenAt = null, skipped = true, autoRecorded = true) }
    /** One more dose, on no slot. */
    @Synchronized
    fun takenBeside(at: Instant) {
        insert(at, Write(takenAt = at, skipped = false, key = null, via = "WEB"))
    }

    /** The web changes a row by its id, as its edit dialog does. */
    @Synchronized
    fun changedElsewhere(id: String, takenAt: Instant?, skipped: Boolean = false) = change(id) { it.copy(takenAt = takenAt, skipped = skipped) }

    /** The times are changed on the web. What was planned before keeps its rows. */
    @Synchronized
    fun replanned(slots: List<Instant>) {
        plan = slots
        this.slots = (this.slots + slots).distinct()
    }

    @Synchronized
    fun deletedElsewhere(id: String) = change(id) { it.copy(deleted = true) }

    /** A job moves the version on and nothing a page shows, as the hourly pass over missed doses does. */
    @Synchronized
    fun touched(id: String) = change(id) { it }

    private fun change(id: String, change: (Row) -> Row): Row {
        val index = rows.indexOfFirst { it.id == id }
        rows[index] = change(rows[index]).copy(version = rows[index].version + 1)
        return rows[index]
    }

    // MARK: - The routes

    @Synchronized
    fun answer(method: String, path: String, query: Map<String, String?>, body: String): Reply? {
        val json = if (body.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(body).jsonObject
        val base = "/api/medications/$medicationId"
        return when {
            method == "GET" && path == "/api/medications/intake" && query["scope"] == "today" ->
                data(live.filter { day(it.scheduledFor) == day(now()) }.sortedBy { it.scheduledFor }.joinToString(",", "[", "]") { today(it) })
            method == "GET" && path == "$base/intake" -> history(query)
            method == "GET" && path == "$base/dose-history" -> ledger(query)
            method == "POST" && path == "/api/medications/intake/bulk" -> bulk(json)
            method == "POST" && path == "/api/medications/intake" -> status(json)
            method == "POST" && path == "$base/intake" -> single(json)
            method == "PUT" && path.startsWith("$base/intake/") -> edit(path.substringAfterLast('/'), json)
            method == "DELETE" && path.startsWith("$base/intake/") -> delete(path.substringAfterLast('/'), query)
            else -> null
        }
    }

    private class Write(val takenAt: Instant?, val skipped: Boolean, val key: String?, val via: String)
    private data class Outcome(val status: String, val row: Row?, val slot: Instant?, val reason: String? = null)

    /** `writeCanonicalSlot`: the one row of a slot, and who may write to it. */
    private fun onto(slot: Instant, write: Write): Outcome {
        val existing = live.filter { it.scheduledFor == slot }.let { rows -> rows.firstOrNull { it.takenAt != null || it.skipped } ?: rows.firstOrNull() }
        if (existing == null) {
            // The key is unique, also among the rows that were deleted: an undone dose does not come back with a late send.
            rows.firstOrNull { write.key != null && it.key == write.key }?.let { return Outcome("duplicate", it, slot) }
            return Outcome("inserted", insert(slot, write), slot)
        }
        if (existing.holdsTake && !isBefore149) {
            val isReplay = write.key != null && write.key == existing.key && write.takenAt != null
            return Outcome(if (isReplay) "duplicate" else "alreadyTaken", existing, slot)
        }
        return Outcome("updated", change(existing.id) { it.written(write) }, slot)
    }

    private fun Row.written(write: Write) = copy(
        takenAt = write.takenAt, skipped = write.skipped, autoRecorded = false, key = write.key ?: key,
        takenVia = if (write.takenAt != null) write.via else takenVia,
        // A recorded dose quiets the snooze of its medication.
        snoozedUntil = snoozedUntil.takeIf { write.takenAt == null },
    )

    private fun insert(at: Instant, write: Write, isExtra: Boolean = false): Row = Row(newId(), at, isExtra = isExtra).written(write).also { rows += it }

    private fun day(instant: Instant) = instant.atZone(zone).toLocalDate()

    private fun slotNear(instant: Instant): Instant? = (slots + earlier).firstOrNull { Duration.between(it, instant).abs() <= Duration.ofMinutes(1) }

    /** `resolveCanonicalSlotInstant`: at most two hours away, and never more than half the way to the next dose of the day. */
    private fun nearestPlanned(named: Instant): Instant? {
        val times = plan.map { it.atZone(zone).toLocalTime().toSecondOfDay().toLong() }.distinct().sorted()
        val gaps = if (times.size > 1) times.zipWithNext { a, b -> b - a } + (times.first() + 86_400 - times.last()) else emptyList()
        val reach = Duration.ofSeconds(minOf(7_200L, gaps.minOrNull()?.div(2) ?: 7_200L).coerceAtLeast(60))
        return plan.filter { day(it) == day(named) }.minByOrNull { Duration.between(it, named).abs() }
            ?.takeIf { Duration.between(it, named).abs() <= reach }
    }

    /** `attribution.ts`, as far as a rule here needs it: from the opening of a slot to four hours after it. */
    private fun band(instant: Instant): Instant? = slots.filter { instant >= it - opens && instant <= it + Duration.ofHours(4) }
        .minByOrNull { Duration.between(it, instant).abs() }

    /** `named-slot.ts`: a named slot counts when it lies behind the dose, or when its window is open. */
    private fun bound(takenAt: Instant, named: Instant?): Instant? {
        val slot = named?.let { slotNear(it) } ?: return band(takenAt)
        return if (slot <= takenAt + Duration.ofMinutes(5) || (!isBefore149 && takenAt >= slot - opens)) slot else band(takenAt)
    }

    private fun resolve(entry: JsonObject, takenAt: Instant?, skipped: Boolean, via: String, isBulk: Boolean): Outcome {
        val key = entry.text("idempotencyKey")
        val write = Write(takenAt, skipped, key, via)
        entry.instant("forceSlotInstant")?.takeIf { !skipped }?.let { pin ->
            val slot = slotNear(pin) ?: return Outcome("skipped", null, null, reason = "force_slot_invalid")
            live.firstOrNull { it.scheduledFor == slot && it.holdsPin && it.key != key }?.let { return Outcome("skipped", it, slot, reason = "force_slot_occupied") }
            return onto(slot, write)
        }
        val named = entry.instant("scheduledFor")
        val slot = when {
            entry.flag("extraDose") && !isBefore149 -> null
            skipped -> if (named != null) nearestPlanned(named) else band(now())
            else -> bound(checkNotNull(takenAt), named.takeUnless { isBulk && isBefore149 })
        }
        if (slot != null) return onto(slot, write)
        rows.firstOrNull { key != null && it.key == key }?.let { return Outcome("duplicate", it, null) }
        // `mayConvergeOntoSuppliedSlot`: a row on exactly this moment is meant, unless it still lies ahead of the dose.
        val existing = live.firstOrNull { it.scheduledFor == named && (takenAt == null || it.scheduledFor <= takenAt + Duration.ofMinutes(5)) }
        if (existing != null) return onto(existing.scheduledFor, write)
        // `findReplayedIntake`: without a slot less than a minute apart is one dose, whatever its key and way.
        val isExtra = entry.flag("extraDose")
        live.firstOrNull { row ->
            val at = row.takenAt
            takenAt != null && at != null && at == row.scheduledFor && row.isExtra == isExtra && Duration.between(at, takenAt).abs() < Duration.ofMinutes(1)
        }?.let { return Outcome("alreadyTaken", it, null) }
        return Outcome("inserted", insert(takenAt ?: named ?: now(), write, isExtra), null)
    }

    private fun bulk(json: JsonObject): Reply {
        val entries = json.getValue("entries").jsonArray.map { it.jsonObject }.mapIndexed { index, entry ->
            val skipped = entry.flag("skipped")
            val outcome = resolve(entry, entry.instant("takenAt"), skipped, via = "APP", isBulk = true)
            val row = outcome.row
            val fields = listOfNotNull(
                "\"index\":$index", "\"status\":\"${outcome.status}\"", outcome.reason?.let { "\"reason\":\"$it\"" },
                row?.takeIf { outcome.reason == null }?.let { "\"id\":\"${it.id}\",\"syncVersion\":${it.version}" },
                // Said only since 1.49, and only about a dose that was found.
                if (row != null && !isBefore149 && (outcome.status == "alreadyTaken" || outcome.reason != null)) {
                    "\"takenAt\":${row.takenAt.json},\"takenVia\":${row.takenVia.json}"
                } else {
                    null
                },
                if (isBefore149) null else "\"slotInstant\":${outcome.slot.json}",
            )
            fields.joinToString(",", "{", "}")
        }
        return data("""{"processed":${entries.size},"entries":[${entries.joinToString(",")}]}""")
    }

    /** `POST /api/medications/{id}/intake`. */
    private fun single(json: JsonObject): Reply {
        val skipped = json.flag("skipped")
        val outcome = resolve(json, if (skipped) null else json.instant("takenAt") ?: now(), skipped, via = "APP", isBulk = false)
        if (outcome.reason != null) {
            // Since 1.49 it says which dose holds the slot.
            val holder = outcome.row?.takeIf { it.holdsTake && !isBefore149 }?.let { ""","takenAt":${it.takenAt.json},"takenVia":${it.takenVia.json}""" }.orEmpty()
            return refusal(422, "medications.intake.force_slot.${outcome.reason.removePrefix("force_slot_")}", holder)
        }
        val extra = if (isBefore149) "" else ""","alreadyTaken":${outcome.status == "alreadyTaken"},"slotInstant":${outcome.slot.json}"""
        return data(bare(checkNotNull(outcome.row)).dropLast(1) + "$extra}")
    }

    /** `POST /api/medications/intake`: by the row, over whatever it holds. */
    private fun status(json: JsonObject): Reply {
        val row = live.firstOrNull { it.id == json.text("intakeId") } ?: return refusal(404, "medications.notFound")
        return when (json.text("status")) {
            "taken" -> data(bare(change(row.id) { it.copy(takenAt = json.instant("takenAt") ?: now(), skipped = false, takenVia = "APP") }))
            "skipped" -> data(bare(change(row.id) { it.copy(takenAt = null, skipped = true) }))
            "snoozed" -> {
                val until = json.instant("snoozedUntil")
                snoozes += until
                data(bare(change(row.id) { it.copy(snoozedUntil = until ?: (now() + Duration.ofMinutes(30))) }))
            }
            else -> refusal(422, "validation")
        }
    }

    /** `PUT …/intake/{eventId}`: a correction, by the row as well. */
    private fun edit(id: String, json: JsonObject): Reply {
        val row = live.firstOrNull { it.id == id } ?: return refusal(404, "medications.notFound")
        val expected = json.text("expectedSyncVersion")?.toInt()
        if (EDIT_CHECK in features && expected != null && expected != row.version) return refusal(409, "medications.intake.changedSinceSeen")
        json.instant("scheduledFor")?.takeIf { it != row.scheduledFor }?.let { slot ->
            val takenAt = if ("takenAt" in json) json.instant("takenAt") else row.takenAt
            change(id) { it.copy(deleted = true) }
            return data(bare(checkNotNull(onto(slot, Write(takenAt, json.flag("skipped"), null, row.takenVia ?: "APP")).row)))
        }
        json.instant("forceSlotInstant")?.let { pin ->
            val slot = slotNear(pin) ?: return refusal(422, "medications.intake.force_slot.invalid")
            if (live.any { it.id != id && it.scheduledFor == slot && it.holdsPin }) return refusal(422, "medications.intake.force_slot.occupied")
            change(id) { it.copy(deleted = true) }
            return data(bare(checkNotNull(onto(slot, Write(row.takenAt, row.skipped, null, row.takenVia ?: "APP")).row)))
        }
        return data(
            bare(
                change(id) {
                    it.copy(
                        takenAt = if ("takenAt" in json) json.instant("takenAt") else it.takenAt,
                        skipped = if ("skipped" in json) json.flag("skipped") else it.skipped,
                        autoRecorded = false,
                    )
                },
            ),
        )
    }

    private fun delete(id: String, query: Map<String, String?>): Reply {
        val row = rows.firstOrNull { it.id == id } ?: return refusal(404, "medications.notFound")
        if ("medication.undo-precondition" in features) {
            val version = query["expectedSyncVersion"]
            val key = query["expectedIdempotencyKey"]
            if ((version != null && version.toInt() != row.version) || (key != null && key != row.key)) {
                return refusal(409, "medications.intake.changedSinceSeen")
            }
        }
        change(id) { it.copy(deleted = true) }
        // `project-today-intakes.ts`: the next read of today brings the open slot back.
        if (row.scheduledFor in slots && at(row.scheduledFor) == null) rows += Row(newId(), row.scheduledFor)
        return data("""{"deleted":true}""")
    }

    // MARK: - What it says

    private fun history(query: Map<String, String?>): Reply {
        val offset = query["offset"]?.toInt() ?: 0
        val limit = query["limit"]?.toInt() ?: 25
        val all = live.sortedByDescending { it.scheduledFor }
        val page = all.drop(offset).take(limit).joinToString(",") { bare(it) }
        return data("""{"events":[$page],"meta":{"total":${all.size},"limit":$limit,"offset":$offset}}""")
    }

    private fun ledger(query: Map<String, String?>): Reply {
        val from = Instant.parse(checkNotNull(query["from"]))
        val to = Instant.parse(checkNotNull(query["to"]))
        val saysMore = EARLIER_SLOTS in features && query["earlierSlots"] == "true"
        val rows = live.filter { it.scheduledFor in from..to }.joinToString(",") { row ->
            val word = when {
                row.skipped -> "skipped"
                row.takenAt != null -> if (row.scheduledFor in slots) "taken_on_time" else "ad_hoc"
                row.scheduledFor > now() -> "upcoming"
                else -> "missed"
            }
            val intake = """{"id":"${row.id}","scheduledFor":"${row.scheduledFor}","takenAt":${row.takenAt.json},"skipped":${row.skipped},"autoRecorded":${row.autoRecorded}}"""
            """{"kind":"${if (row.scheduledFor in slots) "slot" else "ad_hoc"}","at":"${row.scheduledFor}","status":"$word",${if (saysMore) missedAfter(row.scheduledFor) + "," else ""}"intake":$intake}"""
        }
        if (saysMore) {
            val before = earlier.filter { it in from..to && at(it) == null }
                .joinToString(",") { """{"at":"$it","timeOfDay":"${it.atZone(zone).toLocalTime()}",${missedAfter(it)}}""" }
            return data("""{"from":"$from","to":"$to","hasExpectedSlots":${(slots + earlier).isNotEmpty()},"rows":[$rows],"earlierSlots":[$before]}""")
        }
        return data("""{"from":"$from","to":"$to","hasExpectedSlots":${(slots + earlier).isNotEmpty()},"rows":[$rows]}""")
    }

    private fun missedAfter(slot: Instant) = "\"missedAfter\":\"${slot + counts}\""

    private fun today(row: Row): String {
        val snoozedUntil = row.snoozedUntil?.takeIf { it > now() && row.takenAt == null && !row.skipped }
        val status = if (row.skipped) "skipped" else if (row.takenAt != null) "taken" else if (snoozedUntil != null) "snoozed" else "pending"
        val slot = row.scheduledFor.takeIf { it in slots }
        val state = when {
            status == "taken" || status == "skipped" -> status
            now() < row.scheduledFor - opens -> "upcoming"
            else -> "due"
        }
        val window = if (slot == null) "" else ""","dueAt":"${slot - opens}","overdueSince":"${slot + Duration.ofHours(1)}","missedAfter":"${slot + Duration.ofHours(6)}""""
        return """{"id":"${row.id}","medicationId":"$medicationId","scheduledAt":"${row.scheduledFor}","takenAt":${row.takenAt.json},"status":"$status","snoozedUntil":${snoozedUntil.json},""" +
            """"syncVersion":${row.version},"takenVia":${row.takenVia.takeIf { row.takenAt != null }.json},"state":"$state","slotInstant":${slot.json}$window}"""
    }

    /** The bare row, as every write answers it and the history lists it. */
    private fun bare(row: Row): String =
        """{"id":"${row.id}","medicationId":"$medicationId","scheduledFor":"${row.scheduledFor}","takenAt":${row.takenAt.json},"skipped":${row.skipped},""" +
            """"autoRecorded":${row.autoRecorded},"takenVia":${row.takenVia.json},"idempotencyKey":${row.key.json},"syncVersion":${row.version}}"""

    private fun data(json: String) = Reply(200, """{"data":$json,"error":null}""")
    private fun refusal(status: Int, code: String, more: String = "") = Reply(status, """{"data":null,"error":"$code","meta":{"errorCode":"$code"$more}}""")

    companion object {
        /** Since 1.51. */
        const val EARLIER_SLOTS = "medication.dose-history-earlier-slots"
        val ALL = setOf("medication.already-taken", "medication.bulk-already-taken", "medication.undo-precondition", "medication.dose-state")

        /** Said by no server yet that lacks the check. */
        const val EDIT_CHECK = "medication.edit-precondition"

        /** The server to come. */
        val NEXT = ALL + setOf(EDIT_CHECK, "medication.status-already-taken")

        private val Any?.json: String get() = if (this == null) "null" else "\"$this\""
        private fun JsonObject.text(name: String): String? = get(name)?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull
        private fun JsonObject.instant(name: String): Instant? = text(name)?.let(Instant::parse)
        private fun JsonObject.flag(name: String): Boolean = (get(name) as? JsonPrimitive)?.booleanOrNull == true
    }
}
