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
)
