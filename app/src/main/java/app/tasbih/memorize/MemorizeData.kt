package app.tasbih.memorize

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Что заучивается: свободная подпись (например «Аль-Мульк 1–5») и число повторений. */
data class MemorizeItem(
    val id: String,
    val label: String,
    val repetitions: Int,
    /** Сколько раз доведено до конца. */
    val completions: Int,
    val lastDoneAt: Long?,
    val updatedAt: Long,
)

const val DEFAULT_REPETITIONS = 25
const val MAX_REPETITIONS = 10_000

/**
 * Хранится так, чтобы позже синхронизироваться с сервером:
 * id — UUID (создаётся на телефоне, сервер его принимает), [updatedAt] — для «последний изменил — прав»,
 * удаление — метка [deletedAt], а не стирание, [dirty] — изменено после последней синхронизации.
 */
@Entity(tableName = "memorize_item", indices = [Index("dirty")])
data class MemorizeItemEntity(
    @PrimaryKey val id: String,
    val label: String,
    val repetitions: Int,
    val completions: Int,
    val lastDoneAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val dirty: Boolean,
)

@Dao
interface MemorizeDao {
    @Query("SELECT * FROM memorize_item WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeActive(): Flow<List<MemorizeItemEntity>>

    @Query("SELECT * FROM memorize_item WHERE id = :id")
    suspend fun get(id: String): MemorizeItemEntity?

    @Query("SELECT * FROM memorize_item WHERE dirty = 1")
    suspend fun dirty(): List<MemorizeItemEntity>

    @Upsert
    suspend fun upsert(item: MemorizeItemEntity)

    @Upsert
    suspend fun upsertAll(items: List<MemorizeItemEntity>)
}

fun MemorizeItemEntity.toModel() = MemorizeItem(id, label, repetitions, completions, lastDoneAt, updatedAt)
