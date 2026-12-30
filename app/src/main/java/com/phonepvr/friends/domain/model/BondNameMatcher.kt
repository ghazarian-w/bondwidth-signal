package com.phonepvr.friends.domain.model

import java.util.Locale

/**
 * Matches a name seen in a chat notification (Signal, Discord, …) against a
 * bond's names: the bond's display name plus any [aliases][BondNameMatcher]
 * the user recorded for chat apps where the person goes by a different name.
 *
 * Matching is forgiving about the things that vary harmlessly — surrounding
 * whitespace, letter case, repeated internal spaces — and exact about
 * everything else. Callers combine this with their own ambiguity rule (e.g.
 * Signal drops the detection when two bonds match the same name).
 *
 * Pure Kotlin, no Android imports, so it runs in plain JVM tests.
 */
object BondNameMatcher {

    fun normalize(name: String): String =
        name.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    /**
     * Parses stored aliases (newline-separated) or typed input
     * (comma- or newline-separated) into a clean list: trimmed, blanks
     * dropped, duplicates removed case-insensitively, first spelling kept.
     */
    fun parseAliases(stored: String?): List<String> {
        if (stored.isNullOrBlank()) return emptyList()
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (raw in stored.split(Regex("[\\n,]"))) {
            val alias = raw.trim()
            if (alias.isEmpty()) continue
            if (seen.add(normalize(alias))) result.add(alias)
        }
        return result
    }

    /** Canonical storage form: newline-joined, or null when there are none. */
    fun formatAliases(aliases: List<String>): String? {
        val parsed = parseAliases(aliases.joinToString("\n"))
        return parsed.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** True when [candidate] names this bond by display name or by alias. */
    fun namesMatch(candidate: String, displayName: String, aliases: String?): Boolean {
        val wanted = normalize(candidate)
        if (wanted.isEmpty()) return false
        if (wanted == normalize(displayName)) return true
        return parseAliases(aliases).any { normalize(it) == wanted }
    }
}
