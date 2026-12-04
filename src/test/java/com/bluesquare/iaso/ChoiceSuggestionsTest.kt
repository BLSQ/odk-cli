package com.bluesquare.iaso

import com.bluesquare.iaso.ChoiceSuggestions.Choice
import com.bluesquare.iaso.ChoiceSuggestions.distance
import com.bluesquare.iaso.ChoiceSuggestions.fold
import com.bluesquare.iaso.ChoiceSuggestions.hint
import com.bluesquare.iaso.ChoiceSuggestions.suggest
import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceSuggestionsTest {

    private val villages = listOf(
        Choice("liège", listOf("Liège", "Luik")),
        Choice("namur", listOf("Namur")),
        Choice("évère", listOf("Évère", "Evere")),
    )

    // ---------- fold ----------

    @Test
    fun `fold lowers the case and drops the accents`() =
        assertEquals("liege evere", fold("LIÈGE Évère"))

    @Test
    fun `fold drops a decomposed accent too (e then a combining grave)`() =
        assertEquals("liege", fold("liège"))

    @Test
    fun `fold trims`() = assertEquals("namur", fold("  Namur "))

    @Test
    fun `fold keeps a letter that isn't an accented one (a stroke)`() = assertEquals("łodz", fold("Łódź"))

    // ---------- distance ----------

    @Test
    fun `distance counts the letters added, removed or changed`() {
        assertEquals("same", 0, distance("namur", "namur"))
        assertEquals("one changed", 1, distance("namur", "namor"))
        assertEquals("one added", 1, distance("namur", "namurs"))
        assertEquals("one removed", 1, distance("namur", "namr"))
        assertEquals("the classic", 3, distance("kitten", "sitting"))
        assertEquals("from nothing", 3, distance("", "abc"))
        assertEquals("either way", distance("abc", "yabd"), distance("yabd", "abc"))
        assertEquals("one letter, the same", 0, distance("a", "a"))
        assertEquals("from one letter", 1, distance("a", "ab"))
        assertEquals("to one letter", 1, distance("ab", "a"))
    }

    // ---------- suggest ----------

    @Test
    fun `suggest the choice whose label was given, in any language`() {
        assertEquals(listOf("liège"), suggest(listOf("Liège"), villages))
        assertEquals(listOf("liège"), suggest(listOf("Luik"), villages))
    }

    @Test
    fun `suggest the choice equal but for case and accents`() {
        assertEquals(listOf("liège"), suggest(listOf("liege"), villages))
        assertEquals(listOf("évère"), suggest(listOf("EVERE"), villages))
    }

    @Test
    fun `an equal one only, not the spellings close to it as well`() = assertEquals(
        listOf("female"), suggest(listOf("Female"), listOf(Choice("female", listOf("Female")), Choice("male"))),
    )

    @Test
    fun `else the closest by spelling, closest first`() = assertEquals(
        listOf("wallonia", "walloniaa"),
        suggest(listOf("walonia"), listOf(Choice("walloniaa"), Choice("wallonia"), Choice("flanders"))),
    )

    @Test
    fun `not more than a third of the letters off`() {
        assertEquals("2 of 7", listOf("wallonia"), suggest(listOf("walonix"), listOf(Choice("wallonia"))))
        assertEquals("3 of 7", emptyList<String>(), suggest(listOf("xalonix"), listOf(Choice("wallonia"))))
    }

    @Test
    fun `a short answer one letter off at most`() {
        assertEquals(listOf("no"), suggest(listOf("n"), listOf(Choice("no"))))
        assertEquals(emptyList<String>(), suggest(listOf("xy"), listOf(Choice("no"))))
    }

    @Test
    fun `at most five suggestions`() = assertEquals(
        (1..5).map { "fs_$it" }, suggest(listOf("fs_0"), (1..9).map { Choice("fs_$it") }),
    )

    @Test
    fun `several unknown answers, the suggestions of each, once`() = assertEquals(
        listOf("liège", "namur"), suggest(listOf("liege", "Namur", "LIEGE"), villages),
    )

    @Test
    fun `no choice, no suggestion`() = assertEquals(emptyList<String>(), suggest(listOf("liege"), emptyList()))

    // ---------- hint ----------

    @Test
    fun `hint the suggestions`() =
        assertEquals("did you mean: liège, namur?", hint(listOf("liège", "namur"), listOf("liège", "namur", "évère")))

    @Test
    fun `without suggestion, the choices offered`() =
        assertEquals("choices: liège, namur", hint(emptyList(), listOf("liège", "namur")))

    @Test
    fun `ten choices, all of them`() =
        assertEquals("choices: " + (1..10).joinToString(", ") { "c$it" }, hint(emptyList(), (1..10).map { "c$it" }))

    @Test
    fun `more than ten, the first ten, said truncated`() = assertEquals(
        "choices (first 10 of 10000): " + (1..10).joinToString(", ") { "c$it" } + ", ...",
        hint(emptyList(), (1..10_000).map { "c$it" }),
    )

    @Test
    fun `no choice offered`() = assertEquals("no choice offered here", hint(emptyList(), emptyList()))
}
