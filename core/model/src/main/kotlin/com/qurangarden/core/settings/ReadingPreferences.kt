package com.qurangarden.core.settings

/** Non-secret display settings. Quran size is independent of the application's UI typography. */
data class ReadingPreferences(
    val quranFontSizeSp: Int = DEFAULT_QURAN_FONT_SIZE_SP,
    val highContrast: Boolean = false,
    val reducedMotion: Boolean = false,
    val focusMode: Boolean = false,
) {
    init {
        require(isSupportedFontSize(quranFontSizeSp)) { "Unsupported Quran font size" }
    }

    companion object {
        const val MIN_QURAN_FONT_SIZE_SP = 22
        const val MAX_QURAN_FONT_SIZE_SP = 44
        const val DEFAULT_QURAN_FONT_SIZE_SP = 30
        const val QURAN_FONT_SIZE_STEP_SP = 2

        fun isSupportedFontSize(size: Int): Boolean =
            size in MIN_QURAN_FONT_SIZE_SP..MAX_QURAN_FONT_SIZE_SP &&
                (size - MIN_QURAN_FONT_SIZE_SP) % QURAN_FONT_SIZE_STEP_SP == 0

        /** Old installs and damaged/outdated preference values retain a readable, safe default. */
        fun fromStored(
            quranFontSizeSp: Int?,
            highContrast: Boolean? = null,
            reducedMotion: Boolean? = null,
            focusMode: Boolean? = null,
        ): ReadingPreferences = ReadingPreferences(
            quranFontSizeSp = quranFontSizeSp?.takeIf(::isSupportedFontSize) ?: DEFAULT_QURAN_FONT_SIZE_SP,
            highContrast = highContrast ?: false,
            reducedMotion = reducedMotion ?: false,
            focusMode = focusMode ?: false,
        )
    }
}
