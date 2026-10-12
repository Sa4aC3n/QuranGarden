package com.qurangarden.core.audio

import com.qurangarden.core.model.AyahKey

/** Device-wide convenience settings only. No identity, passage, playback position or learning proof. */
data class GuidedAudioDefaults(
    val mode: RepetitionMode = RepetitionMode.SINGLE_AYAH,
    val repeatCount: Int = 3,
    val pauseMillis: Long = 2_000,
    val playbackRate: Float = 1f,
) {
    init {
        require(repeatCount in 1..10)
        require(pauseMillis in 0..15_000)
        require(playbackRate.isFinite() && playbackRate in 0.75f..1f)
    }

    fun forAyah(key: AyahKey): RepetitionSettings = RepetitionSettings(
        listOf(key), mode, repeatCount, pauseMillis, playbackRate,
    )

    companion object {
        fun from(settings: RepetitionSettings) = GuidedAudioDefaults(
            settings.mode, settings.repeatCount, settings.pauseMillis, settings.playbackRate,
        )
    }
}

/** Versioned, bounded storage encoding. Unknown/corrupt values restore safe defaults. */
object GuidedAudioDefaultsCodec {
    fun encode(defaults: GuidedAudioDefaults): String = listOf("1", defaults.mode.name,
        defaults.repeatCount.toString(), defaults.pauseMillis.toString(), defaults.playbackRate.toString()).joinToString("|")

    fun decode(stored: String?): GuidedAudioDefaults {
        if (stored == null || stored.length > 96) return GuidedAudioDefaults()
        return try {
            val fields = stored.split('|')
            require(fields.size == 5 && fields[0] == "1")
            GuidedAudioDefaults(RepetitionMode.valueOf(fields[1]), fields[2].toInt(),
                fields[3].toLong(), fields[4].toFloat())
        } catch (_: IllegalArgumentException) { GuidedAudioDefaults() }
    }
}
