package dev.healthlog.android.models

import dev.healthlog.android.models.labs.LabsListLayout
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** How the list of vaccinations is laid out, `lists.vaccinations` of `GET /api/settings/module-list-layout`. The choice is the account's and counts on the web too. */
@Serializable(with = VaccinationsListLayout.Serializer::class)
data class VaccinationsListLayout(val isByVaccine: Boolean = true) {
    internal object Serializer : HandWrittenCodable<VaccinationsListLayout>("VaccinationsListLayout") {
        override fun init(c: KeyedDecodingContainer): VaccinationsListLayout {
            val list = tryOrNull { c.nestedContainer("lists").nestedContainer("vaccinations") } ?: return VaccinationsListLayout()
            return VaccinationsListLayout(tryOrNull { list.decodeIfPresent<LabsListLayout.GroupBy>("groupBy") } != LabsListLayout.GroupBy.flat)
        }

        override fun encode(value: VaccinationsListLayout, c: KeyedEncodingContainer) =
            c.encode(mapOf("vaccinations" to mapOf("groupBy" to groupBy(value.isByVaccine))), "lists")
    }

    companion object {
        internal fun groupBy(isByVaccine: Boolean): String = (if (isByVaccine) LabsListLayout.GroupBy.category else LabsListLayout.GroupBy.flat).rawValue
    }
}

/** Only what was changed goes out. */
@ConsistentCopyVisibility
@Serializable
data class VaccinationsListLayoutPut private constructor(val version: Int, val list: String, val groupBy: String) {
    constructor(isByVaccine: Boolean) : this(version = 1, list = "vaccinations", groupBy = VaccinationsListLayout.groupBy(isByVaccine))
}
