package app.tasbih.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class Converters {
    @TypeConverter fun statusToString(s: SessionStatus): String = s.name
    @TypeConverter fun stringToStatus(s: String): SessionStatus =
        runCatching { SessionStatus.valueOf(s) }.getOrDefault(SessionStatus.STOPPED)
    @TypeConverter fun kindToString(k: SessionKind): String = k.name
    @TypeConverter fun stringToKind(s: String): SessionKind =
        runCatching { SessionKind.valueOf(s) }.getOrDefault(SessionKind.ZIKR)
}

@Database(
    entities = [
        ZikrEntity::class, SequenceEntity::class, SequenceItemEntity::class,
        SessionEntity::class, SessionItemEntity::class, RingDayEntity::class,
        app.tasbih.memorize.MemorizeItemEntity::class, SyncChangeEntity::class,
    ],
    version = 6,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6),
    ],
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun zikrs(): ZikrDao
    abstract fun sequences(): SequenceDao
    abstract fun sessions(): SessionDao
    abstract fun ringDays(): RingDayDao
    abstract fun memorize(): app.tasbih.memorize.MemorizeDao
    abstract fun cloud(): app.tasbih.cloud.CloudDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "tasbih.db")
                .addCallback(SyncTriggers)
                .build()
    }
}

/**
 * Триггеры, которые отмечают изменения для отправки на сервер. Создаются при каждом открытии базы
 * (IF NOT EXISTS), поэтому миграции их не касаются.
 */
object SyncTriggers : RoomDatabase.Callback() {
    private const val NOW = "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"

    /** Таблица → коллекция на сервере и столбец с id записи-владельца. */
    private val tables = listOf(
        Triple("zikr", "zikrs", "id"),
        Triple("zikr_sequence", "sequences", "id"),
        Triple("sequence_item", "sequences", "sequenceId"),
        Triple("session", "sessions", "id"),
        Triple("session_item", "sessions", "sessionId"),
        Triple("ring_day", "ringDays", "day"),
    )

    fun statements(): List<String> = tables.flatMap { (table, collection, key) ->
        listOf("INSERT" to "NEW", "UPDATE" to "NEW", "DELETE" to "OLD").map { (op, row) ->
            "CREATE TRIGGER IF NOT EXISTS sync_${table}_${op.lowercase()} AFTER $op ON $table BEGIN " +
                "INSERT OR REPLACE INTO sync_change(tbl, id, changedAt) VALUES('$collection', $row.$key, $NOW); END"
        }
    }

    override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        statements().forEach(db::execSQL)
    }
}
