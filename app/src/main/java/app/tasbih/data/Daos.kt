package app.tasbih.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ZikrDao {
    @Query("SELECT * FROM zikr ORDER BY createdAt")
    fun observeAll(): Flow<List<ZikrEntity>>

    @Query("SELECT * FROM zikr WHERE id = :id")
    suspend fun get(id: String): ZikrEntity?

    @Query("SELECT COUNT(*) FROM zikr")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(zikr: ZikrEntity)

    @Query("DELETE FROM zikr WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SequenceDao {
    @Query("SELECT * FROM zikr_sequence ORDER BY createdAt")
    fun observeAll(): Flow<List<SequenceEntity>>

    @Query("SELECT * FROM sequence_item ORDER BY sequenceId, position")
    fun observeAllItems(): Flow<List<SequenceItemEntity>>

    @Query("SELECT * FROM zikr_sequence WHERE id = :id")
    suspend fun get(id: String): SequenceEntity?

    @Query("UPDATE zikr_sequence SET name = :to WHERE name = :from")
    suspend fun rename(from: String, to: String)

    @Query("SELECT DISTINCT sequenceId FROM sequence_item WHERE zikrId = :zikrId")
    suspend fun sequencesWithZikr(zikrId: String): List<String>

    @Query("SELECT * FROM sequence_item WHERE sequenceId = :id ORDER BY position")
    suspend fun items(id: String): List<SequenceItemEntity>

    @Upsert
    suspend fun upsert(sequence: SequenceEntity)

    @Query("DELETE FROM sequence_item WHERE sequenceId = :id")
    suspend fun deleteItems(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<SequenceItemEntity>)

    @Query("DELETE FROM zikr_sequence WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SessionDao {
    @Query("UPDATE session SET title = :to WHERE title = :from")
    suspend fun rename(from: String, to: String)

    @Query("SELECT * FROM session ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM session_item ORDER BY sessionId, position")
    fun observeAllItems(): Flow<List<SessionItemEntity>>

    @Query("SELECT * FROM session WHERE status IN ('ACTIVE', 'PAUSED') ORDER BY updatedAt DESC LIMIT 1")
    suspend fun current(): SessionEntity?

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun get(id: String): SessionEntity?

    @Query("SELECT * FROM session_item WHERE sessionId = :id ORDER BY position")
    suspend fun items(id: String): List<SessionItemEntity>

    @Upsert
    suspend fun upsert(session: SessionEntity)

    @Upsert
    suspend fun upsertItems(items: List<SessionItemEntity>)

    @Query("UPDATE session SET status = 'STOPPED', finishedAt = :now, updatedAt = :now WHERE status IN ('ACTIVE', 'PAUSED')")
    suspend fun stopAllOpen(now: Long)

    @Query("DELETE FROM session WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface RingDayDao {
    @Query("SELECT * FROM ring_day ORDER BY day DESC")
    fun observeAll(): Flow<List<RingDayEntity>>

    // updatedAt = 0 — день, восстановленный с сервера: точкой отсчёта счётчика кольца он не служит.
    @Query("SELECT * FROM ring_day WHERE updatedAt > 0 ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latest(): RingDayEntity?

    @Query("SELECT * FROM ring_day WHERE day = :day")
    suspend fun get(day: String): RingDayEntity?

    @Upsert
    suspend fun upsert(day: RingDayEntity)
}
