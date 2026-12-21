package app.tasbih.cloud

import org.json.JSONObject

/** Чем поделились: отдельный зикр или поминание (группа зикров). */
enum class SharedKind(val api: String) {
    ZIKR("zikr"), SEQUENCE("sequence"), DUA("dua");

    companion object {
        fun of(api: String) = entries.firstOrNull { it.api == api } ?: ZIKR
    }
}

/** Содержимое по коду — показывается получателю до добавления. */
data class SharedPreview(
    val kind: SharedKind,
    val title: String,
    val author: String,
    val items: List<Item>,
) {
    data class Item(val text: String, val transliteration: String?, val target: Int)

    companion object {
        const val CODE_LENGTH = 7

        /** Код вводят как угодно: строчными, с пробелами, дефисом. Буквы — латиница без похожих (0/O, 1/I/L). */
        fun normalize(input: String): String =
            input.uppercase().map { LOOKALIKE[it] ?: it }.filter { it in 'A'..'Z' || it in '0'..'9' }.joinToString("")

        /** Русская раскладка: похожие буквы — в латиницу. */
        private val LOOKALIKE = mapOf(
            'А' to 'A', 'В' to 'B', 'Е' to 'E', 'К' to 'K', 'М' to 'M', 'Н' to 'H', 'Р' to 'P',
            'С' to 'C', 'Т' to 'T', 'Х' to 'X', 'У' to 'Y',
        )

        fun isComplete(input: String) = normalize(input).length == CODE_LENGTH

        /** Красиво для показа: «K7M QX4P». */
        fun pretty(code: String) = normalize(code).let { if (it.length == CODE_LENGTH) it.take(3) + " " + it.drop(3) else it }

        fun parse(o: JSONObject): SharedPreview {
            val kind = SharedKind.of(o.getString("kind"))
            fun zikr(z: JSONObject, target: Int?) = Item(z.getString("text"), z.str("transliteration"), target ?: z.getInt("defaultTarget"))
            val items = when (kind) {
                SharedKind.SEQUENCE -> o.getJSONObject("sequence").optJSONArray("items").objects().map { zikr(it.getJSONObject("zikr"), it.int("target")) }
                SharedKind.ZIKR -> listOf(zikr(o.getJSONObject("zikr"), null))
                SharedKind.DUA -> o.getJSONObject("dua").let { listOf(Item(it.getString("text"), it.str("transliteration"), 1)) }
            }
            return SharedPreview(kind, o.getString("title"), o.getString("author"), items)
        }
    }
}
