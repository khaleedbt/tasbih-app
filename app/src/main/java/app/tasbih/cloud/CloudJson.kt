package app.tasbih.cloud

import app.tasbih.data.RingDayEntity
import app.tasbih.data.SequenceEntity
import app.tasbih.data.SequenceItemEntity
import app.tasbih.data.SessionEntity
import app.tasbih.data.SessionItemEntity
import app.tasbih.data.SessionKind
import app.tasbih.data.SessionStatus
import app.tasbih.data.ZikrEntity
import app.tasbih.memorize.remote.MemorizeItemDto
import org.json.JSONArray
import org.json.JSONObject

/** Перевод записей базы в JSON сервера (camelCase, мс UTC) и обратно. */
object CloudJson {
    /** Предел длины названий на сервере. */
    private const val TITLE = 200

    fun zikr(z: ZikrEntity) = JSONObject()
        .put("id", z.id).put("createdAt", z.createdAt).put("updatedAt", z.updatedAt)
        .put("title", z.title.take(TITLE)).put("text", z.text).putOpt("transliteration", z.transliteration)
        .put("defaultTarget", z.defaultTarget)

    fun zikr(o: JSONObject) = ZikrEntity(
        o.getString("id"), o.getString("title"), o.getString("text"), o.str("transliteration"),
        o.getInt("defaultTarget"), o.getLong("createdAt"), o.getLong("updatedAt"),
    )

    fun sequence(s: SequenceEntity, items: List<SequenceItemEntity>) = JSONObject()
        .put("id", s.id).put("createdAt", s.createdAt).put("updatedAt", s.updatedAt).put("name", s.name.take(TITLE))
        .put("items", JSONArray(items.sortedBy { it.position }.map { JSONObject().put("zikrId", it.zikrId).putOpt("target", it.target) }))

    fun sequence(o: JSONObject): Pair<SequenceEntity, List<SequenceItemEntity>> {
        val id = o.getString("id")
        val items = o.optJSONArray("items").objects().mapIndexed { i, it ->
            SequenceItemEntity(id, i, it.getString("zikrId"), it.int("target"))
        }
        return SequenceEntity(id, o.getString("name"), o.getLong("createdAt"), o.getLong("updatedAt")) to items
    }

    fun session(s: SessionEntity, items: List<SessionItemEntity>) = JSONObject()
        .put("id", s.id).put("createdAt", s.startedAt).put("updatedAt", s.updatedAt)
        .putOpt("sequenceId", s.sequenceId).put("kind", s.kind.name).put("title", s.title.take(TITLE))
        .put("status", s.status.name).put("currentIndex", s.currentIndex).put("startedAt", s.startedAt)
        .putOpt("finishedAt", s.finishedAt)
        .put("items", JSONArray(items.sortedBy { it.position }.map { i ->
            JSONObject().put("position", i.position).putOpt("zikrId", i.zikrId).put("title", i.title.take(TITLE))
                .put("text", i.text).putOpt("transliteration", i.transliteration).put("target", i.target)
                .put("counted", i.counted).putOpt("completedAt", i.completedAt).putOpt("surah", i.surah).putOpt("ayah", i.ayah)
        }))

    /** Поля, которые есть только на телефоне (счётчик и задание кольца), берутся из [local]. */
    fun session(o: JSONObject, local: SessionEntity?): Pair<SessionEntity, List<SessionItemEntity>> {
        val id = o.getString("id")
        val s = SessionEntity(
            id = id,
            sequenceId = o.str("sequenceId"),
            title = o.getString("title"),
            status = runCatching { SessionStatus.valueOf(o.getString("status")) }.getOrDefault(SessionStatus.STOPPED),
            currentIndex = o.optInt("currentIndex"),
            startedAt = o.getLong("startedAt"),
            updatedAt = o.getLong("updatedAt"),
            finishedAt = o.long("finishedAt"),
            ringLastCount = local?.ringLastCount,
            kind = runCatching { SessionKind.valueOf(o.getString("kind")) }.getOrDefault(SessionKind.ZIKR),
            ringTaskIndex = local?.ringTaskIndex,
            ringTaskGoal = local?.ringTaskGoal,
        )
        val items = o.optJSONArray("items").objects().map { i ->
            SessionItemEntity(
                id, i.getInt("position"), i.str("zikrId"), i.getString("title"), i.optString("text"),
                i.str("transliteration"), i.getInt("target"), i.getInt("counted"), i.long("completedAt"),
                i.int("surah"), i.int("ayah"),
            )
        }
        return s to items
    }

    fun ringDay(d: RingDayEntity) = JSONObject()
        .put("id", d.day).put("createdAt", d.updatedAt).put("updatedAt", d.updatedAt)
        .put("taps", d.taps).put("offlineTaps", d.offlineTaps)

    /** День с сервера: lastValue и updatedAt = 0 — точкой отсчёта счётчика кольца он не станет. */
    fun ringDay(o: JSONObject) = RingDayEntity(o.getString("id"), o.getInt("taps"), o.optInt("offlineTaps"), 0, 0)

    fun memorize(m: MemorizeItemDto) = JSONObject()
        .put("id", m.id).put("createdAt", m.createdAt).put("updatedAt", m.updatedAt).putOpt("deletedAt", m.deletedAt)
        .put("label", m.label.take(TITLE)).put("repetitions", m.repetitions).put("completions", m.completions)
        .putOpt("lastDoneAt", m.lastDoneAt).putOpt("surah", m.surah).putOpt("ayahFrom", m.ayahFrom)
        .putOpt("ayahTo", m.ayahTo).put("perAyah", m.perAyah)

    fun memorize(o: JSONObject) = MemorizeItemDto(
        o.getString("id"), o.getString("label"), o.getInt("repetitions"), o.optInt("completions"),
        o.long("lastDoneAt"), o.getLong("createdAt"), o.getLong("updatedAt"), o.long("deletedAt"),
        o.int("surah"), o.int("ayahFrom"), o.int("ayahTo"), o.optBoolean("perAyah"),
    )

    fun deletion(collection: String, id: String, at: Long) =
        JSONObject().put("collection", collection).put("id", id).put("deletedAt", at)
}

internal fun JSONObject.str(name: String): String? = if (isNull(name)) null else getString(name)
internal fun JSONObject.long(name: String): Long? = if (isNull(name)) null else getLong(name)
internal fun JSONObject.int(name: String): Int? = if (isNull(name)) null else getInt(name)
internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else List(length()) { getJSONObject(it) }
