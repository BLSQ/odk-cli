package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import com.bluesquare.iaso.NEW
import org.json.JSONObject
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Text as it comes from the field (see [Case]): accents, emojis, right-to-left scripts, XML's own characters, long
 * values - kept as given, the XML written well-formed. Choice names compared as given: no accent or Unicode folding.
 */
@RunWith(Parameterized::class)
class TextTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private val QUESTIONS = listOf("prénom", "comment", "village", "motif")

        /** the new submission with these answers, as XML text (escaped) */
        private fun submission(answers: Map<String, String>) =
            """<data id="village_visit" version="2026120301">""" + QUESTIONS.joinToString("") { name ->
                answers[name]?.let { "<$name>${escape(it)}</$name>" } ?: "<$name/>"
            } + "</data>"

        private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        private fun takes(name: String, answers: Map<String, String>) = Case(
            name, "form_text.xml", NEW, JSONObject(answers).toString(), expected = submission(answers),
        )

        private fun refuses(name: String, answers: Map<String, String>, vararg refused: String, bug: String? = null) =
            Case(name, "form_text.xml", NEW, JSONObject(answers).toString(), refused = refused.toList(), bug = bug)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            // ---------- kept as given ----------
            takes("accents", mapOf("comment" to "Liège, Ça va ? Œuvre naïve, Ångström, Ñandú, Łódź")),
            takes("a question named with an accent", mapOf("prénom" to "Zoé")),
            takes("emojis, one of several code points", mapOf("comment" to "👍🏽 famille 👨‍👩‍👧 🇧🇪")),
            takes("right to left", mapOf("comment" to "مرحبا بالعالم שלום")),
            takes("XML's own characters, escaped in the XML", mapOf("comment" to "<b>a & b</b> ]]> \"double\" 'single'")),
            takes("new lines and tabs inside", mapOf("comment" to "ligne 1\nligne 2\tcolonne")),
            takes("a long text (10 000 characters)", mapOf("comment" to "é".repeat(10_000))),
            // ---------- choices: as given ----------
            takes("a choice name with an accent", mapOf("village" to "liège")),
            takes("a choice name starting with an accent", mapOf("village" to "évère")),
            refuses(
                "a choice name without its accent isn't the choice",
                mapOf("village" to "liege"), "UNKNOWN_CHOICE village: Unknown choice(s): liege; did you mean: liège? [liege]",
            ),
            refuses(
                "a choice name decomposed (e + combining accent, as macOS may type it) isn't the choice",
                mapOf("village" to "liège"), "UNKNOWN_CHOICE village: Unknown choice(s): liège; did you mean: liège? [liège]",
            ),
            refuses(
                "a choice by its label isn't the choice",
                mapOf("village" to "Liège"), "UNKNOWN_CHOICE village: Unknown choice(s): Liège; did you mean: liège? [Liège]",
            ),
            // ---------- constraint ----------
            takes("a constraint on letters takes accented ones", mapOf("motif" to "Fièvre élevée")),
            refuses(
                "a constraint's message with accents",
                mapOf("motif" to "Fièvre 40"), "CONSTRAINT motif: Lettres seulement : pas de chiffres ni d'émojis [Fièvre 40]",
            ),
            // ---------- not text XML can hold ----------
            refuses(
                "a control character XML 1.0 can't hold",
                mapOf("comment" to "a\u0001b"), "INVALID comment: Invalid value: a character XML can't hold (U+0001) [a\u0001b]",
            ),
            refuses(
                "a character XML 1.0 can't hold in a choice too",
                mapOf("village" to "namur\u0000"),
                "INVALID village: Invalid value: a character XML can't hold (U+0000) [namur\u0000]",
            ),
        )
    }
}
