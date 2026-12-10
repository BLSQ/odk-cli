package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import com.bluesquare.iaso.NEW
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Calculates where XPath arithmetic gives no number (see [Case]): an empty answer counts as NaN, a division by zero
 * gives Infinity or NaN. The engine, as Collect, saves NaN as empty but Infinity as `Infinity` - in a text calculate
 * and in a decimal one alike: what reads a submission's numbers must expect it. `coalesce()` guards the empty answers.
 *
 * A question with a calculation (XLSForm: a question type with a `calculation`) proposes a value the person can
 * change, but the answer given is replaced by the calculation when the form is validated: JavaRosa's
 * `FormDef.validate()`, which Collect runs when finalizing, answers each question again, and what depends on an answer
 * (the calculation) is computed again. A submission keeps the calculation's value, not the one typed.
 */
@RunWith(Parameterized::class)
class CalculatesTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private fun submission(received: String, consumed: String, vararg calculated: String) =
            """<data id="stock_count" version="2026120301">""" +
                listOf("received" to received, "consumed" to consumed).joinToString("") { tag(it.first, it.second) } +
                listOf("ratio", "ratio_decimal", "total_int", "total_guarded").zip(calculated.toList())
                    .joinToString("") { tag(it.first, it.second) } + "</data>"

        private fun tag(name: String, value: String) = if (value.isEmpty()) "<$name/>" else "<$name>$value</$name>"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            Case(
                "numbers: the calculates as expected",
                "form_calculate_nan.xml", NEW, """{"received": "4", "consumed": "1"}""",
                expected = submission("4", "1", "0.25", "0.25", "5", "5"),
            ),
            Case(
                "an answer empty: NaN, saved empty; coalesce() counts it as 0",
                "form_calculate_nan.xml", NEW, """{"received": "4"}""",
                expected = submission("4", "", "", "", "", "4"),
            ),
            Case(
                "a division by zero: Infinity, saved as such, in a decimal calculate too",
                "form_calculate_nan.xml", NEW, """{"received": "0", "consumed": "1"}""",
                expected = submission("0", "1", "Infinity", "Infinity", "1", "1"),
            ),
            Case(
                "zero divided by zero: NaN, saved empty",
                "form_calculate_nan.xml", NEW, """{"received": "0", "consumed": "0"}""",
                expected = submission("0", "0", "", "", "0", "0"),
            ),

            // ---------- a question with a calculation ----------
            Case(
                "a question with a calculation: the value proposed",
                "form_calculate_question.xml", NEW, """{"rooms": "3"}""",
                expected = BEDS_PROPOSED.format(3, 6),
            ),
            Case(
                "new: an answer to it is replaced by the calculation, as Collect's validation when finalizing",
                "form_calculate_question.xml", NEW, """{"rooms": "3", "beds": "5"}""",
                expected = BEDS_PROPOSED.format(3, 6),
            ),
            Case(
                "edit: the same, the answer replaced",
                "form_calculate_question.xml", BEDS_PROPOSED.format(3, 6), """{"beds": "5"}""",
                expected = BEDS_PROPOSED.format(3, 6),
            ),
            Case(
                "edit: what it is computed from answered, the calculation follows",
                "form_calculate_question.xml", BEDS_PROPOSED.format(3, 6), """{"rooms": "4"}""",
                expected = BEDS_PROPOSED.format(4, 8),
            ),
        )

        private const val BEDS_PROPOSED = """<data id="beds_proposed" version="2026121001"><rooms>%d</rooms><beds>%d</beds></data>"""
    }
}
