package com.bluesquare.iaso

import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Repeats (see [Case]): the instances the answers name are created, as Collect's "Add" would, in `new` and in `edit`.
 * The forms: a repeat, one shown by a choice, one in another, both, one with a count.
 */
@RunWith(Parameterized::class)
class InstanceEditorRepeatsTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private const val TWO_CHILDREN =
            """<data id="children_form" version="2026120301">
                 <count>2</count>
                 <child><name>Luke</name><age>3</age></child><child><name>Leia 👍</name><age>3</age></child>
               </data>"""
        private const val BOB =
            """<data id="children_vaccines" version="2026120301"><child><name>Bob</name></child></data>"""

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            Case(
                "the problems in the order of the form, a repeat's 2nd instance included: before a question after it",
                "form_repeat_required.xml", NEW, """{"child/name": "Bob", "child[2]/age": "3", "visited": "maybe"}""",
                refused = listOf(
                    "REQUIRED child[2]/name: Answer is required",
                    "UNKNOWN_CHOICE visited: Unknown choice(s): maybe; choices: yes, no [maybe]",
                ),
            ),
            // ---------- a repeat: new ----------
            Case(
                "new creates the instances the answers name, what counts them follows",
                "form_repeat.xml", NEW, """{"child/name": "Bob", "child[2]/name": "Eve", "child[2]/age": "2"}""",
                expected = """<data id="children_form" version="2026120301">
                                <count>2</count>
                                <child><name>Bob</name><age/></child><child><name>Eve</name><age>2</age></child>
                              </data>""",
            ),
            Case(
                "the instances before the one named are created too, empty",
                "form_repeat.xml", NEW, """{"child[3]/name": "Max"}""",
                expected = """<data id="children_form" version="2026120301">
                                <count>3</count>
                                <child><name/><age/></child><child><name/><age/></child>
                                <child><name>Max</name><age/></child>
                              </data>""",
            ),
            Case(
                "new keeps none of the instance a blank form starts with when no answer names it",
                "form_repeat.xml", NEW, """{}""",
                expected = """<data id="children_form" version="2026120301"><count>0</count></data>""",
            ),

            // ---------- a repeat: edit ----------
            Case(
                "instances by 1-based index, no index is the first",
                "form_repeat.xml", TWO_CHILDREN, """{"child[2]/age": "4", "child/age": "5"}""",
                expected = TWO_CHILDREN.replace("<name>Luke</name><age>3", "<name>Luke</name><age>5")
                    .replace("<name>Leia 👍</name><age>3", "<name>Leia 👍</name><age>4"),
            ),
            Case(
                "an answer to the next instance adds it",
                "form_repeat.xml", TWO_CHILDREN, """{"child[3]/age": "1"}""",
                expected = TWO_CHILDREN.replace("<count>2", "<count>3")
                    .replace("</data>", "<child><name/><age>1</age></child></data>"),
            ),
            Case(
                "a question the repeat doesn't have",
                "form_repeat.xml", TWO_CHILDREN, """{"child[2]/weight": "1"}""",
                refused = listOf("UNKNOWN_QUESTION child[2]/weight: No such question in this submission [1]"),
            ),
            Case(
                "index 0 isn't an instance",
                "form_repeat.xml", TWO_CHILDREN, """{"child[0]/age": "1"}""",
                refused = listOf("UNKNOWN_QUESTION child[0]/age: No such question in this submission [1]"),
            ),

            // ---------- shown by a choice ----------
            Case(
                "a repeat shown by an answer given after its own",
                "form_repeat_relevant.xml", NEW, """{"child[2]/name": "Eve", "child/name": "Bob", "has_children": "yes"}""",
                expected = """<data id="children_if_any" version="2026120301">
                                <has_children>yes</has_children><child><name>Bob</name></child><child><name>Eve</name></child>
                              </data>""",
            ),
            Case(
                "a repeat not shown",
                "form_repeat_relevant.xml", NEW, """{"has_children": "no", "child/name": "Bob", "child[2]/name": "Eve"}""",
                refused = listOf(
                    "NOT_RELEVANT child/name: Not relevant [Bob]",
                    "UNKNOWN_QUESTION child[2]/name: No such question in this submission [Eve]",
                ),
            ),

            // ---------- in another ----------
            Case(
                "a repeat in a repeat",
                "form_repeat_nested.xml", NEW,
                """{"child/name": "Bob", "child/vaccine[2]/name": "polio", "child[2]/name": "Eve"}""",
                expected = """<data id="children_vaccines" version="2026120301">
                                <child><name>Bob</name><vaccine><name/></vaccine><vaccine><name>polio</name></vaccine></child>
                                <child><name>Eve</name></child>
                              </data>""",
            ),
            Case(
                "new keeps none of the inner instance a blank form starts with when no answer names it",
                "form_repeat_nested.xml", NEW, """{"child/name": "Bob"}""",
                expected = BOB,
            ),
            Case(
                "an edit adds instances to the outer and the inner repeat",
                "form_repeat_nested.xml", BOB, """{"child[2]/name": "Eve", "child/vaccine/name": "polio"}""",
                expected = """<data id="children_vaccines" version="2026120301">
                                <child><name>Bob</name><vaccine><name>polio</name></vaccine></child>
                                <child><name>Eve</name></child>
                              </data>""",
            ),

            // ---------- in another, each shown by a choice ----------
            Case(
                "new: an inner repeat shown by an answer in an outer one shown by another",
                "form_repeat_nested_relevant.xml", NEW,
                """{"child[2]/vaccine/name": "polio", "child[2]/vaccinated": "yes", "child/name": "Bob", "has_children": "yes"}""",
                expected = """<data id="children_vaccines_shown" version="2026120301">
                                <has_children>yes</has_children>
                                <child><name>Bob</name><vaccinated/></child>
                                <child><name/><vaccinated>yes</vaccinated><vaccine><name>polio</name></vaccine></child>
                              </data>""",
            ),
            Case(
                "edit: the same, from a submission without children",
                "form_repeat_nested_relevant.xml",
                """<data id="children_vaccines_shown" version="2026120301"><has_children>no</has_children></data>""",
                """{"child/vaccine/name": "polio", "child/vaccinated": "yes", "has_children": "yes"}""",
                expected = """<data id="children_vaccines_shown" version="2026120301">
                                <has_children>yes</has_children>
                                <child><name/><vaccinated>yes</vaccinated><vaccine><name>polio</name></vaccine></child>
                              </data>""",
            ),

            // ---------- with a count ----------
            Case(
                "a repeat with a count has the instances its count gives",
                "form_repeat_count.xml", NEW, """{"beds": "2", "bed[2]/size": "large"}""",
                expected = """<data id="beds_form" version="2026120301">
                                <beds>2</beds><bed><size/></bed><bed><size>large</size></bed>
                              </data>""",
            ),
            Case(
                "and keeps them when no answer names them",
                "form_repeat_count.xml", NEW, """{"beds": "1"}""",
                expected = """<data id="beds_form" version="2026120301"><beds>1</beds><bed><size/></bed></data>""",
            ),
            Case(
                "not more than its count",
                "form_repeat_count.xml", NEW, """{"beds": "2", "bed[3]/size": "small"}""",
                refused = listOf("UNKNOWN_QUESTION bed[3]/size: No such question in this submission [small]"),
            ),

            // ---------- with a count, in another: each inner repeat counted by its own instance ----------
            Case(
                "edit: each room keeps the beds its count gives, the 2nd room with fewer than its position",
                "form_repeat_nested_count.xml", rooms(listOf("small", "large"), listOf("small")), """{}""",
                expected = rooms(listOf("small", "large"), listOf("small")),
            ),
            Case(
                "edit: two rooms of one bed each",
                "form_repeat_nested_count.xml", rooms(listOf("small"), listOf("large")), """{}""",
                expected = rooms(listOf("small"), listOf("large")),
            ),
            Case(
                "edit: a count going down in the 1st room removes its beds beyond it",
                "form_repeat_nested_count.xml", rooms(listOf("small", "large"), listOf("small", "large")),
                """{"room/beds": "1"}""",
                expected = rooms(listOf("small"), listOf("small", "large")),
            ),
            Case(
                "edit: a count going down in the 2nd room removes its beds beyond it",
                "form_repeat_nested_count.xml", rooms(listOf("small", "large"), listOf("small", "large")),
                """{"room[2]/beds": "1"}""",
                expected = rooms(listOf("small", "large"), listOf("small")),
            ),
            Case(
                "edit: a count going up in the 2nd room adds its beds",
                "form_repeat_nested_count.xml", rooms(listOf("small"), listOf("large")),
                """{"room[2]/beds": "2", "room[2]/bed[2]/size": "small"}""",
                expected = rooms(listOf("small"), listOf("large", "small")),
            ),

            // ---------- odk-new-repeat actions: run for each instance added ----------
            Case(
                "new: odk-new-repeat actions run for each instance added; an absolute path is its own instance's",
                "form_repeat_new_event.xml", NEW, """{"visit/place": "Namur", "visit[2]/place": "Liege"}""",
                expected = VISITS.format("Namur", "Liege"),
            ),
            Case(
                "edit: for the instance added only, the saved ones kept",
                "form_repeat_new_event.xml",
                """<data id="visits_numbered" version="2026121001">
                     <visit><number>7</number><seen>1</seen><place>Namur</place></visit>
                   </data>""",
                """{"visit[2]/place": "Liege"}""",
                expected = VISITS.format("Namur", "Liege").replace("<number>1</number>", "<number>7</number>"),
            ),
        )

        /**
         * A submission of `form_repeat_new_event.xml` with two visits: numbered by position(..); count(/data/visit) is 1
         * in each, JavaRosa (Collect's engine) reading an absolute path in a repeat as its own instance's.
         */
        private const val VISITS = """<data id="visits_numbered" version="2026121001">""" +
            "<visit><number>1</number><seen>1</seen><place>%s</place></visit>" +
            "<visit><number>2</number><seen>1</seen><place>%s</place></visit></data>"

        /** A submission of `form_repeat_nested_count.xml`: one room per list, its count the number of beds. */
        private fun rooms(vararg beds: List<String>): String =
            """<data id="rooms_beds" version="2026121001">""" + beds.joinToString("") { sizes ->
                "<room><beds>${sizes.size}</beds>" + sizes.joinToString("") { "<bed><size>$it</size></bed>" } + "</room>"
            } + "</data>"
    }
}
