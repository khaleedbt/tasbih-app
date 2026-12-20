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
        app.tasbih.memorize.MemorizeItemEntity::class,
    ],
    version = 5,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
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

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "tasbih.db").build()
    }
}
