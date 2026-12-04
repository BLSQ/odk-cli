package com.bluesquare.iaso

import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * `new` (see [Case]): a blank form filled as Collect starts one - its defaults, `odk-instance-first-load` actions and
 * preloads, then the prefilled answers, then the answers, checked as in an edit. Prefilled answers on an edit too.
 */
@RunWith(Parameterized::class)
class InstanceEditorNewTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private const val VISIT =
            """<data id="visit_form" version="2026120301">
                 <start>{now}</start><visit_date>{today}</visit_date><greeting>hello</greeting><age>3</age>
                 <meta><instanceID>{uuid}</instanceID></meta>
               </data>"""
        private const val CARD =
            """<data id="card_visit" version="2026120301">
                 <card>CARD-0001</card><_visits>2</_visits><visit><number>3</number><age>3</age></visit>
               </data>"""

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            Case(
                "what needs a phone, a start-geopoint (odk:setgeopoint) and an image in a label: the form loads, no location",
                "form_media.xml", NEW, """{"name": "Zoé"}""",
                expected = """<data id="media_form" version="2026120401"><start_location/><name>Zoé</name></data>""",
            ),
            Case(
                "an external XML instance (jr://file/villages.xml) odk_cli isn't given: the form loads all the same",
                "form_external_instance.xml", NEW, """{"age": "3"}""",
                expected = """<data id="person_form" version="2026120301">
                                <name/><age>3</age><meta><instanceID>{uuid}</instanceID></meta>
                              </data>""",
            ),
            // ---------- defaults ----------
            Case(
                "the defaults, today() of odk-instance-first-load and the preloads, then the answers",
                "form_defaults.xml", NEW, """{"age": "3"}""",
                expected = VISIT,
            ),
            Case(
                "an answer replaces a default",
                "form_defaults.xml", NEW, """{"visit_date": "2026-08-15", "age": "3"}""",
                expected = VISIT.replace("{today}", "2026-08-15"),
            ),
            Case(
                "answers are checked as in an edit",
                "form_defaults.xml", NEW, """{"greeting": "hi"}""",
                refused = listOf("REQUIRED age: Answer is required"),
            ),
            Case(
                "a prefilled null clears a default",
                "form_defaults.xml", NEW, """{"age": "3"}""",
                prefilled = """{"greeting": null}""",
                expected = VISIT.replace("<greeting>hello</greeting>", "<greeting/>"),
            ),
            Case(
                "a prefilled value not of the question's type is kept as text, as the phone does",
                "form_defaults.xml", NEW, """{"age": "3"}""",
                prefilled = """{"visit_date": "not a date"}""",
                expected = VISIT.replace("{today}", "not a date"),
            ),

            // ---------- prefill ----------
            Case(
                "prefilled answers go to read-only questions and calculates (_name), what depends on them follows",
                "form_prefill.xml", NEW, """{"visit/age": "3"}""",
                prefilled = """{"card": "CARD-0001", "visits": "2", "not_in_the_form": "x"}""",
                expected = CARD,
            ),
            Case(
                "a prefilled answer goes to the first element of that name, at any depth",
                "form_prefill.xml", NEW, """{}""",
                prefilled = """{"card": "CARD-0001", "visits": "2", "age": "3"}""",
                expected = CARD,
            ),
            Case(
                "a read-only question can be prefilled, not answered",
                "form_prefill.xml", NEW, """{"card": "CARD-0001"}""",
                // and not REQUIRED as well: a question already refused isn't reported twice
                refused = listOf("READ_ONLY card: Read only [CARD-0001]"),
            ),
            Case(
                "a name only in the template of a repeat is ignored",
                "form_repeat.xml", NEW, """{}""",
                prefilled = """{"name": "Belgium"}""",
                expected = """<data id="children_form" version="2026120301"><count>0</count></data>""",
            ),
            Case(
                "an edit takes prefilled answers too, set again before the answers",
                "form_prefill.xml", CARD, """{"visit/age": "4"}""",
                prefilled = """{"visits": "5"}""",
                expected = CARD.replace("<_visits>2", "<_visits>5").replace("<number>3", "<number>6")
                    .replace("<age>3", "<age>4"),
            ),
        )
    }
}
