package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import com.bluesquare.iaso.NEW
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Relevance and requirement decided by other answers (see [Case]): a group hidden is left out of the submission with
 * its answers (as Collect sends it), a
 * required question only counts where shown, `required` as an expression, a repeat whose `jr:count` goes down.
 */
@RunWith(Parameterized::class)
class RelevanceTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private fun submission(
            hasChildren: String = "no", children: String = "",
            sex: String = "", pregnant: String = "", beds: String = "", bedSizes: List<String> = emptyList(),
        ) = """<data id="household_visit" version="2026120301">""" +
            "<has_children>$hasChildren</has_children>$children" +
            tag("sex", sex) + tag("pregnant", pregnant) + tag("beds", beds) +
            bedSizes.joinToString("") { "<bed>${tag("size", it)}</bed>" } + "</data>"

        private fun tag(name: String, value: String) = if (value.isEmpty()) "<$name/>" else "<$name>$value</$name>"

        private val WITH_CHILDREN = submission(
            hasChildren = "yes", children = "<children><child_count>2</child_count><youngest_age>3</youngest_age></children>",
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            // ---------- a group shown by an answer ----------
            Case(
                "a group hidden by an edit: left out, its answers with it",
                "form_relevance.xml", WITH_CHILDREN, """{"has_children": "no"}""",
                expected = submission(hasChildren = "no"),
            ),
            Case(
                "a required question in a hidden group isn't required",
                "form_relevance.xml", NEW, """{"has_children": "no"}""",
                expected = submission(hasChildren = "no"),
            ),
            Case(
                "a required question in a group shown is",
                "form_relevance.xml", NEW, """{"has_children": "yes", "children/child_count": "2"}""",
                refused = listOf("REQUIRED children/youngest_age: Answer is required"),
            ),
            Case(
                "a question of a hidden group can't be answered",
                "form_relevance.xml", NEW, """{"has_children": "no", "children/child_count": "2"}""",
                refused = listOf("NOT_RELEVANT children/child_count: Not relevant [2]"),
            ),
            Case(
                "a required question left empty: the form's own message (jr:requiredMsg)",
                "form_relevance.xml", NEW, """{"sex": "male"}""",
                refused = listOf("REQUIRED has_children: Dites s'il y a des enfants"),
            ),
            Case(
                "without a message of its own: the default one",
                "form_relevance.xml", NEW, """{"has_children": "yes", "children/child_count": "1"}""",
                refused = listOf("REQUIRED children/youngest_age: Answer is required"),
            ),
            // ---------- required as an expression ----------
            Case(
                "required when the expression is true",
                "form_relevance.xml", NEW, """{"has_children": "no", "sex": "female"}""",
                refused = listOf("REQUIRED pregnant: Answer is required"),
            ),
            Case(
                "not required when it is false",
                "form_relevance.xml", NEW, """{"has_children": "no", "sex": "male"}""",
                expected = submission(sex = "male"),
            ),
            Case(
                "an edit making it true refuses until answered",
                "form_relevance.xml", submission(sex = "male"), """{"sex": "female"}""",
                refused = listOf("REQUIRED pregnant: Answer is required"),
            ),
            // ---------- jr:count ----------
            Case(
                "a count going down: the instances beyond it removed, with their answers",
                "form_relevance.xml", submission(beds = "3", bedSizes = listOf("small", "medium", "large")),
                """{"beds": "1"}""",
                expected = submission(beds = "1", bedSizes = listOf("small")),
            ),
            Case(
                "a count of 0: no instance",
                "form_relevance.xml", submission(beds = "2", bedSizes = listOf("small", "large")), """{"beds": "0"}""",
                expected = submission(beds = "0"),
            ),
            Case(
                "a count cleared: no instance",
                "form_relevance.xml", submission(beds = "2", bedSizes = listOf("small", "large")), """{"beds": null}""",
                expected = submission(),
            ),
            Case(
                "a negative count: no instance",
                "form_relevance.xml", NEW, """{"has_children": "no", "beds": "-1"}""",
                expected = submission(beds = "-1"),
            ),
            Case(
                "a count going up: new empty instances after the saved ones",
                "form_relevance.xml", submission(beds = "1", bedSizes = listOf("small")), """{"beds": "3"}""",
                expected = submission(beds = "3", bedSizes = listOf("small", "", "")),
            ),
        )
    }
}
