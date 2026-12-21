package app.tasbih.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.tasbih.R
import app.tasbih.data.Session
import app.tasbih.data.SessionItem
import app.tasbih.data.SessionKind
import app.tasbih.memorize.MemorizeItem
import app.tasbih.memorize.Quran

/*
 * Подписи заучивания хранятся по-русски (так они ушли на сервер и в историю).
 * Показываем их заново на языке интерфейса — по суре и аятам, если они известны.
 */

@Composable
fun quranLang(): String = Quran.langOf(LocalConfiguration.current.locales[0])

@Composable
fun surahName(number: Int, fallback: String): String = Quran.name(number, quranLang()) ?: fallback

/** «Al-Mulk 1–5» — у записи заучивания. */
@Composable
fun MemorizeItem.displayLabel(): String {
    val s = surah ?: return label
    val from = ayahFrom ?: return label
    val to = ayahTo ?: return label
    return Quran.label(s, from, to, quranLang())
}

/** Пункт занятия: у заучивания — «Al-Mulk, ayah 3» или «Al-Mulk 1–5», у зикра — как есть. */
@Composable
fun SessionItem.displayLabel(): String {
    val s = surah ?: return label
    if (ayah != null) return stringResource(R.string.mem_item_ayah, Quran.name(s, quranLang()) ?: return label, ayah)
    val (rs, from, to) = Quran.parseRef(transliteration) ?: return label
    return Quran.label(rs, from, to, quranLang())
}

/** Текст пункта крупно на экране занятия. */
@Composable
fun SessionItem.displayText(): String = if (surah != null) displayLabel() else text

/** Пояснение под текстом: у заучивания ссылку «67:3» уже не показываем отдельно — она в подписи. */
fun SessionItem.subtitle(): String? = if (surah != null) null else transliteration

/** Заголовок занятия: у заучивания — по суре и аятам пунктов. */
@Composable
fun Session.displayTitle(): String {
    if (kind != SessionKind.MEMORIZE) return title
    val first = items.firstOrNull() ?: return title
    val s = first.surah ?: return title
    val lang = quranLang()
    if (items.size > 1 && items.all { it.surah == s && it.ayah != null }) {
        return Quran.label(s, items.first().ayah!!, items.last().ayah!!, lang)
    }
    Quran.parseRef(first.transliteration)?.let { (rs, from, to) -> return Quran.label(rs, from, to, lang) }
    first.ayah?.let { return Quran.label(s, it, it, lang) }
    return title
}
