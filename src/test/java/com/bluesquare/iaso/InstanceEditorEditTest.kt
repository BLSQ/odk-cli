package com.bluesquare.iaso

import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * `edit` (see [Case]): the forms go from simple to less simple - basic, calculate, constraint, relevant,
 * not answerable; repeats are in [InstanceEditorRepeatsTest].
 */
@RunWith(Parameterized::class)
class InstanceEditorEditTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private const val BASIC =
            """<data id="person_form" version="2026120301" iasoInstance="42">
                 <name>Alice</name><age>30</age><meta><instanceID>uuid:alice</instanceID></meta>
               </data>"""
        private const val CALCULATE =
            """<data id="household_form" version="2026120301"><adults>2</adults><children>3</children><total>5</total></data>"""
        private const val CONSTRAINT =
            """<data id="census_form" version="2026120301"><population>5</population><adults>2</adults></data>"""
        // saved before the form had `adults <= population`
        private const val CONSTRAINT_BROKEN =
            """<data id="census_form" version="2026120301"><population>5</population><adults>9</adults></data>"""
        private const val VACCINATED =
            """<data id="vaccination_form" version="2026120301"><vaccinated>yes</vaccinated><reason/></data>"""
        private const val NOT_VACCINATED =
            """<data id="vaccination_form" version="2026120301"><vaccinated>no</vaccinated><reason>fear</reason></data>"""
        private const val SELECT =
            """<data id="symptoms_form" version="2026120301"><facility>hospital</facility><symptoms>fever</symptoms></data>"""
        private const val NOT_ANSWERABLE =
            """<data id="household_check" version="2026120301">
                 <start>2024-01-15T10:00:00.000+01:00</start><household><size>3</size></household><double>6</double>
                 <checked_on>2024-01-15</checked_on><meta><instanceID>uuid:house</instanceID></meta>
               </data>"""
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            // ---------- basic ----------
            Case(
                "an answer is set, everything else kept as saved",
                "form_basic.xml", BASIC, """{"age": "31"}""",
                expected = BASIC.replace("<age>30</age>", "<age>31</age>"),
            ),
            Case(
                "a number is taken as its text",
                "form_basic.xml", BASIC, """{"age": 31}""",
                expected = BASIC.replace("<age>30</age>", "<age>31</age>"),
            ),
            Case(
                "null clears an answer",
                "form_basic.xml", BASIC, """{"name": null}""",
                expected = BASIC.replace("<name>Alice</name>", "<name/>"),
            ),
            Case(
                "a value not of the question's type",
                "form_basic.xml", BASIC, """{"age": "thirty"}""",
                refused = listOf("INVALID age: Invalid value [thirty]"),
            ),
            Case(
                "a question the form doesn't have",
                "form_basic.xml", BASIC, """{"weight": "3"}""",
                refused = listOf("UNKNOWN_QUESTION weight: No such question in this submission [3]"),
            ),
            Case(
                "a submission of another form",
                "form_basic.xml", """<other id="household_survey"><a>1</a></other>""", """{"age": "31"}""",
                refused = listOf("INVALID_SUBMISSION -: The submission (<other>) isn't one of this form (<data>)"),
            ),
            Case(
                "a submission of another form with the same root",
                "form_basic.xml", BASIC.replace("id=\"person_form\"", "id=\"household_form\""), """{"age": "31"}""",
                refused = listOf("INVALID_SUBMISSION -: The submission (id household_form) isn't one of this form (id person_form)"),
            ),
            Case(
                "a submission of another version of the form",
                "form_basic.xml", BASIC.replace("version=\"2026120301\"", "version=\"2026110501\""), """{"age": "31"}""",
                expected = BASIC.replace("version=\"2026120301\"", "version=\"2026110501\"").replace("<age>30", "<age>31"),
            ),
            Case(
                "a submission without id is taken as one of this form, the id written",
                "form_basic.xml", BASIC.replace("id=\"person_form\" ", ""), """{"age": "31"}""",
                expected = BASIC.replace("<age>30", "<age>31"),
            ),
            Case(
                "a submission that isn't XML",
                "form_basic.xml", "not xml", """{"age": "31"}""",
                refused = listOf("INVALID_SUBMISSION -: The submission isn't valid XML: Document has no root element!"),
            ),
            Case(
                "a saved value not of its type is kept",
                "form_basic.xml", BASIC.replace("<age>30</age>", "<age>thirty</age>"), """{"name": "Bob"}""",
                expected = BASIC.replace("<age>30</age>", "<age>thirty</age>").replace("Alice", "Bob"),
            ),
            Case(
                "a saved value not of its type, answered: the answer replaces it",
                "form_basic.xml", BASIC.replace("<age>30</age>", "<age>thirty</age>"), """{"age": "31"}""",
                expected = BASIC.replace("<age>30</age>", "<age>31</age>"),
            ),
            Case(
                "a saved value not of its type, cleared: cleared",
                "form_basic.xml", BASIC.replace("<age>30</age>", "<age>thirty</age>"), """{"age": null}""",
                expected = BASIC.replace("<age>30</age>", "<age/>"),
            ),

            // ---------- calculate ----------
            Case(
                "a calculate is recomputed from the answers",
                "form_calculate.xml", CALCULATE, """{"adults": "4"}""",
                expected = CALCULATE.replace("<adults>2</adults>", "<adults>4</adults>").replace("5", "7"),
            ),
            Case(
                "a wrong calculate saved is recomputed",
                "form_calculate.xml", CALCULATE.replace("<total>5</total>", "<total>99</total>"), """{}""",
                expected = CALCULATE,
            ),
            Case(
                "a calculate saved not of its type is recomputed, not kept",
                "form_calculate.xml", CALCULATE.replace("<total>5</total>", "<total>lots</total>"), """{}""",
                expected = CALCULATE,
            ),
            Case(
                "a calculate can't be answered",
                "form_calculate.xml", CALCULATE, """{"total": "9"}""",
                refused = listOf("NOT_A_QUESTION total: Not a question: computed or metadata [9]"),
            ),

            // ---------- constraint and required ----------
            Case(
                "a constraint, with the form's message",
                "form_constraint.xml", CONSTRAINT, """{"adults": "9"}""",
                refused = listOf("CONSTRAINT adults: More adults than people [9]"),
            ),
            Case(
                "a constraint broken by the answer to another question",
                "form_constraint.xml", CONSTRAINT, """{"population": "1"}""",
                refused = listOf("CONSTRAINT adults: More adults than people [2]"),
            ),
            Case(
                "a constraint without a message of its own",
                "form_constraint.xml", CONSTRAINT, """{"population": "0"}""",
                refused = listOf(
                    "CONSTRAINT population: Answer is violating a constraint [0]",
                    "CONSTRAINT adults: More adults than people [2]",
                ),
            ),
            Case(
                "a required question cleared",
                "form_constraint.xml", CONSTRAINT, """{"population": null}""",
                refused = listOf(
                    "REQUIRED population: Answer is required",
                    "CONSTRAINT adults: More adults than people [2]",
                ),
            ),
            Case(
                "every problem at once, in the order of the form",
                "form_constraint.xml", CONSTRAINT, """{"adults": "9", "population": "many"}""",
                refused = listOf(
                    "INVALID population: Invalid value [many]",
                    "CONSTRAINT adults: More adults than people [9]",
                ),
            ),
            Case(
                "a problem already saved refuses the edit of another question",
                "form_constraint.xml", CONSTRAINT_BROKEN, """{"population": "6"}""",
                refused = listOf("CONSTRAINT adults: More adults than people [9]"),
            ),
            Case(
                "a problem already saved, kept: a warning",
                "form_constraint.xml", CONSTRAINT_BROKEN, """{"population": "6"}""",
                keepExistingProblems = true,
                expected = CONSTRAINT_BROKEN.replace("<population>5</population>", "<population>6</population>"),
                warnings = listOf("CONSTRAINT adults: More adults than people [9]"),
            ),
            Case(
                "a problem already saved, kept: fixed by the answer, no warning",
                "form_constraint.xml", CONSTRAINT_BROKEN, """{"adults": "2"}""",
                keepExistingProblems = true,
                expected = CONSTRAINT,
            ),
            Case(
                "a problem already saved, kept: the question answered must be right",
                "form_constraint.xml", CONSTRAINT_BROKEN, """{"adults": "8"}""",
                keepExistingProblems = true,
                refused = listOf("CONSTRAINT adults: More adults than people [8]"),
            ),
            Case(
                "a problem already saved, kept: a new problem still refuses",
                "form_constraint.xml", CONSTRAINT_BROKEN, """{"population": null}""",
                keepExistingProblems = true,
                refused = listOf("REQUIRED population: Answer is required"),
            ),

            // ---------- relevant ----------
            Case(
                "a question shown by another answer of the same edit",
                "form_relevant.xml", VACCINATED, """{"reason": "fear", "vaccinated": "no"}""",
                expected = NOT_VACCINATED,
            ),
            Case(
                "a question not shown can't be answered",
                "form_relevant.xml", VACCINATED, """{"reason": "fear"}""",
                refused = listOf("NOT_RELEVANT reason: Not relevant [fear]"),
            ),
            Case(
                "a question no longer shown is removed",
                "form_relevant.xml", NOT_VACCINATED, """{"vaccinated": "yes"}""",
                expected = """<data id="vaccination_form" version="2026120301"><vaccinated>yes</vaccinated></data>""",
            ),
            Case(
                "a choice the question doesn't have",
                "form_relevant.xml", VACCINATED, """{"vaccinated": "maybe"}""",
                refused = listOf("UNKNOWN_CHOICE vaccinated: Unknown choice(s): maybe; choices: yes, no [maybe]"),
            ),
            Case(
                "a select_one takes one choice",
                "form_relevant.xml", VACCINATED, """{"vaccinated": "yes no"}""",
                refused = listOf("UNKNOWN_CHOICE vaccinated: Unknown choice(s): yes no; choices: yes, no [yes no]"),
            ),
            Case(
                "a select_one choice whose name has a space (pyxform allows it, not in a select_multiple)",
                "form_select.xml", SELECT, """{"facility": "health centre"}""",
                expected = SELECT.replace("<facility>hospital", "<facility>health centre"),
            ),
            Case(
                "a select_one choice name is the whole value, not one of its words",
                "form_select.xml", SELECT, """{"facility": "health"}""",
                refused = listOf("UNKNOWN_CHOICE facility: Unknown choice(s): health; choices: health centre, hospital [health]"),
            ),
            Case(
                "a select_multiple takes several choices, separated by spaces",
                "form_select.xml", SELECT, """{"symptoms": "fever cough"}""",
                expected = SELECT.replace("<symptoms>fever", "<symptoms>fever cough"),
            ),
            Case(
                "a select_multiple's extra spaces aren't an empty choice: saved with one space, as Collect writes it",
                "form_select.xml", SELECT, """{"symptoms": " fever  cough "}""",
                expected = SELECT.replace("<symptoms>fever", "<symptoms>fever cough"),
            ),
            Case(
                "each choice of a select_multiple is checked",
                "form_select.xml", SELECT, """{"symptoms": "fever rash"}""",
                refused = listOf("UNKNOWN_CHOICE symptoms: Unknown choice(s): rash; choices: fever, cough [fever rash]"),
            ),

            // ---------- what can't be answered ----------
            *listOf("start", "household", "double", "meta/instanceID").map { path ->
                Case(
                    "$path isn't a question",
                    "form_not_answerable.xml", NOT_ANSWERABLE, """{"$path": "1"}""",
                    refused = listOf("NOT_A_QUESTION $path: Not a question: computed or metadata [1]"),
                )
            }.toTypedArray(),
            Case(
                "a read-only question",
                "form_not_answerable.xml", NOT_ANSWERABLE, """{"checked_on": "2024-02-01"}""",
                refused = listOf("READ_ONLY checked_on: Read only [2024-02-01]"),
            ),
            Case(
                "prefilled answers go to read-only questions, a value not of the type kept as text",
                "form_not_answerable.xml", NOT_ANSWERABLE, """{"household/size": "4"}""",
                prefilled = """{"checked_on": "not a date"}""",
                expected = NOT_ANSWERABLE.replace("<size>3</size>", "<size>4</size>").replace("<double>6", "<double>8")
                    .replace("<checked_on>2024-01-15", "<checked_on>not a date"),
            ),

            // ---------- actions ----------
            Case(
                "odk-instance-load actions run, not the first-load ones, as Collect opening a saved form",
                "form_load_events.xml",
                """<data id="followup_form" version="2026120301">
                     <name>Alice</name><loaded_by/><first_loaded_by>saved on the phone</first_loaded_by>
                     <meta><instanceID>uuid:5c1e7a2b-0001</instanceID></meta>
                   </data>""",
                """{"name": "Bob"}""",
                expected = """<data id="followup_form" version="2026120301">
                     <name>Bob</name><loaded_by>every load</loaded_by><first_loaded_by>saved on the phone</first_loaded_by>
                     <meta><instanceID>uuid:5c1e7a2b-0001</instanceID></meta>
                   </data>""",
            ),
            Case(
                "new: a trigger (setvalue on xforms-value-changed) sets its question when the triggering one is answered",
                "form_value_changed.xml", NEW, """{"arrival": "2026-03-02", "departure": "2026-03-05"}""",
                expected = STAY.format("2026-03-02", "2026-03-05", 3),
            ),
            Case(
                "edit: the triggering answer changed, its question set again",
                "form_value_changed.xml", STAY.format("2026-03-02", "2026-03-05", 3), """{"departure": "2026-03-09"}""",
                expected = STAY.format("2026-03-02", "2026-03-09", 7),
            ),
            Case(
                "edit: another answer of its value changed, not the triggering one: its question kept, as in Collect",
                "form_value_changed.xml", STAY.format("2026-03-02", "2026-03-05", 3), """{"arrival": "2026-03-01"}""",
                expected = STAY.format("2026-03-01", "2026-03-05", 3),
            ),
            Case(
                "edit: the question a trigger sets can be answered, the trigger not run again",
                "form_value_changed.xml", STAY.format("2026-03-02", "2026-03-05", 3), """{"nights": "2"}""",
                expected = STAY.format("2026-03-02", "2026-03-05", 2),
            ),
        )

        private const val STAY =
            """<data id="stay_form" version="2026121001"><arrival>%s</arrival><departure>%s</departure><nights>%d</nights></data>"""
    }
}
