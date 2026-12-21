package app.tasbih.cloud

import androidx.room.Dao
import androidx.room.Query
import app.tasbih.data.RingDayEntity
import app.tasbih.data.SequenceEntity
import app.tasbih.data.SequenceItemEntity
import app.tasbih.data.SessionEntity
import app.tasbih.data.SessionItemEntity
import app.tasbih.data.SyncChangeEntity
import app.tasbih.data.ZikrEntity
import kotlinx.coroutines.flow.Flow

/** Запросы синхронизации: очередь изменений и чтение записей для отправки. */
@Dao
interface CloudDao {
    @Query("SELECT COUNT(*) FROM sync_change")
    fun observePending(): Flow<Int>

    @Query("SELECT COUNT(*) FROM memorize_item WHERE dirty = 1")
    fun observeMemorizeDirty(): Flow<Int>

    @Query("SELECT * FROM sync_change ORDER BY changedAt LIMIT :limit")
    suspend fun pending(limit: Int): List<SyncChangeEntity>

    /** Убрать отправленное — если запись не менялась после отправки. */
    @Query("DELETE FROM sync_change WHERE tbl = :tbl AND id = :id AND changedAt <= :changedAt")
    suspend fun sent(tbl: String, id: String, changedAt: Long)

    /** Изменение пришло с сервера — отправлять его обратно не нужно. */
    @Query("DELETE FROM sync_change WHERE tbl = :tbl AND id IN (:ids)")
    suspend fun forget(tbl: String, ids: List<String>)

    // Первый вход: поставить в очередь всё, что уже есть на телефоне.
    @Query("INSERT OR REPLACE INTO sync_change SELECT 'zikrs', id, :now FROM zikr")
    suspend fun enqueueZikrs(now: Long)

    @Query("INSERT OR REPLACE INTO sync_change SELECT 'sequences', id, :now FROM zikr_sequence")
    suspend fun enqueueSequences(now: Long)

    @Query("INSERT OR REPLACE INTO sync_change SELECT 'sessions', id, :now FROM session")
    suspend fun enqueueSessions(now: Long)

    @Query("INSERT OR REPLACE INTO sync_change SELECT 'ringDays', day, :now FROM ring_day WHERE updatedAt > 0")
    suspend fun enqueueRingDays(now: Long)

    @Query("UPDATE memorize_item SET dirty = 1")
    suspend fun markAllMemorizeDirty()

    @Query("SELECT * FROM zikr")
    suspend fun zikrs(): List<ZikrEntity>

    @Query("SELECT * FROM zikr WHERE id IN (:ids)")
    suspend fun zikrs(ids: List<String>): List<ZikrEntity>

    @Query("SELECT * FROM zikr_sequence")
    suspend fun sequences(): List<SequenceEntity>

    @Query("SELECT * FROM zikr_sequence WHERE id IN (:ids)")
    suspend fun sequences(ids: List<String>): List<SequenceEntity>

    @Query("SELECT * FROM sequence_item WHERE sequenceId IN (:ids) ORDER BY sequenceId, position")
    suspend fun sequenceItems(ids: List<String>): List<SequenceItemEntity>

    @Query("SELECT * FROM sequence_item ORDER BY sequenceId, position")
    suspend fun allSequenceItems(): List<SequenceItemEntity>

    @Query("SELECT * FROM session WHERE id IN (:ids)")
    suspend fun sessions(ids: List<String>): List<SessionEntity>

    @Query("SELECT * FROM session_item WHERE sessionId IN (:ids) ORDER BY sessionId, position")
    suspend fun sessionItems(ids: List<String>): List<SessionItemEntity>

    @Query("SELECT * FROM ring_day WHERE day IN (:ids)")
    suspend fun ringDays(ids: List<String>): List<RingDayEntity>

    @Query("DELETE FROM session_item WHERE sessionId = :id")
    suspend fun deleteSessionItems(id: String)

    // Объединение одинаковых записей при первом входе.
    @Query("UPDATE sequence_item SET zikrId = :to WHERE zikrId = :from")
    suspend fun remapSequenceZikr(from: String, to: String)

    @Query("UPDATE session_item SET zikrId = :to WHERE zikrId = :from")
    suspend fun remapSessionZikr(from: String, to: String)

    @Query("UPDATE session SET sequenceId = :to WHERE sequenceId = :from")
    suspend fun remapSessionSequence(from: String, to: String)
}
