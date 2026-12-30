package ru.p10.pdd.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaseDatabaseMigrationTest {
    @get:Rule
    @Suppress("DEPRECATION")
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CaseDatabase::class.java.canonicalName!!,
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrationPreservesV1CasesAndEvidenceAndAddsJournal() {
        val name = "case-migration-test"
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("INSERT INTO cases VALUES ('first', 10, X'0102'), ('second', 11, X'0304')")
            db.execSQL("INSERT INTO evidence VALUES ('photo', 'first', 12, X'0506')")
        }
        helper.runMigrationsAndValidate(name, 2, true, CaseDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT payload FROM cases WHERE id = 'first'").use {
                assertTrue(it.moveToFirst())
                assertArrayEquals(byteArrayOf(1, 2), it.getBlob(0))
            }
            db.query("SELECT payload FROM evidence WHERE caseId = 'first'").use {
                assertTrue(it.moveToFirst())
                assertArrayEquals(byteArrayOf(5, 6), it.getBlob(0))
            }
            db.execSQL("INSERT INTO case_events(caseId, createdAtMillis, action) VALUES ('first', 13, 'saved')")
            db.query("SELECT action FROM case_events WHERE caseId = 'first'").use {
                assertTrue(it.moveToFirst())
                assertEquals("saved", it.getString(0))
            }
            db.execSQL("PRAGMA foreign_keys=ON")
            db.execSQL("DELETE FROM cases WHERE id = 'first'")
            db.query("SELECT id FROM cases").use {
                assertEquals(1, it.count)
                assertTrue(it.moveToFirst())
                assertEquals("second", it.getString(0))
            }
            db.query("SELECT id FROM evidence UNION ALL SELECT id FROM case_events").use {
                assertEquals(0, it.count)
            }
        }
    }
}

