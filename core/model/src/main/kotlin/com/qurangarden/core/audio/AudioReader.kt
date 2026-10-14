package com.qurangarden.core.audio

/** Stable references to acquired immutable publisher manifests, never arbitrary URLs or names. */
enum class AudioReader(val stableRef: String, val reciterId: Long, val readId: Long, val assetRoot: String) {
    MISHARY("mishary-123", 123, 123, "audio"),
    SUDAIS("sudais-54", 54, 54, "audio/readers/read-54");

    companion object {
        val DEFAULT = MISHARY
        fun fromRef(reference: String): AudioReader? = entries.firstOrNull { it.stableRef == reference }
        fun fromReadId(readId: Long): AudioReader? = entries.firstOrNull { it.readId == readId }
    }
}
