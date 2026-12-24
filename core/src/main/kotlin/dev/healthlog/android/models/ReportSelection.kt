package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRaw
import kotlinx.serialization.Serializable

/** What a report, an export or a link contains, as the list of what is in. The names come from the server, the app writes none itself. */
@Serializable
data class ReportSelection(val v: Int, val leaves: List<String>) {
    constructor(leaves: List<String>) : this(v = currentVersion, leaves = leaves)

    fun has(leaf: String): Boolean = leaf in leaves

    val isEmpty: Boolean
        get() = leaves.isEmpty()

    /** What the server would refuse with a 422, found before it is asked. */
    sealed interface ValidationIssue {
        data class UnsupportedVersion(val version: Int) : ValidationIssue
        data class TooManyLeaves(val count: Int, val max: Int) : ValidationIssue
        data class LeafIdLengthOutOfRange(val leaf: String) : ValidationIssue

        /** The server takes it, but whoever sent it made a mistake. */
        data class DuplicateLeaves(val leaves: List<String>) : ValidationIssue

        /** Only when somebody says what the server knows. */
        data class UnknownLeaves(val leaves: List<String>) : ValidationIssue
    }

    fun validate(against: Set<String>? = null): List<ValidationIssue> = buildList {
        if (v != currentVersion) add(ValidationIssue.UnsupportedVersion(v))
        if (leaves.size > maxLeafCount) add(ValidationIssue.TooManyLeaves(count = leaves.size, max = maxLeafCount))
        leaves.filter { it.length !in leafIdLengthRange }.forEach { add(ValidationIssue.LeafIdLengthOutOfRange(it)) }
        val duplicates = leaves.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.toList()
        // In the order in which they come back a second time.
        val inOrder = duplicates.sortedBy { twice -> leaves.withIndex().filter { it.value == twice }[1].index }
        if (inOrder.isNotEmpty()) add(ValidationIssue.DuplicateLeaves(inOrder))
        val unknown = if (against == null) emptyList() else leaves.filter { it !in against }
        if (unknown.isNotEmpty()) add(ValidationIssue.UnknownLeaves(unknown))
    }

    fun isValid(against: Set<String>? = null): Boolean = validate(against).isEmpty()

    /** Without the names the server does not know. */
    fun filtered(to: Set<String>): ReportSelection = ReportSelection(leaves = leaves.filter { it in to })

    companion object {
        const val currentVersion = 2
        const val maxLeafCount = 91
        val leafIdLengthRange = 1..64

        /** Nothing is chosen and nothing is served. Never a stand-in for "not decided yet". */
        val empty = ReportSelection(leaves = emptyList())
    }
}

enum class ReportFormat(override val rawValue: String) : RawRepresentable { pdf("pdf"), fhir("fhir"), `package`("package") }

/** The choice the account keeps, `/api/auth/me/report-selection`. */
@Serializable(with = SavedReportProfile.Serializer::class)
data class SavedReportProfile(
    val v: Int,
    val leaves: List<String>,
    val format: ReportFormat,
    /** 1 to 365. */
    val rangeDays: Int,
    val includeCharts: Boolean,
) {
    constructor(selection: ReportSelection, format: ReportFormat, rangeDays: Int, includeCharts: Boolean) :
        this(v = selection.v, leaves = selection.leaves, format = format, rangeDays = rangeDays, includeCharts = includeCharts)

    val selection: ReportSelection
        get() = ReportSelection(v = v, leaves = leaves)

    sealed interface ValidationIssue {
        data class Selection(val issue: ReportSelection.ValidationIssue) : ValidationIssue
        data class RangeDaysOutOfRange(val days: Int) : ValidationIssue
    }

    fun validate(against: Set<String>? = null): List<ValidationIssue> =
        selection.validate(against).map { ValidationIssue.Selection(it) } +
            listOfNotNull(ValidationIssue.RangeDaysOutOfRange(rangeDays).takeIf { rangeDays !in rangeDaysRange })

    internal object Serializer : HandWrittenCodable<SavedReportProfile>("SavedReportProfile") {
        override fun init(c: KeyedDecodingContainer) = SavedReportProfile(
            v = c.decode<Int>("v"),
            leaves = c.decode<List<String>>("leaves"),
            format = c.decodeRaw<ReportFormat>("format"),
            rangeDays = c.decode<Int>("rangeDays"),
            includeCharts = c.decode<Boolean>("includeCharts"),
        )

        override fun encode(value: SavedReportProfile, c: KeyedEncodingContainer) {
            c.encode(value.v, "v")
            c.encode(value.leaves, "leaves")
            c.encode(value.format.rawValue, "format")
            c.encode(value.rangeDays, "rangeDays")
            c.encode(value.includeCharts, "includeCharts")
        }
    }

    companion object {
        val rangeDaysRange = 1..365
    }
}
