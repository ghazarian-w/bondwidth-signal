package com.phonepvr.friends.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BondNameMatcherTest {

    @Test
    fun `display name matches exactly`() {
        assertTrue(BondNameMatcher.namesMatch("Alice Smith", "Alice Smith", null))
    }

    @Test
    fun `matching ignores case and surrounding whitespace`() {
        assertTrue(BondNameMatcher.namesMatch("  alice smith ", "Alice Smith", null))
    }

    @Test
    fun `matching collapses repeated internal spaces`() {
        assertTrue(BondNameMatcher.namesMatch("Alice  Smith", "Alice Smith", null))
    }

    @Test
    fun `alias matches when display name does not`() {
        assertTrue(
            BondNameMatcher.namesMatch("alice.42", "Alice Smith", "alice.42\nally"),
        )
    }

    @Test
    fun `alias matching ignores case`() {
        assertTrue(
            BondNameMatcher.namesMatch("Alice.42", "Alice Smith", "alice.42"),
        )
    }

    @Test
    fun `unrelated names do not match`() {
        assertFalse(BondNameMatcher.namesMatch("Bob", "Alice Smith", "alice.42"))
    }

    @Test
    fun `blank candidate never matches`() {
        assertFalse(BondNameMatcher.namesMatch("  ", "Alice Smith", "alice.42"))
        assertFalse(BondNameMatcher.namesMatch("", "", null))
    }

    @Test
    fun `parseAliases trims, drops blanks and dedupes case-insensitively`() {
        val parsed = BondNameMatcher.parseAliases("  alice.42 \n\nalice.42\nALLY, ally ")
        assertEquals(listOf("alice.42", "ALLY"), parsed)
    }

    @Test
    fun `parseAliases is empty for null and blank input`() {
        assertEquals(emptyList<String>(), BondNameMatcher.parseAliases(null))
        assertEquals(emptyList<String>(), BondNameMatcher.parseAliases("  \n , "))
    }

    @Test
    fun `formatAliases joins with newlines and nulls out when empty`() {
        assertEquals("one\ntwo", BondNameMatcher.formatAliases(listOf("one", "two")))
        assertNull(BondNameMatcher.formatAliases(emptyList()))
        assertNull(BondNameMatcher.formatAliases(listOf(" ", "")))
    }
}
