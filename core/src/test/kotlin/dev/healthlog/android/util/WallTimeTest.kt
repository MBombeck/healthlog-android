package dev.healthlog.android.util

import dev.healthlog.android.models.ReadingTimeZone
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The table agreed with the server and the web, line by line. */
class WallTimeTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val before = ProfileTimeZoneBox.shared

    @After
    fun letGo() {
        ProfileTimeZoneBox.shared = before
        HLClock.release()
    }

    private fun read(text: String, zone: ZoneId = berlin, stored: String? = null, now: String = "2026-12-25T12:00:00Z"): String {
        val typed = LocalDateTime.parse(text)
        return WallTime.instant(typed.toLocalDate(), typed.toLocalTime(), zone, stored?.let(Instant::parse), Instant.parse(now)).toString()
    }

    @Test
    fun `an ordinary time has the offset of its zone`() = assertEquals("2026-12-25T03:00:00Z", read("2026-12-24T22:00", ZoneId.of("America/New_York")))

    @Test
    fun `an hour the spring leaves out moves on by the gap`() = assertEquals("2026-03-29T01:30:00Z", read("2026-03-29T02:30"))

    @Test
    fun `of a doubled hour a new entry is the first, and the second while that one runs`() {
        assertEquals("2026-10-25T00:30:00Z", read("2026-10-25T02:30"))
        assertEquals("2026-10-25T00:30:00Z", read("2026-10-25T02:30", now = "2026-10-25T00:45:00Z"))
        assertEquals("2026-10-25T01:30:00Z", read("2026-10-25T02:30", now = "2026-10-25T01:31:00Z"))
        assertEquals("2026-10-25T00:30:00Z", read("2026-10-25T02:30", now = "2026-10-25T02:00:00Z"))
    }

    @Test
    fun `a change of a doubled hour stays with the one it had`() {
        assertEquals("2026-10-25T01:40:00Z", read("2026-10-25T02:40", stored = "2026-10-25T01:30:00Z"))
        assertEquals("2026-10-25T00:40:00Z", read("2026-10-25T02:40", stored = "2026-10-25T00:30:00Z", now = "2026-10-25T01:31:00Z"))
        assertEquals("2026-10-25T01:30:00Z", read("2026-10-25T02:30", stored = "2026-10-25T03:00:00Z"))
    }

    @Test
    fun `half an hour goes back by the same rule`() {
        val lordHowe = ZoneId.of("Australia/Lord_Howe")
        val turn = checkNotNull(lordHowe.rules.nextTransition(Instant.parse("2026-02-01T00:00:00Z")))
        val doubled = turn.dateTimeAfter.plusMinutes(10).toString()
        assertEquals(turn.instant.minusSeconds(20 * 60).toString(), read(doubled, lordHowe))
        assertEquals(turn.instant.plusSeconds(10 * 60).toString(), read(doubled, lordHowe, now = turn.instant.plusSeconds(29 * 60).toString()))
        assertEquals(turn.instant.minusSeconds(20 * 60).toString(), read(doubled, lordHowe, now = turn.instant.plusSeconds(31 * 60).toString()))
    }

    @Test
    fun `the app asks in the zone of the profile, and in the one of the phone until there is one`() {
        val seoul = ZoneId.of("Asia/Seoul")
        HLClock.hold(Instant.parse("2026-12-24T12:00:00Z"), seoul)
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults())
        assertEquals(seoul, HLClock.zone())
        HLClock.hold(HLClock.now(), ZoneId.of("Asia/Tokyo"))
        assertEquals("the phone travelled before the account was known", "Asia/Tokyo", HLClock.zone().id)
        ProfileTimeZoneBox.shared.update(berlin)
        assertEquals(berlin, HLClock.zone())
        assertEquals("Asia/Tokyo", HLClock.deviceZone().id)
    }

    @Test
    fun `an open form keeps its zone, the next one takes the new one, and the reminders do not wait`() {
        val box = ProfileTimeZoneBox(InMemoryUserDefaults()).also { ProfileTimeZoneBox.shared = it }
        val seoul = ZoneId.of("Asia/Seoul")
        box.update(berlin)
        val form = box.hold()
        box.update(seoul)
        val picker = box.hold()
        assertEquals(berlin to seoul, HLClock.zone() to box.account)
        form()
        form()
        assertEquals("the picker in it is still there", berlin, HLClock.zone())
        picker()
        assertEquals(seoul, HLClock.zone())
        box.hold()()
        assertEquals(seoul, HLClock.zone())
    }

    @Test
    fun `a zone is called by its place, one without by its distance`() {
        val names = listOf("America/New_York", "America/Argentina/Ushuaia", "Etc/GMT+4", "Etc/GMT-5", "Etc/UTC", "UTC", "+05:30").associateWith { ReadingTimeZone.placeName(ZoneId.of(it)) }
        assertEquals(listOf("New York", "Ushuaia", "UTC-04:00", "UTC+05:00", "UTC", "UTC", "UTC+05:30"), names.values.toList())
    }

    /** Phoenix and Denver differ in summer only: a time in July needs the note in December. */
    @Test
    fun `the note stands where the clocks differ, now or then`() {
        fun note(profile: String, device: String, at: String) =
            ReadingTimeZone.needsNote(Instant.parse(at), ZoneId.of(profile), Instant.parse("2026-12-24T17:05:00Z"), ZoneId.of(device))
        assertTrue(note("America/New_York", "Europe/Berlin", "2026-12-24T17:00:00Z"))
        assertFalse(note("Europe/Amsterdam", "Europe/Berlin", "2026-07-24T17:00:00Z"))
        assertFalse(note("America/Denver", "America/Phoenix", "2026-12-24T17:00:00Z"))
        assertTrue(note("America/Denver", "America/Phoenix", "2026-07-24T17:00:00Z"))
    }
}
