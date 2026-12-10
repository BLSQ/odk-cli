package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Answers against the question's type (see [Case]): what each type takes, as what, and what it refuses as `INVALID`.
 * On an edit of a blank submission: `new` casts the same way, but writes any date as `{today}`, any datetime as `{now}`.
 */
@RunWith(Parameterized::class)
class TypesTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private val QUESTIONS = listOf(
            "count", "weight", "visit_date", "visit_time", "visited_at", "location", "comment",
            "photo", "signature", "document", "card", "consent",
        )

        /** the submission with this one answer, or none */
        private fun answered(question: String?, value: String = "") =
            """<data id="measures_form" version="2026120301">""" +
                QUESTIONS.joinToString("") { if (it == question) "<$it>$value</$it>" else "<$it/>" } + "</data>"

        private val BLANK = answered(null)

        private fun takes(question: String, answer: String, saved: String = answer) = Case(
            "$question takes \"$answer\"" + if (saved != answer) " as \"$saved\"" else "",
            "form_types.xml", BLANK, org.json.JSONObject().put(question, answer).toString(),
            expected = answered(question, saved),
        )

        private fun refuses(question: String, answer: String, why: String, bug: String? = null) = Case(
            "$question refuses \"$answer\": $why",
            "form_types.xml", BLANK, org.json.JSONObject().put(question, answer).toString(),
            refused = listOf("INVALID $question: Invalid value [$answer]"),
            bug = bug,
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            // ---------- integer ----------
            takes("count", "3"),
            takes("count", "-4"),
            refuses("count", "3.5", "a decimal"),
            refuses("count", "3.0", "a decimal, even a whole one"),
            refuses("count", "three", "text"),
            refuses("count", "1e3", "an exponent"),
            refuses("count", " 3", "spaces"),
            refuses("count", "99999999999", "beyond 32 bits"),
            // ---------- decimal ----------
            takes("weight", "2.5"),
            takes("weight", "3", "3.0"),
            takes("weight", "-0.25"),
            refuses("weight", "2,5", "a comma"),
            refuses("weight", "heavy", "text"),
            refuses("weight", "2.5.1", "two points"),
            refuses("weight", "NaN", "not a number"),
            refuses("weight", "Infinity", "not a number"),
            refuses("weight", "-Infinity", "not a number"),
            // ---------- date ----------
            takes("visit_date", "2025-06-15"),
            refuses("visit_date", "03/12/2026", "not ISO 8601"),
            refuses("visit_date", "2026-13-01", "no 13th month"),
            refuses("visit_date", "2026-02-30", "no 30 February"),
            refuses("visit_date", "today", "text"),
            // ---------- time ----------
            takes("visit_time", "10:30:00.000+01:00", "09:30:00.000Z"),
            takes("visit_time", "10:30", "10:30:00.000Z"),
            refuses("visit_time", "25:00", "no 25th hour"),
            refuses("visit_time", "10h30", "not ISO 8601"),
            // ---------- datetime ----------
            takes("visited_at", "2025-06-15T10:30:00.000+01:00", "2025-06-15T09:30:00.000Z"),
            takes("visited_at", "2025-06-15", "2025-06-15T00:00:00.000Z"),
            refuses("visited_at", "yesterday", "text"),
            refuses("visited_at", "2026-12-03T25:00:00", "no 25th hour"),
            // ---------- geopoint ----------
            takes("location", "50.85 4.35 0 0", "50.85 4.35 0.0 0.0"),
            takes("location", "50.85 4.35", "50.85 4.35 0.0 0.0"),
            refuses("location", "50.85,4.35", "commas"),
            refuses("location", "Brussels", "text"),
            refuses("location", "91 4.35 0 0", "a latitude beyond 90"),
            refuses("location", "-90.5 4.35", "a latitude beyond -90"),
            refuses("location", "50.85 181", "a longitude beyond 180"),
            refuses("location", "NaN 4.35", "a latitude not a number"),
            takes("location", "90 -180", "90.0 -180.0 0.0 0.0"),
            // ---------- text ----------
            takes("comment", "42"),
            takes("comment", "2025-06-15"),
            // ---------- image, signature, file: the file's name, the file itself sent apart ----------
            takes("photo", "1765432100000.jpg"),
            takes("signature", "1765432100001.png"),
            takes("document", "report.pdf"),
            refuses(
                "photo", "../1765432100000.jpg", "a path, not a file name of the submission",
                bug = "taken as is: Collect only writes the name of a file it attached",
            ),
            // ---------- barcode: the text scanned ----------
            takes("card", "CARD-0001"),
            // ---------- acknowledge: OK when ticked ----------
            takes("consent", "OK"),
            refuses("consent", "yes", "not OK", bug = "taken as is: Collect's acknowledge only writes OK"),
        )
    }
}
