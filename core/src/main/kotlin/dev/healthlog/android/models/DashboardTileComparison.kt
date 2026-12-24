package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.encodeRawIfPresent
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Where the two means of a tile lie against its range, and the server's words for it. */
@Serializable(with = DashboardTileComparison.Serializer::class)
data class DashboardTileComparison(
    val avg7: Verdict? = null,
    val avg30: Verdict? = null,
    /** In the language of the answer, shown as it comes. */
    val line: String? = null,
) {
    enum class Band(override val rawValue: String) : RawRepresentable { good("good"), fair("fair"), low("low") }

    enum class Side(override val rawValue: String) : RawRepresentable { above("above"), below("below") }

    /** A word this app cannot read is no verdict; the other one stays. */
    @Serializable(with = Verdict.Serializer::class)
    data class Verdict(val band: Band? = null, val side: Side? = null) {
        internal object Serializer : HandWrittenCodable<Verdict>("DashboardTileComparison.Verdict") {
            override fun init(c: KeyedDecodingContainer) = Verdict(
                band = tryOrNull { c.decodeRawIfPresent<Band>("band") },
                side = tryOrNull { c.decodeRawIfPresent<Side>("side") },
            )

            override fun encode(value: Verdict, c: KeyedEncodingContainer) {
                c.encodeRawIfPresent(value.band, "band")
                c.encodeRawIfPresent(value.side, "side")
            }
        }
    }

    internal object Serializer : HandWrittenCodable<DashboardTileComparison>("DashboardTileComparison") {
        override fun init(c: KeyedDecodingContainer) = DashboardTileComparison(
            avg7 = c.tryDecode<Verdict>("avg7"),
            avg30 = c.tryDecode<Verdict>("avg30"),
            line = c.tryDecode<String>("line"),
        )

        override fun encode(value: DashboardTileComparison, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.avg7, "avg7")
            c.encodeIfPresent(value.avg30, "avg30")
            c.encodeIfPresent(value.line, "line")
        }
    }
}

// omitted: Lossy, value: `KeyedDecodingContainer.decodeLossyMap` leaves out the entries nobody can read
