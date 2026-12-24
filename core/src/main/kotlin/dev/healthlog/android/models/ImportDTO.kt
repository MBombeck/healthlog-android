package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import kotlinx.serialization.Serializable

@Serializable(with = CSVImportRow.Serializer::class)
data class CSVImportRow(val line: Int, val status: String, val reason: String? = null) {
    val id: Int
        get() = line

    internal object Serializer : HandWrittenCodable<CSVImportRow>("CSVImportRow") {
        override fun init(c: KeyedDecodingContainer) = CSVImportRow(
            c.decodeIfPresent<Int>("line") ?: 0, c.decodeIfPresent<String>("status") ?: "skipped", c.decodeIfPresent<String>("reason"),
        )
    }
}

/** What a file would write, or wrote. */
@Serializable(with = CSVImportResult.Serializer::class)
data class CSVImportResult(val inserted: Int, val updated: Int, val skipped: Int, val total: Int, val dryRun: Boolean, val rows: List<CSVImportRow>) {
    val writeCount: Int
        get() = inserted + updated

    internal object Serializer : HandWrittenCodable<CSVImportResult>("CSVImportResult") {
        override fun init(c: KeyedDecodingContainer) = CSVImportResult(
            inserted = c.decodeIfPresent<Int>("inserted") ?: 0,
            updated = c.decodeIfPresent<Int>("updated") ?: 0,
            skipped = c.decodeIfPresent<Int>("skipped") ?: 0,
            total = c.decodeIfPresent<Int>("total") ?: 0,
            dryRun = c.decodeIfPresent<Boolean>("dryRun") ?: false,
            rows = c.decodeIfPresent<List<CSVImportRow>>("rows").orEmpty(),
        )
    }
}
