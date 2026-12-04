package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import com.bluesquare.iaso.NEW
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Choices as recent pyxform writes every list (see [Case]): in a secondary instance read by an itemset, filtered by
 * an earlier answer (`choice_filter`), or from a CSV attachment (`select_one_from_file`).
 */
@RunWith(Parameterized::class)
class ChoicesTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private val FACILITIES = mapOf("facilities" to "name,label\nchr_liege,CHR Liège\ncs_namur,CS Namur")

        private fun submission(region: String = "", district: String = "", symptoms: String = "", facility: String = "") =
            """<data id="facility_report" version="2026120301">""" +
                listOf("region" to region, "district" to district, "symptoms" to symptoms, "facility" to facility)
                    .joinToString("") { (name, value) -> if (value.isEmpty()) "<$name/>" else "<$name>$value</$name>" } +
                "</data>"

        /** a CSV as long as some real ones: `fs_1,Facility 1` ... `fs_10000,Facility 10000` */
        private val TEN_THOUSAND = mapOf(
            "facilities" to "name,label\n" + (1..10_000).joinToString("\n") { "fs_$it,Facility $it" },
        )

        private fun case(
            name: String,
            answers: String,
            expected: String? = null,
            refused: String? = null,
            bug: String? = null,
            csvs: Map<String, String> = FACILITIES,
        ) = Case(
            name, "form_choices.xml", NEW, answers, csvs = csvs, expected = expected, refused = listOfNotNull(refused),
            bug = bug,
        )


        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            // ---------- a list in a secondary instance ----------
            case("a choice of the list", """{"region": "wallonia"}""", expected = submission(region = "wallonia")),
            case(
                "a choice the list doesn't have", """{"region": "atlantis"}""",
                refused = "UNKNOWN_CHOICE region: Unknown choice(s): atlantis; choices: wallonia, flanders [atlantis]",
            ),
            case(
                "a choice by its label isn't the choice", """{"region": "Wallonie"}""",
                refused = "UNKNOWN_CHOICE region: Unknown choice(s): Wallonie; did you mean: wallonia? [Wallonie]",
            ),
            case(
                "a misspelt choice: the closest names suggested", """{"region": "walonia"}""",
                refused = "UNKNOWN_CHOICE region: Unknown choice(s): walonia; did you mean: wallonia? [walonia]",
            ),
            // ---------- select_multiple ----------
            case("several choices of the list", """{"symptoms": "fever cough"}""", expected = submission(symptoms = "fever cough")),
            case(
                "one choice of several the list doesn't have", """{"symptoms": "fever headache"}""",
                refused = "UNKNOWN_CHOICE symptoms: Unknown choice(s): headache; choices: fever, cough [fever headache]",
            ),
            // ---------- a cascade: choice_filter ----------
            case(
                "a district of the region chosen", """{"region": "wallonia", "district": "namur"}""",
                expected = submission(region = "wallonia", district = "namur"),
            ),
            case(
                "a district of another region: the choices of the region chosen", """{"region": "wallonia", "district": "ghent"}""",
                refused = "UNKNOWN_CHOICE district: Unknown choice(s): ghent; choices: liege, namur [ghent]",
            ),
            // ---------- select_one_from_file ----------
            case(
                "a choice of the CSV", """{"facility": "cs_namur"}""", expected = submission(facility = "cs_namur"),
            ),
            case(
                "a list of 10 000: the first 10 choices, the list said truncated", """{"facility": "chu_mons"}""",
                csvs = TEN_THOUSAND,
                refused = "UNKNOWN_CHOICE facility: Unknown choice(s): chu_mons; choices (first 10 of 10000): " +
                    (1..10).joinToString(", ") { "fs_$it" } + ", ... [chu_mons]",
            ),
            case(
                "a list of 10 000: the choice whose label was given", """{"facility": "Facility 4242"}""",
                csvs = TEN_THOUSAND,
                refused = "UNKNOWN_CHOICE facility: Unknown choice(s): Facility 4242; did you mean: fs_4242? [Facility 4242]",
            ),
            case(
                "a choice the CSV doesn't have", """{"facility": "chu_mons"}""",
                refused = "UNKNOWN_CHOICE facility: Unknown choice(s): chu_mons; choices: chr_liege, cs_namur [chu_mons]",
            ),
        )
    }
}
