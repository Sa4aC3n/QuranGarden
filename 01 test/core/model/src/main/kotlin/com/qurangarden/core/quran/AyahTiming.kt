package com.qurangarden.core.quran

import java.util.Collections

/** Timing metadata only; these values never establish memorization or recitation accuracy. */
data class AyahTiming(val ayah: Int, val startTimeMs: Long, val endTimeMs: Long)

object AyahTimingValidator {
    /** Validates publisher-order canonical coverage. A single initial intro row is excluded. */
    fun validate(ayahCount: Int, rows: List<AyahTiming>): List<AyahTiming> {
        require(ayahCount > 0) { "A sourced positive canonical count is required." }
        require(rows.count { it.ayah == 0 } <= 1) { "Multiple introduction rows are unsupported." }
        require(rows.none { it.ayah < 0 }) { "Negative ayah keys are invalid." }
        if (rows.any { it.ayah == 0 }) {
            require(rows.firstOrNull()?.ayah == 0) { "Introduction must precede canonical ayah rows." }
        }
        rows.forEach {
            require(it.startTimeMs >= 0 && it.endTimeMs >= it.startTimeMs) { "Invalid publisher timing bounds." }
            require(it.endTimeMs <= Long.MAX_VALUE / 1_000) { "Timing overflows player microsecond conversion." }
            require(it.ayah == 0 || it.endTimeMs > it.startTimeMs) { "Canonical clips must have a positive duration." }
        }
        val canonical = rows.filter { it.ayah > 0 }
        require(canonical.size == ayahCount) { "Publisher timings must cover every canonical ayah exactly once." }
        canonical.forEachIndexed { index, row ->
            require(row.ayah == index + 1) { "Publisher timing keys must be unique and continuous." }
            if (index > 0) {
                require(row.startTimeMs >= canonical[index - 1].endTimeMs) { "Publisher clips must not overlap." }
            }
        }
        return Collections.unmodifiableList(ArrayList(canonical))
    }
}
