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
}

@Database(
    entities = [
        ZikrEntity::class, SequenceEntity::class, SequenceItemEntity::class,
        SessionEntity::class, SessionItemEntity::class, RingDayEntity::class,
    ],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun zikrs(): ZikrDao
    abstract fun sequences(): SequenceDao
    abstract fun sessions(): SessionDao
    abstract fun ringDays(): RingDayDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "tasbih.db").build()
    }
}
