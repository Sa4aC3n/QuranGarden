package com.qurangarden.core.model

/**
 * Structural reference only. A verified canonical dataset must additionally confirm that
 * [ayah] exists in [surah]; no per-surah counts or religious payloads are embedded here.
 */
data class AyahKey(val surah: Int, val ayah: Int) {
    init {
        require(surah in 1..114) { "Surah must be between 1 and 114." }
        require(ayah > 0) { "Ayah number must be positive." }
    }
}

/** Database adapters must use both fields as the identity of a child-owned progress row. */
data class ProgressKey(val childId: ChildId, val ayah: AyahKey)
