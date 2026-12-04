package com.bluesquare.iaso

import java.text.Normalizer

/**
 * What an answer that isn't a choice may have meant, and how to say it: plain text work, apart from the form (see
 * `InstanceEditor.unknownChoice`, which gives the choices offered with their labels).
 */
object ChoiceSuggestions {
    const val MAX_SUGGESTIONS = 5
    const val MAX_CHOICES_LISTED = 10

    private val MARKS = Regex("""\p{M}+""")

    /** A choice: its name, and its labels (every language). */
    data class Choice(val name: String, val labels: List<String> = emptyList())

    /**
     * The choice names the unknown answers may have meant, best first, at most [MAX_SUGGESTIONS]: compared without
     * case or accents to each choice's name and labels, those an answer equals (`Liège`, `liege`, `LIÈGE` for `liège`;
     * `Female` for `female`) - only those when there are some -, else the closest by spelling (a third of the letters
     * off at most, one for a short answer). Nothing is corrected: the answer is still refused.
     */
    fun suggest(unknown: List<String>, choices: List<Choice>): List<String> {
        // (letters off, choice name)
        val ranked = mutableListOf<Pair<Int, String>>()
        for (answer in unknown) {
            val folded = fold(answer)
            for (choice in choices) {
                val off = (listOf(choice.name) + choice.labels).minOf { distance(fold(it), folded) }
                if (off <= maxOf(1, folded.length / 3)) {
                    ranked += off to choice.name
                }
            }
        }
        // a label, or the name but for case and accents: that one, not the spellings close to it as well
        val sure = ranked.filter { it.first == 0 }
        return sure.ifEmpty { ranked }.sortedBy { it.first }.map { it.second }.distinct().take(MAX_SUGGESTIONS)
    }

    /**
     * The end of an `UNKNOWN_CHOICE` message: the suggestions if any, else the choices offered - the first
     * [MAX_CHOICES_LISTED] of a longer list, said so.
     */
    fun hint(suggestions: List<String>, offered: List<String>): String {
        val listed = offered.take(MAX_CHOICES_LISTED)
        return when {
            suggestions.isNotEmpty() -> "did you mean: ${suggestions.joinToString(", ")}?"
            offered.isEmpty() -> "no choice offered here"
            listed.size < offered.size ->
                "choices (first ${listed.size} of ${offered.size}): ${listed.joinToString(", ")}, ..."
            else -> "choices: ${listed.joinToString(", ")}"
        }
    }

    /** Lower case, without accents, trimmed: `LIÈGE` and `liege` alike - the accent precomposed or not. */
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase().trim()

    /** Levenshtein: the characters to add, remove or change to turn one text into the other. */
    fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val change = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + change)
            }
            previous = current
        }
        return previous[b.length]
    }
}
