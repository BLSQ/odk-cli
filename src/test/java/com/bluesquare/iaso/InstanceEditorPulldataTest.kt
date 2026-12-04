package com.bluesquare.iaso

import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** `pulldata()` (see [Case]) from the CSV attachments given by name (`-c countries=countries.csv`), as pyxform writes it. */
@RunWith(Parameterized::class)
class InstanceEditorPulldataTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private val COUNTRIES = mapOf("countries" to "code,name\nBE,Belgium\nFR,France")
        private const val BELGIUM =
            """<data id="country_lookup" version="2026120301">
                 <code>BE</code><country>Belgium</country><meta><instanceID>uuid:belgium</instanceID></meta>
               </data>"""

        private fun lookup(code: String, country: String) =
            """<data id="country_lookup" version="2026120301">
                 <code>$code</code><country>$country</country><meta><instanceID>{uuid}</instanceID></meta>
               </data>"""

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            Case(
                "new looks the answer up in the CSV",
                "form_pulldata.xml", NEW, """{"code": "BE"}""", csvs = COUNTRIES,
                expected = lookup("BE", "Belgium"),
            ),
            Case(
                "edit looks it up again",
                "form_pulldata.xml", BELGIUM, """{"code": "FR"}""", csvs = COUNTRIES,
                expected = BELGIUM.replace("BE", "FR").replace("Belgium", "France"),
            ),
            Case(
                "nothing found: empty",
                "form_pulldata.xml", NEW, """{"code": "XX"}""", csvs = COUNTRIES,
                expected = lookup("XX", ""),
            ),
            Case(
                "a CSV by its file name, not the name pulldata() uses: empty",
                "form_pulldata.xml", NEW, """{"code": "BE"}""",
                csvs = mapOf("countries.csv" to COUNTRIES.getValue("countries")),
                expected = lookup("BE", ""),
            ),
            Case(
                "a CSV ending with a newline",
                "form_pulldata.xml", NEW, """{"code": "FR"}""",
                csvs = mapOf("countries" to "code,name\nBE,Belgium\nFR,France\n"),
                // the blank form's empty key once matched the empty line after the last newline, then crashed
                expected = lookup("FR", "France"),
            ),
            Case(
                "a CSV with Windows line endings and blank lines",
                "form_pulldata.xml", NEW, """{"code": "FR"}""",
                csvs = mapOf("countries" to "code,name\r\nBE,Belgium\r\n\r\nFR,France\r\n"),
                expected = lookup("FR", "France"),
            ),
            Case(
                "an empty key finds the row whose key is empty, not a blank line",
                "form_pulldata.xml", NEW, """{}""",
                csvs = mapOf("countries" to "code,name\nBE,Belgium\n\n,Unknown\n"),
                expected = lookup("", "Unknown"),
            ),
            Case(
                "the header isn't a row",
                "form_pulldata.xml", NEW, """{"code": "code"}""", csvs = COUNTRIES,
                expected = lookup("code", ""),
            ),
            Case(
                "a row without the column looked up: empty",
                "form_pulldata.xml", NEW, """{"code": "FR"}""",
                csvs = mapOf("countries" to "code,name\nBE,Belgium\nFR"),
                expected = lookup("FR", ""),
            ),
        )
    }
}
