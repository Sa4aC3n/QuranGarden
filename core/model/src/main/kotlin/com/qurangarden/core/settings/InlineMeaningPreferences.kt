package com.qurangarden.core.settings

/** Local reading choices. They never translate source text or change learning evidence. */
data class InlineMeaningPreferences(
    val showArabicOriginal: Boolean = false,
    val showEnglishTranslation: Boolean = false,
)
