package app.tasbih.ring

/** Языки интерфейса кольца (индексы P16 / Q13 [4], порядок iQIBLA Life). */
object RingLanguage {
    /** Код языка приложения → индекс на кольце. Китайского, хинди и тайского нет: кольцо их не показывает. */
    private val byCode = mapOf(
        "ar" to 0, "en" to 1, "fr" to 2, "ur" to 3, "tr" to 4,
        "id" to 6, "in" to 6, "fa" to 8, "de" to 9, "ru" to 11, "ms" to 12,
    )

    fun indexFor(languageCode: String): Int? = byCode[languageCode.lowercase()]

    /**
     * Предложить ли перевести кольцо на язык приложения: языки разные, такой язык на кольце есть
     * и про эту пару «кольцо|язык» ещё не спрашивали ([asked]). Возвращает индекс языка или null.
     */
    fun suggestion(appLanguage: String, ringLanguage: Int?, ringAddress: String?, asked: String?): Int? {
        val want = indexFor(appLanguage) ?: return null
        if (ringLanguage == null || ringLanguage == want) return null
        return want.takeIf { askedKey(ringAddress, it) != asked }
    }

    fun askedKey(ringAddress: String?, index: Int) = "${ringAddress.orEmpty()}|$index"
}
