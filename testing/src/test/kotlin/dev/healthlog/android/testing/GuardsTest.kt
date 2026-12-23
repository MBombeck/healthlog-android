package dev.healthlog.android.testing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.testing.guards.assertClearsEverything
import dev.healthlog.android.testing.guards.compiledClasses
import dev.healthlog.android.testing.guards.intolerantEnums
import dev.healthlog.android.testing.guards.storesWithoutLogout
import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guards have to fail when they should. The app module runs them on the real classes. */
class GuardsTest {
    interface Clearable {
        fun clear()
    }

    class CleanStore : Clearable {
        var name by mutableStateOf("")
        val ids = mutableSetOf<String>()
        override fun clear() {
            name = ""
            ids.clear()
        }
    }

    class LeakyStore : Clearable {
        var name by mutableStateOf("")
        var lastSeen: String? = null
        override fun clear() {
            name = ""
        }
    }

    class ForgottenStore

    @Test
    fun `a store that resets everything passes`() =
        assertClearsEverything(::CleanStore, { it.name = "a"; it.ids += "1" }, CleanStore::clear)

    @Test
    fun `a field left behind is named`() {
        val error = assertThrows(AssertionError::class.java) {
            assertClearsEverything(::LeakyStore, { it.name = "a"; it.lastSeen = "b" }, LeakyStore::clear)
        }
        assertEquals("After the logout LeakyStore still holds [lastSeen]", error.message)
    }

    @Test
    fun `a field the test forgot to fill is named`() {
        val error = assertThrows(AssertionError::class.java) {
            assertClearsEverything(::LeakyStore, { it.name = "a" }, LeakyStore::clear)
        }
        assertEquals("The test does not fill [lastSeen]", error.message)
    }

    @Test
    fun `a store outside the cascade is found`() {
        val classes = listOf(CleanStore::class.java, ForgottenStore::class.java)
        val clearable = Clearable::class.java
        assertEquals(
            listOf("ForgottenStore holds account data but does not implement Clearable"),
            storesWithoutLogout(classes, clearable, emptyMap()),
        )
        assertEquals(emptyList<String>(), storesWithoutLogout(classes, clearable, mapOf("ForgottenStore" to "test")))
        assertEquals(
            listOf("ForgottenStore holds account data but does not implement Clearable", "GoneStore is exempt but does not exist"),
            storesWithoutLogout(classes, clearable, mapOf("GoneStore" to "test")),
        )
    }

    @Serializable
    enum class StrictKind { slot, adHoc }

    @Serializable(with = KnownKind.Serializer::class)
    enum class KnownKind(override val rawValue: String) : RawRepresentable {
        slot("slot"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<KnownKind>(KnownKind.entries, unknownFallback = unknown)
    }

    @Serializable
    data class StrictRow(val kind: StrictKind, val optional: StrictKind? = null)

    @Serializable
    data class StrictList(val rows: List<StrictRow>)

    @Serializable
    data class TolerantRow(val kind: KnownKind, val text: String)

    @Test
    fun `an enum that throws on a new value is found, also inside a list`() {
        val path = StrictRow::class.java.name.replace('$', '.')
        val kind = StrictKind::class.java.name.replace('$', '.')
        assertEquals(listOf("$path.kind is $kind", "$path.optional is $kind"), intolerantEnums(listOf(StrictList::class.java)))
        assertEquals(emptyList<String>(), intolerantEnums(listOf(TolerantRow::class.java, KnownKind::class.java)))
    }

    /** Its description says "a text", so only reading a new value shows it. */
    @Serializable(with = OwnKind.Serializer::class)
    enum class OwnKind {
        slot,
        ;

        object Serializer : KSerializer<OwnKind> {
            override val descriptor = PrimitiveSerialDescriptor("OwnKind", PrimitiveKind.STRING)
            override fun deserialize(decoder: Decoder): OwnKind = OwnKind.valueOf(decoder.decodeString())
            override fun serialize(encoder: Encoder, value: OwnKind) = encoder.encodeString(value.name)
        }
    }

    @Test
    fun `an enum with a serializer of its own that throws is found`() {
        assertEquals(listOf("read alone is ${OwnKind::class.java.canonicalName}"), intolerantEnums(listOf(OwnKind::class.java)))
    }

    @Test
    fun `classes of other modules are visible`() {
        val names = compiledClasses("dev.healthlog.android").map { it.name }
        assertTrue("core: $names", "dev.healthlog.android.models.MedicationDoseHistoryRow" in names)
        assertTrue("designsystem: $names", "dev.healthlog.android.designsystem.HLMotion" in names)
    }
}
