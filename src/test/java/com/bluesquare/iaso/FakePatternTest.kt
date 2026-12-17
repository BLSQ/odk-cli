package com.bluesquare.iaso

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** [FakePattern]: the `regex()` constraints of production forms (IASO, 2026-12), and the syntax they use. */
class FakePatternTest {

    private fun fit(plausible: String, pattern: String, seed: Int = 1) =
        FakePattern(Random(seed)).fit(plausible, listOf(Regex(pattern)))

    private fun assertMade(pattern: String) = (1..50).forEach { seed ->
        val made = fit("", pattern, seed)
        assertTrue("seed $seed: '$made' for $pattern", Regex(pattern).containsMatchIn(made))
    }

    @Test
    fun `the plausible text reshaped, so a name stays a name`() {
        assertEquals("GRACE TRAORE", fit("Grâce Traoré", """^([A-Z]{1,70}\s?)+$"""))
        assertEquals("GRÂCE TRAORÉ", fit("Grâce Traoré", "^[A-ZÀÂÄÇÉÈÊËÎÏÔÖÙÛÜŸ' .-]+$"))
        assertEquals("A verifier", fit("à vérifier", "^[A-Z].*"))
        assertEquals("KN4827", fit("KN-4827", "^[A-Z0-9]+$"))
        assertEquals("Rupturedestock", fit("Rupture de stock", "^[a-zA-Z]{0,250}$"))
        assertEquals("4827", fit("KN-4827", "^[0-9]+$"))
        assertEquals("Joseph", fit("Joseph", "^[A-Z][a-z]+$"))
    }

    @Test
    fun `made from the pattern, the production ones`() = listOf(
        "^[0-9]{9}$", "^0[0-9]{9}$", "^[7-9][0-9]{7}$", """^\+?[0-9]{8,15}$""", """^(\+?237)?[26][0-9]{8}$""",
        "^[+]?[0-9 ]{8,15}$", "^(([0-9]{1})*[- .(]*([0-9]{3})[- .)]*[0-9]{3}[- .]*[0-9]{3})+$", "^[A-Z]{3,3}$",
        "^[A-Z0-9]+-[A-Z0-9]+$", "^[0-9]{7}-[A-Z]{3}-[0-9]{4}$", """^\d{4}$""", """^[^@\s]+@[^@\s]+\.[^@\s]+$""",
        """^[A-Z][\s\S]*$""", "^.{1,500}$", "^[A-ZÀ-Ü\\s]+$",
    ).forEach(::assertMade)

    @Test
    fun `made from the pattern, the syntax it reads`() = listOf(
        "^(?:ab|cd)$", "^x|y$", "^[^a-z]{2}$", "^[a-]{3}$", "^[-a]{3}$", """^[\d\w]{2}$""", """^\+[0-9]$""",
        "^a{2,}$", "^a+?b*?c??$", """^\D\S\W$""", "^a{0,3}b$", """^[\d]{2}$""", "^a++b?+$",
    ).forEach(::assertMade)

    @Test
    fun `nothing made from what it does not read, the plausible text that the form refuses`() {
        listOf("^(?=.*[0-9])[a-z0-9]{8}$", "(a)\\1", "^(ab$", "^[ab$", """\bx""", "[\\").forEach {
            assertNull(it, FakePattern.generator(it))
        }
        assertEquals("RAS", fit("RAS", "^(?=.*[0-9])[a-z0-9]{8}$"))
    }

    @Test
    fun `every pattern matched, several of them`() {
        val made = FakePattern(Random(1)).fit("Joseph", listOf(Regex("^[0-9]+$"), Regex("^[0-9]{4}$")))
        assertTrue(made, Regex("^[0-9]{4}$").matches(made))
    }

    @Test
    fun `no pattern, the plausible text as is`() = assertEquals("Grâce", FakePattern(Random(1)).fit("Grâce", emptyList()))
}
