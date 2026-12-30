package ru.p10.pdd.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cases")
internal data class CaseRow(
    @PrimaryKey val id: String,
    val updatedAtMillis: Long,
    val payload: ByteArray,
)

@Entity(
    tableName = "evidence",
    foreignKeys = [ForeignKey(CaseRow::class, ["id"], ["caseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("caseId")],
)
internal data class EvidenceRow(
    @PrimaryKey val id: String,
    val caseId: String,
    val importedAtMillis: Long,
    val payload: ByteArray,
)

@Entity(
    tableName = "case_events",
    foreignKeys = [ForeignKey(CaseRow::class, ["id"], ["caseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("caseId")],
)
internal data class EventRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val caseId: String,
    val createdAtMillis: Long,
    val action: String,
)

@Dao
internal interface CaseDao {
    @Query("SELECT * FROM cases ORDER BY updatedAtMillis DESC, id")
    fun observeCases(): Flow<List<CaseRow>>

    @Query("SELECT * FROM cases WHERE id = :id")
    fun observeCase(id: String): Flow<CaseRow?>

    @Query("SELECT * FROM evidence WHERE caseId = :caseId ORDER BY importedAtMillis DESC, id")
    fun observeEvidence(caseId: String): Flow<List<EvidenceRow>>

    @Query("SELECT * FROM case_events WHERE caseId = :caseId ORDER BY id DESC")
    fun observeEvents(caseId: String): Flow<List<EventRow>>

    @Query("SELECT * FROM evidence WHERE id = :id")
    suspend fun evidence(id: String): EvidenceRow?

    @Query("SELECT id FROM cases")
    suspend fun caseIds(): List<String>

    @Query("SELECT id FROM evidence")
    suspend fun evidenceIds(): List<String>

    @Insert
    suspend fun insert(row: CaseRow)

    @Insert
    suspend fun insert(row: EvidenceRow)

    @Insert
    suspend fun insert(row: EventRow)

    @Update
    suspend fun update(row: CaseRow): Int

    @Query("DELETE FROM evidence WHERE id = :id")
    suspend fun deleteEvidence(id: String)

    @Query("DELETE FROM cases WHERE id = :id")
    suspend fun delete(id: String)
}

@Database(entities = [CaseRow::class, EvidenceRow::class, EventRow::class], version = 2)
internal abstract class CaseDatabase : RoomDatabase() {
    abstract fun cases(): CaseDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE case_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        caseId TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        action TEXT NOT NULL,
                        FOREIGN KEY(caseId) REFERENCES cases(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_case_events_caseId ON case_events(caseId)")
            }
        }
    }
}


