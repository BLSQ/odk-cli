package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import com.bluesquare.iaso.NEW
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * A form in several languages (see [Case]): odk_cli has no language chosen, the phone had one. Answers are choice
 * names, the same in every language; what comes from labels and messages is in the form's default language.
 */
@RunWith(Parameterized::class)
class LanguagesTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private fun submission(name: String, sex: String, sexLabel: String, age: String = "") =
            """<data id="patient_registration" version="2026120301">
                 <name>$name</name>${if (age.isEmpty()) "<age/>" else "<age>$age</age>"}<sex>$sex</sex>
                 <sex_label>$sexLabel</sex_label><meta><instanceName>$name ($sexLabel)</instanceName></meta>
               </data>"""

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            Case(
                "jr:choice-name() gives the label in the default language",
                "form_languages.xml", NEW, """{"name": "Zoé", "sex": "female"}""",
                expected = submission("Zoé", "female", "Femme"),
            ),
            Case(
                "an edit recomputes it in the default language, not the one the phone used",
                "form_languages.xml", submission("Zoé", "female", "Female"), """{"age": "30"}""",
                expected = submission("Zoé", "female", "Femme", age = "30"),
            ),
            Case(
                "a choice by its label in another language isn't the choice",
                "form_languages.xml", NEW, """{"name": "Zoé", "sex": "Female"}""",
                refused = listOf("UNKNOWN_CHOICE sex: Unknown choice(s): Female; did you mean: female? [Female]"),
            ),
            Case(
                "a choice by its translated label (an itemset's jr:itext): its name suggested, the label being far from it",
                "form_languages.xml", NEW, """{"name": "Zoé", "sex": "Homme"}""",
                refused = listOf("UNKNOWN_CHOICE sex: Unknown choice(s): Homme; did you mean: male? [Homme]"),
            ),
            Case(
                "a constraint's message in the default language",
                "form_languages.xml", NEW, """{"name": "Zoé", "age": "130"}""",
                refused = listOf("CONSTRAINT age: L'âge doit être inférieur à 120 ans [130]"),
            ),
            Case(
                "a required question's message in the default language",
                "form_languages.xml", NEW, """{"age": "30"}""",
                refused = listOf("REQUIRED name: Le nom est obligatoire"),
            ),
        )
    }
}
