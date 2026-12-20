package app.tasbih.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

data class Zikr(
    val id: String,
    val title: String,
    val text: String,
    val transliteration: String?,
    val defaultTarget: Int,
) {
    /** Как зикр называть в списках: транскрипция, а если её нет — сам текст. */
    val label get() = zikrLabel(text, transliteration)
}

fun zikrLabel(text: String, transliteration: String?) =
    transliteration?.takeIf { it.isNotBlank() } ?: text

data class SequenceStep(val zikr: Zikr, val targetOverride: Int?) {
    val target get() = targetOverride ?: zikr.defaultTarget
}

data class ZikrSequence(val id: String, val name: String, val steps: List<SequenceStep>) {
    val total get() = steps.sumOf { it.target }
}

data class SessionItem(
    val position: Int,
    val zikrId: String?,
    val title: String,
    val text: String,
    val transliteration: String?,
    val target: Int,
    val counted: Int,
    val completedAt: Long?,
    val surah: Int? = null,
    val ayah: Int? = null,
) {
    val label get() = zikrLabel(text, transliteration)
}

data class Session(
    val id: String,
    val sequenceId: String?,
    val title: String,
    val status: SessionStatus,
    val currentIndex: Int,
    val startedAt: Long,
    val updatedAt: Long,
    val finishedAt: Long?,
    val ringLastCount: Long?,
    val items: List<SessionItem>,
    val kind: SessionKind = SessionKind.ZIKR,
    val ringTaskIndex: Int? = null,
    val ringTaskGoal: Int? = null,
) {
    val current get() = items.getOrNull(currentIndex)
    val next get() = items.getOrNull(currentIndex + 1)
    val totalTarget get() = items.sumOf { it.target }
    val totalCounted get() = items.sumOf { it.counted }
    val isOpen get() = status == SessionStatus.ACTIVE || status == SessionStatus.PAUSED
}

const val DEFAULT_TARGET = 100
const val MAX_TARGET = 100_000
private const val SEED_SEQUENCE = "Утреннее поминание"
private const val LEGACY_SEED_SEQUENCE = "Утренний вирд"

class ZikrRepository(private val db: AppDatabase) {
    private val zikrDao = db.zikrs()
    private val sequenceDao = db.sequences()
    private val sessionDao = db.sessions()

    val zikrs: Flow<List<Zikr>> = zikrDao.observeAll().map { z -> z.map { it.toModel() } }

    val sequences: Flow<List<ZikrSequence>> = combine(
        sequenceDao.observeAll(), sequenceDao.observeAllItems(), zikrDao.observeAll(),
    ) { seqs, items, zikrs ->
        val byId = zikrs.associateBy { it.id }
        val itemsBySeq = items.groupBy { it.sequenceId }
        seqs.map { s ->
            ZikrSequence(
                s.id, s.name,
                itemsBySeq[s.id].orEmpty().sortedBy { it.position }.mapNotNull { i ->
                    byId[i.zikrId]?.let { SequenceStep(it.toModel(), i.target) }
                },
            )
        }
    }

    val sessions: Flow<List<Session>> = combine(sessionDao.observeAll(), sessionDao.observeAllItems()) { s, items ->
        val bySession = items.groupBy { it.sessionId }
        s.map { it.toModel(bySession[it.id].orEmpty()) }
    }

    // ------------------------------------------------------------------ зикры

    suspend fun saveZikr(id: String?, text: String, transliteration: String?, target: Int): String {
        val now = System.currentTimeMillis()
        val existing = id?.let { zikrDao.get(it) }
        val entity = ZikrEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            // Отдельного названия нет: в столбец title пишется подпись для списков.
            title = zikrLabel(text.trim(), transliteration?.trim()),
            text = text.trim(),
            transliteration = transliteration?.trim()?.ifEmpty { null },
            defaultTarget = target.coerceIn(1, MAX_TARGET),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        zikrDao.upsert(entity)
        return entity.id
    }

    suspend fun zikr(id: String): Zikr? = zikrDao.get(id)?.toModel()

    /** Удаляет зикр; из последовательностей он тоже исчезает. История занятий сохраняется. */
    suspend fun deleteZikr(id: String) = db.withTransaction {
        val affected = sequenceDao.sequencesWithZikr(id)
        zikrDao.delete(id) // пункты с этим зикром удаляются каскадно
        for (seqId in affected) {
            val rest = sequenceDao.items(seqId)
            sequenceDao.deleteItems(seqId)
            sequenceDao.insertItems(rest.mapIndexed { i, item -> item.copy(position = i) })
        }
    }

    // ------------------------------------------------------------------ последовательности

    suspend fun sequence(id: String): ZikrSequence? {
        val s = sequenceDao.get(id) ?: return null
        val steps = sequenceDao.items(id).mapNotNull { i -> zikrDao.get(i.zikrId)?.let { SequenceStep(it.toModel(), i.target) } }
        return ZikrSequence(s.id, s.name, steps)
    }

    suspend fun saveSequence(id: String?, name: String, steps: List<Pair<String, Int?>>): String = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = id?.let { sequenceDao.get(it) }
        val entity = SequenceEntity(existing?.id ?: UUID.randomUUID().toString(), name.trim(), existing?.createdAt ?: now, now)
        sequenceDao.upsert(entity)
        sequenceDao.deleteItems(entity.id)
        sequenceDao.insertItems(
            steps.mapIndexed { i, (zikrId, target) ->
                SequenceItemEntity(entity.id, i, zikrId, target?.coerceIn(1, MAX_TARGET))
            },
        )
        entity.id
    }

    suspend fun deleteSequence(id: String) = sequenceDao.delete(id)

    // ------------------------------------------------------------------ занятия

    suspend fun currentSession(): Session? = sessionDao.current()?.let { it.toModel(sessionDao.items(it.id)) }

    suspend fun session(id: String): Session? = sessionDao.get(id)?.let { it.toModel(sessionDao.items(it.id)) }

    /** Начинает занятие. Открытое занятие, если есть, останавливается и остаётся в истории. */
    suspend fun startSession(title: String, sequenceId: String?, steps: List<SequenceStep>, ringCount: Long?): Session =
        startSession(title, sequenceId, SessionKind.ZIKR, ringCount) { id ->
            steps.mapIndexed { i, s ->
                SessionItemEntity(id, i, s.zikr.id, s.zikr.label, s.zikr.text, s.zikr.transliteration, s.target, 0, null)
            }
        }

    /**
     * Заучивание: [memorizeId] хранится в sequenceId. Пункты — каждый аят отдельно ([perAyah])
     * или один пункт на весь отрывок; у пункта — сура и аят для статистики.
     */
    suspend fun startMemorizeSession(
        memorizeId: String, label: String, repetitions: Int, ringCount: Long?,
        surah: Int? = null, from: Int? = null, to: Int? = null, perAyah: Boolean = false,
    ): Session =
        startSession(label, memorizeId, SessionKind.MEMORIZE, ringCount) { id ->
            val name = surah?.let { app.tasbih.memorize.Quran.surah(it)?.name }
            if (surah != null && from != null && to != null && perAyah && name != null) {
                (from..to).mapIndexed { i, a ->
                    SessionItemEntity(id, i, null, "$name, аят $a", "$name, аят $a", "$surah:$a", repetitions, 0, null, surah, a)
                }
            } else {
                val ref = if (surah != null && from != null && to != null) (if (from == to) "$surah:$from" else "$surah:$from–$to") else null
                listOf(SessionItemEntity(id, 0, null, label, label, ref, repetitions, 0, null, surah, if (from == to) from else null))
            }
        }

    private suspend fun startSession(
        title: String, sequenceId: String?, kind: SessionKind, ringCount: Long?,
        buildItems: (String) -> List<SessionItemEntity>,
    ): Session =
        db.withTransaction {
            val now = System.currentTimeMillis()
            sessionDao.stopAllOpen(now)
            val id = UUID.randomUUID().toString()
            val session = SessionEntity(id, sequenceId, title, SessionStatus.ACTIVE, 0, now, now, null, ringCount, kind)
            val items = buildItems(id)
            sessionDao.upsert(session)
            sessionDao.upsertItems(items)
            session.toModel(items)
        }

    /** Сохраняет занятие целиком одной транзакцией: прогресс, переход и статус вместе. */
    suspend fun saveSession(s: Session) = db.withTransaction {
        sessionDao.upsert(s.toEntity())
        sessionDao.upsertItems(s.items.map { it.toEntity(s.id) })
    }

    suspend fun deleteSession(id: String) = sessionDao.delete(id)

    // ------------------------------------------------------------------ начальные данные

    /** При первом запуске — несколько распространённых зикров и последовательность из них. */
    suspend fun seedIfEmpty() {
        if (zikrDao.count() > 0) {
            renameLegacy()
            return
        }
        val ids = listOf(
            "سُبْحَانَ ٱللَّٰهِ" to "Subhānallāh",
            "ٱلْحَمْدُ لِلَّٰهِ" to "Al-ḥamdu lillāh",
            "ٱللَّٰهُ أَكْبَرُ" to "Allāhu akbar",
            "لَا إِلَٰهَ إِلَّا ٱللَّٰهُ" to "Lā ilāha illallāh",
            "أَسْتَغْفِرُ ٱللَّٰهَ" to "Astaghfirullāh",
        ).map { (text, tr) -> saveZikr(null, text, tr, DEFAULT_TARGET) }
        saveSequence(null, SEED_SEQUENCE, ids.take(4).map { it to null })
    }

    /** Ранние сборки называли стартовую последовательность «Утренний вирд». */
    private suspend fun renameLegacy() {
        sequenceDao.rename(LEGACY_SEED_SEQUENCE, SEED_SEQUENCE)
        sessionDao.rename(LEGACY_SEED_SEQUENCE, SEED_SEQUENCE)
    }
}

private fun ZikrEntity.toModel() = Zikr(id, title, text, transliteration, defaultTarget)

private fun SessionEntity.toModel(items: List<SessionItemEntity>) = Session(
    id, sequenceId, title, status, currentIndex, startedAt, updatedAt, finishedAt, ringLastCount,
    items.sortedBy { it.position }.map {
        SessionItem(it.position, it.zikrId, it.title, it.text, it.transliteration, it.target, it.counted, it.completedAt, it.surah, it.ayah)
    },
    kind,
    ringTaskIndex,
    ringTaskGoal,
)

private fun Session.toEntity() =
    SessionEntity(id, sequenceId, title, status, currentIndex, startedAt, updatedAt, finishedAt, ringLastCount, kind, ringTaskIndex, ringTaskGoal)

private fun SessionItem.toEntity(sessionId: String) =
    SessionItemEntity(sessionId, position, zikrId, title, text, transliteration, target, counted, completedAt, surah, ayah)
