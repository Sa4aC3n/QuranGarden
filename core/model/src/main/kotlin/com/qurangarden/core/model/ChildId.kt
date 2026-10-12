package com.qurangarden.core.model

import java.util.UUID

/** Stable child identity, independent of display name or the currently selected child. */
@JvmInline
value class ChildId(val value: UUID) {
    override fun toString(): String = value.toString()

    companion object {
        private val canonicalUuid = Regex(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}",
        )

        /** Accepts a full UUID representation, never a blank or abbreviated identifier. */
        fun parse(value: String): ChildId {
            require(canonicalUuid.matches(value)) { "Child ID must be a canonical UUID." }
            return ChildId(UUID.fromString(value))
        }
    }
}
