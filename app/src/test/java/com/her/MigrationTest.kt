package com.her

import android.app.Application
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.her.data.db.DB_VERSION
import com.her.data.db.HerDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Builds each old version's real schema from app/schemas, runs every migration up to [DB_VERSION], and has Room check
 * the result table by table against the current entities. A migration that leaves a column, index or table out fails.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), HerDatabase::class.java)

    @Test
    fun everyOldVersionMigratesToTheCurrentSchema() {
        assertEquals("one migration per version step", DB_VERSION - 1, HerDatabase.ALL_MIGRATIONS.size)
        for (from in 1 until DB_VERSION) {
            val name = "migration_from_$from.db"
            try {
                helper.createDatabase(name, from).close()
                helper.runMigrationsAndValidate(name, DB_VERSION, true, *HerDatabase.ALL_MIGRATIONS).close()
            } catch (e: Throwable) {
                throw AssertionError("Migrating from version $from to $DB_VERSION failed: ${e.message}", e)
            }
        }
    }
}
