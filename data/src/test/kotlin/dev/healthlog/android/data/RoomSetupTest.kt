package dev.healthlog.android.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Room, its compiler and the Kotlin version fit together. Goes when the first real table arrives. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomSetupTest {
    @Entity
    data class Entry(@PrimaryKey val key: String, val value: String)

    @Dao
    interface Entries {
        @Insert
        suspend fun insert(entry: Entry)

        @Query("SELECT * FROM Entry")
        suspend fun all(): List<Entry>
    }

    @Database(entities = [Entry::class], version = 1, exportSchema = false)
    abstract class Storage : RoomDatabase() {
        abstract fun entries(): Entries
    }

    @Test
    fun `writes and reads`() = runTest {
        val storage = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Storage::class.java).build()
        storage.entries().insert(Entry("a", "1"))
        assertEquals(listOf(Entry("a", "1")), storage.entries().all())
        storage.close()
    }
}
