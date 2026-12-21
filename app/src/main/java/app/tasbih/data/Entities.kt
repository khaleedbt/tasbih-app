package app.tasbih.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "zikr")
data class ZikrEntity(
    @PrimaryKey val id: String,
    val title: String,
    val text: String,
    val transliteration: String?,
    val defaultTarget: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "zikr_sequence")
data class SequenceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Пункт последовательности. target = null — цель берётся из зикра. */
@Entity(
    tableName = "sequence_item",
    primaryKeys = ["sequenceId", "position"],
    foreignKeys = [
        ForeignKey(SequenceEntity::class, ["id"], ["sequenceId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ZikrEntity::class, ["id"], ["zikrId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("zikrId")],
)
data class SequenceItemEntity(
    val sequenceId: String,
    val position: Int,
    val zikrId: String,
    val target: Int?,
)

enum class SessionStatus { ACTIVE, PAUSED, COMPLETED, STOPPED }

/** Вид занятия: зикр (счёт вверх) или заучивание Корана (обратный отсчёт повторений). */
enum class SessionKind { ZIKR, MEMORIZE }

/**
 * Занятие. Хранит всё для восстановления после закрытия приложения:
 * текущий пункт, прогресс пунктов (session_item) и последнее учтённое значение кольца.
 */
@Entity(tableName = "session", indices = [Index("status")])
data class SessionEntity(
    @PrimaryKey val id: String,
    val sequenceId: String?,
    val title: String,
    val status: SessionStatus,
    val currentIndex: Int,
    val startedAt: Long,
    val updatedAt: Long,
    val finishedAt: Long?,
    /** Последнее значение счётчика кольца, уже учтённое в прогрессе. */
    val ringLastCount: Long?,
    /** Для заучивания [sequenceId] — id записи заучивания. */
    @androidx.room.ColumnInfo(defaultValue = "ZIKR") val kind: SessionKind = SessionKind.ZIKR,
    /** Задание на кольце (P19): для какого пункта и с какой целью. Чтобы после перезапуска не обнулять его. */
    val ringTaskIndex: Int? = null,
    val ringTaskGoal: Int? = null,
)

/** Пункт занятия — снимок зикра на момент старта, чтобы история не менялась при правке зикра. */
@Entity(
    tableName = "session_item",
    primaryKeys = ["sessionId", "position"],
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE)],
)
data class SessionItemEntity(
    val sessionId: String,
    val position: Int,
    val zikrId: String?,
    val title: String,
    val text: String,
    val transliteration: String?,
    val target: Int,
    val counted: Int,
    val completedAt: Long?,
    /** Заучивание: сура и аят (null — отрывок целиком или зикр). Для статистики по аятам. */
    val surah: Int? = null,
    val ayah: Int? = null,
)

/**
 * Нажатия на кольце за день — все, а не только во время зикра.
 * [lastValue] — последнее учтённое значение счётчика кольца: от него считается прирост,
 * в том числе нажатия, сделанные без связи (видны по Q12 после подключения).
 */
@Entity(tableName = "ring_day")
data class RingDayEntity(
    /** Местная дата, yyyy-MM-dd. */
    @PrimaryKey val day: String,
    val taps: Int,
    /** Из них замечено после подключения — набрано, пока телефон не был на связи. */
    val offlineTaps: Int,
    val lastValue: Long,
    val updatedAt: Long,
)

/**
 * Что изменилось на телефоне и ещё не отправлено на сервер. Заполняется триггерами SQLite
 * (см. [SyncTriggers]) на любые вставки, правки и удаления — в том числе каскадные.
 * [tbl] — имя коллекции на сервере, [id] — id записи (для пунктов — id родителя).
 * Запись есть — отправляется целиком, записи нет — уходит как удаление.
 */
@Entity(tableName = "sync_change", primaryKeys = ["tbl", "id"])
data class SyncChangeEntity(
    val tbl: String,
    val id: String,
    val changedAt: Long,
)
