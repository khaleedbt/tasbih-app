package app.tasbih.memorize.remote

import app.tasbih.memorize.MemorizeDao
import app.tasbih.memorize.MemorizeItemEntity

/**
 * Контракт будущего бэкенда. Реализация (HTTP-клиент, авторизация) появится вместе с сервером;
 * сейчас приложение в сеть не ходит и разрешения INTERNET не имеет.
 *
 * Ожидаемый API:
 * - `POST /memorize/items` — принять изменённые записи, ответить временем сервера;
 * - `GET  /memorize/items?since=<cursor>` — записи, изменённые после курсора (включая удалённые), и новый курсор.
 */
interface MemorizeApi {
    suspend fun push(items: List<MemorizeItemDto>)
    suspend fun pull(since: String?): PullResponse
}

/** Запись в обмене с сервером. Время — миллисекунды UTC. */
data class MemorizeItemDto(
    val id: String,
    val label: String,
    val repetitions: Int,
    val completions: Int,
    val lastDoneAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val surah: Int? = null,
    val ayahFrom: Int? = null,
    val ayahTo: Int? = null,
    val perAyah: Boolean = false,
)

data class PullResponse(val items: List<MemorizeItemDto>, val cursor: String?)

fun MemorizeItemEntity.toDto() = MemorizeItemDto(
    id, label, repetitions, completions, lastDoneAt, createdAt, updatedAt, deletedAt, surah, ayahFrom, ayahTo, perAyah,
)

/** Слияние: побеждает более позднее изменение; при равенстве — сервер. */
object MemorizeMerge {
    fun merge(local: MemorizeItemEntity?, remote: MemorizeItemDto): MemorizeItemEntity? {
        if (local != null && local.updatedAt > remote.updatedAt) return null
        return MemorizeItemEntity(
            remote.id, remote.label, remote.repetitions, remote.completions, remote.lastDoneAt,
            remote.createdAt, remote.updatedAt, remote.deletedAt, dirty = false,
            surah = remote.surah, ayahFrom = remote.ayahFrom, ayahTo = remote.ayahTo, perAyah = remote.perAyah,
        )
    }
}

/** Один проход синхронизации: отправить изменённое, забрать новое. Возвращает новый курсор. */
class MemorizeSync(private val dao: MemorizeDao, private val api: MemorizeApi) {
    suspend fun sync(cursor: String?): String? {
        val dirty = dao.dirty()
        if (dirty.isNotEmpty()) {
            api.push(dirty.map { it.toDto() })
            // Отправленное, если не менялось за время отправки, больше не «грязное».
            dao.upsertAll(dirty.mapNotNull { sent -> dao.get(sent.id)?.takeIf { it.updatedAt == sent.updatedAt }?.copy(dirty = false) })
        }
        val pulled = api.pull(cursor)
        dao.upsertAll(pulled.items.mapNotNull { MemorizeMerge.merge(dao.get(it.id), it) })
        return pulled.cursor ?: cursor
    }
}
