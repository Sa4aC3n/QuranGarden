package com.qurangarden.core.quran

import com.qurangarden.core.model.AyahKey
import java.util.Collections

/** These strings come from the supplied publisher payload; the app does not compose Quran text. */
data class QuranVerse(val key: AyahKey, val arabic: String)

/** [nameEn] is the publisher's transliterated `tname`, not an app-generated translation. */
data class SurahInfo(val number: Int, val nameAr: String, val nameEn: String, val ayahCount: Int)

/** Immutable, complete catalog. Construction is restricted to the validating source parser. */
class QuranCatalog internal constructor(surahs: List<SurahInfo>, verses: List<QuranVerse>) {
    val surahs: List<SurahInfo> = Collections.unmodifiableList(ArrayList(surahs))
    val verseCount: Int = verses.size
    private val byKey: Map<AyahKey, QuranVerse> = Collections.unmodifiableMap(
        LinkedHashMap<AyahKey, QuranVerse>().apply { verses.forEach { put(it.key, it) } },
    )
    private val bySurah: Map<Int, List<QuranVerse>> = Collections.unmodifiableMap(
        verses.groupBy { it.key.surah }.mapValues { (_, values) ->
            Collections.unmodifiableList(ArrayList(values))
        },
    )

    fun verse(key: AyahKey): QuranVerse? = byKey[key]
    fun verses(surah: Int): List<QuranVerse> = bySurah[surah] ?: emptyList()
    fun surah(number: Int): SurahInfo? = surahs.getOrNull(number - 1)
}
