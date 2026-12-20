package app.tasbih.memorize

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Источник данных для заучивания. Экран знает только этот интерфейс: сейчас данные лежат на телефоне,
 * с бэкендом добавится синхронизация ([remote.MemorizeSync]), а экран не изменится.
 */
interface MemorizeRepository {
    val items: Flow<List<MemorizeItem>>
    suspend fun item(id: String): MemorizeItem?
    /** Сура [surah], аяты [from]–[to]; подпись собирается сама («Аль-Мульк 1–5»). */
    suspend fun save(id: String?, surah: Int, from: Int, to: Int, repetitions: Int, perAyah: Boolean): MemorizeItem
    suspend fun delete(id: String)
    suspend fun markCompleted(id: String, at: Long = System.currentTimeMillis())
}

class LocalMemorizeRepository(
    private val dao: MemorizeDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : MemorizeRepository {

    override val items: Flow<List<MemorizeItem>> = dao.observeActive().map { list -> list.map { it.toModel() } }

    override suspend fun item(id: String): MemorizeItem? = dao.get(id)?.takeIf { it.deletedAt == null }?.toModel()

    override suspend fun save(id: String?, surah: Int, from: Int, to: Int, repetitions: Int, perAyah: Boolean): MemorizeItem {
        val s = requireNotNull(Quran.surah(surah)) { "нет суры $surah" }
        val a = from.coerceIn(1, s.ayahs)
        val b = to.coerceIn(a, s.ayahs)
        val now = clock()
        val existing = id?.let { dao.get(it) }
        val entity = MemorizeItemEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            label = Quran.label(surah, a, b),
            repetitions = repetitions.coerceIn(1, MAX_REPETITIONS),
            completions = existing?.completions ?: 0,
            lastDoneAt = existing?.lastDoneAt,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            deletedAt = null,
            dirty = true,
            surah = surah,
            ayahFrom = a,
            ayahTo = b,
            perAyah = perAyah,
        )
        dao.upsert(entity)
        return entity.toModel()
    }

    override suspend fun delete(id: String) {
        val e = dao.get(id) ?: return
        val now = clock()
        dao.upsert(e.copy(deletedAt = now, updatedAt = now, dirty = true))
    }

    override suspend fun markCompleted(id: String, at: Long) {
        val e = dao.get(id) ?: return
        dao.upsert(e.copy(completions = e.completions + 1, lastDoneAt = at, updatedAt = clock(), dirty = true))
    }
}
