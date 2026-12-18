package app.tasbih.data

import android.content.Context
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
        SessionEntity::class, SessionItemEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun zikrs(): ZikrDao
    abstract fun sequences(): SequenceDao
    abstract fun sessions(): SessionDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "tasbih.db").build()
    }
}
