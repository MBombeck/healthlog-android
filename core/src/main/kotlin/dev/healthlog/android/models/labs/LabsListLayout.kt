package dev.healthlog.android.models.labs

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** How the list of labs is laid out. The person chooses it on the web; the app follows and never writes it. */
data class LabsListLayout(
    /** Null from an older server: then the list is grouped whenever the overview says so. */
    val groupBy: GroupBy?,
    val groupsOpen: GroupsOpen = GroupsOpen.expanded,
) {
    @Serializable(with = GroupBy.Serializer::class)
    enum class GroupBy(override val rawValue: String) : RawRepresentable {
        flat("none"),
        category("category"),
        unknown("__UNKNOWN__"),
        ;

        object Serializer : TolerantServerEnum<GroupBy>(GroupBy.entries, unknownFallback = unknown, wireVocabulary = "module list groupBy")
    }

    @Serializable(with = GroupsOpen.Serializer::class)
    enum class GroupsOpen(override val rawValue: String) : RawRepresentable {
        expanded("expanded"),

        /** Open where the category is below or above. */
        flagged("flagged"),
        collapsed("collapsed"),
        unknown("__UNKNOWN__"),
        ;

        object Serializer :
            TolerantServerEnum<GroupsOpen>(GroupsOpen.entries, unknownFallback = unknown, wireVocabulary = "module list groupsOpen")
    }

    /** The overview has the last word: a single category stays flat. */
    fun groups(overviewGrouped: Boolean): Boolean = overviewGrouped && groupBy != GroupBy.flat

    fun startsOpen(status: LabRangeStatus): Boolean = when (groupsOpen) {
        GroupsOpen.expanded, GroupsOpen.unknown -> true
        GroupsOpen.collapsed -> false
        GroupsOpen.flagged -> status == LabRangeStatus.below || status == LabRangeStatus.above
    }
}

/** `GET /api/settings/module-list-layout`, of which only `lists.labs` is read. */
@Serializable(with = ModuleListLayoutResponse.Serializer::class)
data class ModuleListLayoutResponse(val labs: LabsListLayout?) {
    internal object Serializer : HandWrittenCodable<ModuleListLayoutResponse>("ModuleListLayoutResponse") {
        override fun init(c: KeyedDecodingContainer): ModuleListLayoutResponse {
            val labs = tryOrNull { c.nestedContainer("lists").nestedContainer("labs") } ?: return ModuleListLayoutResponse(labs = null)
            return ModuleListLayoutResponse(
                LabsListLayout(
                    groupBy = tryOrNull { labs.decodeIfPresent<LabsListLayout.GroupBy>("groupBy") },
                    groupsOpen = tryOrNull { labs.decodeIfPresent<LabsListLayout.GroupsOpen>("groupsOpen") }
                        ?: LabsListLayout.GroupsOpen.expanded,
                ),
            )
        }
    }
}

// omitted: ListKeys, LabsKeys, lists: names of keys, written where they are read
