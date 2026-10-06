package com.qurangarden.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ChildIdTest {
    @Test
    fun equivalentUuidRepresentationsHaveTheSameIdentity() {
        val lower = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
        val upper = ChildId.parse("12345678-ABCD-4ABC-8DEF-123456789ABC")

        assertEquals(lower, upper)
        assertEquals("12345678-abcd-4abc-8def-123456789abc", upper.toString())
    }

    @Test
    fun invalidAndAbbreviatedIdentifiersAreRejected() {
        listOf(
            "",
            " ",
            "child-a",
            "1-1-1-1-1",
            "12345678-abcd-4abc-8def-123456789abg",
            " 12345678-abcd-4abc-8def-123456789abc",
            "12345678-abcd-4abc-8def-123456789abc\n",
        ).forEach { invalid ->
            assertThrows("Identifier: $invalid", IllegalArgumentException::class.java) {
                ChildId.parse(invalid)
            }
        }
    }
}
