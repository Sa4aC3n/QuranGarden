package com.qurangarden.core.downloads

import com.qurangarden.core.learning.GardenSourceSections
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.quran.QuranCatalog
import java.util.Collections

enum class AudioPackKind { JUZ, FULL_RECITER }

/** Original whole recordings, never generated or clipped religious audio. */
data class AudioPackPlan(
    val kind: AudioPackKind,
    val juz: Int? = null,
    val surahs: List<Int>,
    val estimateBytes: Long,
    val includesAyahsOutsideJuz: Boolean = false,
)

object AudioPackPlanning {
    /** Both navigation and audio availability must come from already checked publisher catalogs. */
    fun availablePacks(catalog: QuranCatalog, sections: GardenSourceSections?,
        chapterEstimates: Map<Int, Long>): List<AudioPackPlan> {
        require(chapterEstimates.all { (surah, bytes) -> catalog.surah(surah) != null && bytes > 0 })
        val packs = mutableListOf<AudioPackPlan>()
        if (sections != null) {
            sections.validateAgainst(catalog)
            val ordered = catalog.surahs.flatMap { catalog.verses(it.number).map { verse -> verse.key } }
            val offsets = ordered.withIndex().associate { it.value to it.index }
            sections.juzStarts.forEachIndexed { index, section ->
                val start = offsets.getValue(section.ayah)
                val end = sections.juzStarts.getOrNull(index + 1)?.let { offsets.getValue(it.ayah) } ?: ordered.size
                val ayahs = ordered.subList(start, end)
                val surahs = ayahs.map(AyahKey::surah).distinct()
                if (surahs.all { it in chapterEstimates }) {
                    val last = ayahs.last()
                    packs += AudioPackPlan(AudioPackKind.JUZ, section.index, immutable(surahs),
                        total(surahs.map(chapterEstimates::getValue)),
                        section.ayah.ayah != 1 || last.ayah != catalog.surah(last.surah)?.ayahCount)
                }
            }
        }
        val full = catalog.surahs.map { it.number }
        if (full.all { it in chapterEstimates }) {
            packs += AudioPackPlan(AudioPackKind.FULL_RECITER, surahs = immutable(full),
                estimateBytes = total(full.map(chapterEstimates::getValue)))
        }
        return Collections.unmodifiableList(packs)
    }

    /**
     * Reserve all physical unfinished recordings, including other readers. Only an approval for the
     * requested source can remove a chapter from the new bytes; identical chapter numbers do not
     * identify identical recordings. The old two-argument API is safe for a single-source queue.
     */
    fun requiredFreeBytes(existing: List<AudioDownloadRecord>, newChapterEstimates: Map<Int, Long>,
        requestedSourceIdentity: String? = null): Long {
        require(newChapterEstimates.all { (surah, bytes) -> surah in 1..114 && bytes > 0 })
        require(existing.map { it.sourceIdentity to it.surah }.distinct().size == existing.size)
        require(requestedSourceIdentity == null || AudioDownloadRules.isSha256(requestedSourceIdentity))
        val sourceIdentity = requestedSourceIdentity ?: existing.map { it.sourceIdentity }.distinct().also {
            require(it.size <= 1) { "A multi-source queue requires the requested source identity." }
        }.singleOrNull()
        val remaining = existing.filter { it.status !in setOf(AudioDownloadStatus.COMPLETE, AudioDownloadStatus.DELETING) }
            .map { row -> ((row.totalBytes ?: row.estimateBytes) - row.downloadedBytes).coerceAtLeast(0) }
        val present = existing.filter { it.sourceIdentity == sourceIdentity }.map { it.surah }.toSet()
        val newBytes = newChapterEstimates.filterKeys { it !in present }.values
        val bytes = total(remaining + newBytes)
        return if (bytes == 0L) 0L else Math.addExact(bytes, AudioDownloadRules.STORAGE_MARGIN_BYTES)
    }

    private fun total(bytes: Collection<Long>): Long = bytes.fold(0L) { sum, bytes -> Math.addExact(sum, bytes) }
    private fun immutable(surahs: List<Int>): List<Int> = Collections.unmodifiableList(ArrayList(surahs))
}
