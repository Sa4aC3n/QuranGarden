package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant

/** The direction is part of the evidence identity, rather than an individual-ayah boolean. */
enum class PassageRecallKind {
    CONTINUOUS, PREVIOUS_TO_CURRENT, CURRENT_TO_NEXT, RANGE_START_TO_CURRENT,
}

/**
 * A contiguous, same-surah practice target. This stores references only; source text remains in
 * the immutable catalog. A single ayah cannot constitute a connected passage.
 */
data class PassageRecallTarget(
    val kind: PassageRecallKind,
    val surah: Int,
    val startAyah: Int,
    val endAyah: Int,
    val anchorAyah: Int,
) {
    init {
        require(surah in 1..114) { "Passage surah must be between 1 and 114." }
        require(startAyah > 0 && endAyah > startAyah) { "A passage must contain at least two ayahs." }
        // A transport-size limit, not a substitute for the publisher's per-surah counts.
        require(endAyah.toLong() - startAyah < MAX_PASSAGE_AYAH_COUNT) { "Passage exceeds the supported size." }
        require(anchorAyah in startAyah..endAyah) { "Passage anchor must be inside the range." }
        require(when (kind) {
            PassageRecallKind.CONTINUOUS -> anchorAyah == endAyah
            PassageRecallKind.PREVIOUS_TO_CURRENT -> startAyah == anchorAyah - 1 && endAyah == anchorAyah
            PassageRecallKind.CURRENT_TO_NEXT -> startAyah == anchorAyah && endAyah.toLong() == anchorAyah.toLong() + 1
            PassageRecallKind.RANGE_START_TO_CURRENT -> startAyah < anchorAyah && endAyah == anchorAyah
        }) { "Passage range does not match its linking direction." }
    }

    val ayahs: List<AyahKey> get() = (startAyah..endAyah).map { AyahKey(surah, it) }

    fun validateAgainst(catalog: QuranCatalog): PassageRecallTarget {
        val info = requireNotNull(catalog.surah(surah)) { "Passage surah is unavailable in the catalog." }
        require(endAyah <= info.ayahCount) { "Passage extends beyond the publisher's surah boundary." }
        require(ayahs.all { catalog.verse(it) != null }) { "Passage contains an unavailable ayah." }
        return this
    }

    companion object {
        const val MAX_PASSAGE_AYAH_COUNT = 1_000
    }
}

/**
 * Human-confirmed connected recall, separate from historical single-ayah attempts. The parent
 * hears the passage; this is not automated pronunciation, tajweed or speech scoring. Failed or
 * assisted practice is useful history, but it cannot establish passage consolidation or award
 * individual-ayah mastery.
 */
data class PassageRecallEvidence(
    val eventId: String,
    val childId: ChildId,
    val target: PassageRecallTarget,
    val hiddenText: Boolean,
    val continuous: Boolean,
    val assisted: Boolean,
    val succeeded: Boolean,
    val parentConfirmed: Boolean,
    val occurredAt: Instant,
) {
    init {
        require(eventId.isNotBlank() && eventId.length <= MAX_EVENT_ID_LENGTH &&
            eventId.none { it.isISOControl() }) { "Passage event ID must be a bounded, nonblank identity." }
        require(occurredAt >= Instant.EPOCH && occurredAt <= MAX_TRANSPORT_INSTANT) {
            "Passage event time must be representable as nonnegative epoch milliseconds."
        }
        require(occurredAt.nano % 1_000_000 == 0) {
            "Passage event time must have exact millisecond precision for immutable replay."
        }
    }

    val verifiedSuccess: Boolean
        get() = hiddenText && continuous && !assisted && succeeded && parentConfirmed

    fun validateAgainst(catalog: QuranCatalog): PassageRecallEvidence {
        target.validateAgainst(catalog)
        return this
    }

    companion object {
        const val MAX_EVENT_ID_LENGTH = 128
        private val MAX_TRANSPORT_INSTANT: Instant = Instant.ofEpochMilli(Long.MAX_VALUE)
    }
}
