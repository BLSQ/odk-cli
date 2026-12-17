package com.bluesquare.iaso

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

/**
 * The command line as IASO calls it, one call per row: the arguments, the exit code, the XML on stdout, the JSON on
 * stderr (see [CliCaseTest]).
 */
@RunWith(Parameterized::class)
class MainTest(case: CliCase) : CliCaseTest(case) {

    companion object {
        private const val BASIC =
            """<data id="person_form" version="2026120301" iasoInstance="42">
                 <name>Alice</name><age>30</age><meta><instanceID>uuid:alice</instanceID></meta>
               </data>"""
        private const val CONSTRAINT =
            """<data id="census_form" version="2026120301"><population>5</population><adults>2</adults></data>"""
        private const val CONSTRAINT_BROKEN =
            """<data id="census_form" version="2026120301"><population>5</population><adults>9</adults></data>"""
        private const val CARD =
            """<data id="card_visit" version="2026120301">
                 <card>CARD-0001</card><_visits>2</_visits><visit><number>3</number><age>3</age></visit>
               </data>"""
        private const val ADULTS_WARNING =
            """{"warnings": [{"code": "CONSTRAINT", "path": "adults", "message": "More adults than people", "answer": "9"}]}"""

        private fun keeping(flag: String) = CliCase(
            "edit $flag: the problems already saved are warnings on stderr",
            listOf("edit", "-x", "res:form_constraint.xml", "-i", "tmp:broken.xml", "-a", """{"population": "6"}""", flag),
            0, files = mapOf("broken.xml" to CONSTRAINT_BROKEN),
            stdout = CONSTRAINT_BROKEN.replace("<population>5", "<population>6"),
            stderr = ADULTS_WARNING,
        )

        private fun error(message: String) = JSONObject().put("error", message).toString()

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<CliCase> = listOf(
            // ---------- edit ----------
            CliCase(
                "edit prints the edited submission, nothing on stderr",
                listOf("edit", "-x", "res:form_basic.xml", "-i", "tmp:saved.xml", "-a", """{"age": "31"}"""),
                0, files = mapOf("saved.xml" to BASIC),
                stdout = BASIC.replace("<age>30", "<age>31"),
            ),
            CliCase(
                "edit refused: every problem as JSON on stderr, nothing on stdout",
                listOf(
                    "edit", "--xform", "res:form_constraint.xml", "--instance", "tmp:saved.xml",
                    "--answers", """{"adults": "9", "population": "many"}""",
                ),
                1, files = mapOf("saved.xml" to CONSTRAINT),
                stderr = """{"refused": true, "errors": [
                    {"code": "INVALID", "path": "population", "message": "Invalid value", "answer": "many"},
                    {"code": "CONSTRAINT", "path": "adults", "message": "More adults than people", "answer": "9"}
                ]}""",
            ),
            CliCase(
                "the answers on stderr in UTF-8, whatever the locale",
                listOf("edit", "-x", "res:form_basic.xml", "-i", "tmp:saved.xml", "-af", "tmp:answers.json"),
                1, files = mapOf("saved.xml" to BASIC, "answers.json" to """{"age": "trente ans, Liège 👍"}"""),
                stderr = """{"refused": true, "errors": [
                    {"code": "INVALID", "path": "age", "message": "Invalid value", "answer": "trente ans, Liège 👍"}
                ]}""",
            ),
            CliCase(
                "edit: a problem already saved refuses",
                listOf("edit", "-x", "res:form_constraint.xml", "-i", "tmp:broken.xml", "-a", """{"population": "6"}"""),
                1, files = mapOf("broken.xml" to CONSTRAINT_BROKEN),
                stderr = """{"refused": true, "errors": [
                    {"code": "CONSTRAINT", "path": "adults", "message": "More adults than people", "answer": "9"}
                ]}""",
            ),
            keeping("-k"),
            keeping("--keep-existing-problems"),
            CliCase(
                "an unknown choice: the suggestions and the first choices offered as JSON too",
                listOf("new", "-x", "res:form_select.xml", "-a", """{"facility": "hopital"}"""),
                1,
                stderr = """{"refused": true, "errors": [{
                    "code": "UNKNOWN_CHOICE", "path": "facility", "answer": "hopital",
                    "message": "Unknown choice(s): hopital; did you mean: hospital?",
                    "suggestions": ["hospital"], "choices": ["health centre", "hospital"],
                    "choices_count": 2, "choices_truncated": false
                }]}""",
            ),
            CliCase(
                "edit -k without problems: nothing on stderr",
                listOf("edit", "-x", "res:form_constraint.xml", "-i", "tmp:saved.xml", "-a", """{"population": "6"}""", "-k"),
                0, files = mapOf("saved.xml" to CONSTRAINT),
                stdout = CONSTRAINT.replace("<population>5", "<population>6"),
            ),
            CliCase(
                "edit takes prefilled answers",
                listOf("edit", "-x", "res:form_prefill.xml", "-i", "tmp:saved.xml", "-a", """{"visit/age": "4"}""", "-p", """{"visits": "5"}"""),
                0, files = mapOf("saved.xml" to CARD),
                stdout = CARD.replace("<_visits>2", "<_visits>5").replace("<number>3", "<number>6").replace("<age>3", "<age>4"),
            ),

            // ---------- new ----------
            CliCase(
                "new prints a new submission, prefilled then answered",
                listOf("new", "-x", "res:form_prefill.xml", "-p", """{"card": "CARD-0001", "visits": "2"}""", "-a", """{"visit/age": "3"}"""),
                0, stdout = CARD,
            ),
            CliCase(
                "new: no --instance, no prefilled answers needed",
                listOf("new", "-x", "res:form_basic.xml", "-a", """{"age": "3"}"""),
                0, stdout = """<data id="person_form" version="2026120301"><name/><age>3</age><meta><instanceID>{uuid}</instanceID></meta></data>""",
            ),
            CliCase(
                "answers and prefilled answers from files, the file wins over -a",
                listOf(
                    "new", "-x", "res:form_prefill.xml", "-pf", "tmp:prefilled.json", "--answers-file", "tmp:answers.json",
                    "-a", """{"visit/age": "5"}""",
                ),
                0, files = mapOf("prefilled.json" to """{"card": "CARD-0001", "visits": "2"}""", "answers.json" to """{"visit/age": "3"}"""),
                stdout = CARD,
            ),
            CliCase(
                "a CSV attachment for pulldata()",
                listOf("new", "-x", "res:form_pulldata.xml", "-a", """{"code": "FR"}""", "-c", "countries=tmp:countries.csv"),
                0, files = mapOf("countries.csv" to "code,name\nBE,Belgium\nFR,France"),
                stdout = """<data id="country_lookup" version="2026120301">
                              <code>FR</code><country>France</country><meta><instanceID>{uuid}</instanceID></meta>
                            </data>""",
            ),
            CliCase(
                "a CSV whose path has a comma",
                listOf("new", "-x", "res:form_pulldata.xml", "-a", """{"code": "FR"}""", "-c", "countries=tmp:BE,FR.csv"),
                0, files = mapOf("BE,FR.csv" to "code,name\nBE,Belgium\nFR,France"),
                stdout = """<data id="country_lookup" version="2026120301">
                              <code>FR</code><country>France</country><meta><instanceID>{uuid}</instanceID></meta>
                            </data>""",
            ),
            CliCase(
                "a CSV attachment for a form without pulldata()",
                listOf("new", "-x", "res:form_basic.xml", "-a", """{"age": "3"}""", "-c", "countries=tmp:countries.csv"),
                0, files = mapOf("countries.csv" to "code,name\nBE,Belgium"),
                stdout = """<data id="person_form" version="2026120301"><name/><age>3</age><meta><instanceID>{uuid}</instanceID></meta></data>""",
            ),

            CliCase(
                "new: a non-ASCII answer in -a, without a locale (LC_ALL=C)",
                listOf("new", "-x", "res:form_basic.xml", "-a", """{"name": "Santé"}"""),
                0,
                stdout = """<data id="person_form" version="2026120301"><name>Santé</name><age/><meta><instanceID>{uuid}</instanceID></meta></data>""",
                bug = "Sant�� saved: without a locale the JVM and the native binary decode the arguments as ASCII; -af is fine",
            ),

            // ---------- fake ----------
            CliCase(
                "fake prints the submission, what was made up on stderr; no answers needed",
                listOf("fake", "-x", "res:form_basic.xml", "--seed", "1"),
                0,
                stdout = """<data id="person_form" version="2026120301">
                              <name>Joseph Moreau</name><age>4</age><meta><instanceID>{uuid}</instanceID></meta>
                            </data>""",
                stderr = """{"seed": 1, "generated": 2, "given": 0, "skipped": []}""",
            ),

            // ---------- arguments ----------
            CliCase("no --xform", listOf("new", "-a", "{}"), 1, stderr = error("--xform is required")),
            CliCase("fake: no --xform", listOf("fake", "--seed", "1"), 1, stderr = error("--xform is required")),
            CliCase(
                "edit without --instance",
                listOf("edit", "-x", "res:form_basic.xml", "-a", "{}"), 1, stderr = error("--instance is required"),
            ),
            CliCase(
                "no answers",
                listOf("new", "-x", "res:form_basic.xml"), 1, stderr = error("--answers or --answers-file is required"),
            ),
            CliCase(
                "a --csv not name=path",
                listOf("new", "-x", "res:form_basic.xml", "-a", "{}", "-c", "countries.csv"),
                1, stderr = error("--csv expects name=path, got countries.csv"),
            ),
            CliCase(
                "answers that aren't a JSON object",
                listOf("new", "-x", "res:form_basic.xml", "-a", "[]"),
                1, stderr = error("A JSONObject text must begin with '{' at 1 [character 2 line 1]"),
            ),
            CliCase(
                "a file that doesn't exist",
                listOf("edit", "-x", "res:form_basic.xml", "-i", "tmp:missing.xml", "-a", "{}"),
                1, stderr = error("{tmp}/missing.xml (No such file or directory)"),
            ),
            CliCase(
                "an unknown option",
                listOf("new", "-x", "res:form_basic.xml", "-a", "{}", "--unknown"),
                1, stderr = error("Was passed main parameter '--unknown' but no main parameter was defined in your arg class"),
            ),
            CliCase(
                "a form that isn't XML",
                listOf("new", "-x", "tmp:form.xml", "-a", "{}"),
                1, files = mapOf("form.xml" to "<h:html>"),
                // only the JSON: not the XML parser's own `[Fatal Error] ...` line before it
                stderr = error(">> XML is invalid."),
            ),
            CliCase(
                "a form whose XML uses a namespace prefix it doesn't declare (h:html without xmlns:h)",
                listOf("new", "-x", "tmp:form.xml", "-a", "{}"),
                1, files = mapOf("form.xml" to "<h:html><h:head/><h:body/></h:html>"),
                stderr = error(">> XML is invalid."),
            ),
        )

    }
}

/** Without `edit` or `new`: the entity workflow validator of the original command line. */
class MainEntityWorkflowValidatorTest {

    private fun java(vararg args: String): Pair<Int, String> =
        odkCli(args.toList()).let { (exitCode, stdout, stderr) -> exitCode to stdout + stderr }

    @Test
    fun `a workflow file is validated`() {
        val yaml = File(MainEntityWorkflowValidatorTest::class.java.getResource("/test.yaml")!!.toURI()).path
        assertEquals(0, java("-f", yaml).first)
    }

    @Test
    fun `no arguments, the usage`() {
        val (exitCode, output) = java()
        assertEquals(1, exitCode)
        assertTrue(output, output.contains("--yaml-file"))
    }
}

/** `version` / `--version`: what the binary was built from (ODK_CLI_VERSION / ODK_CLI_COMMIT, see build.gradle). */
class MainVersionTest {

    private val expected = JSONObject().put("version", BuildInfo.VERSION).put("commit", BuildInfo.COMMIT)

    private fun assertPrintsTheVersion(command: String) {
        val (exitCode, stdout, stderr) = odkCli(listOf(command))
        assertEquals("exit code, stderr: $stderr", 0, exitCode)
        assertEquals(expected.toString(), JSONObject(stdout).toString())
        assertEquals("", stderr)
    }

    @Test
    fun `version prints the version and the commit`() = assertPrintsTheVersion("version")

    @Test
    fun `--version too`() = assertPrintsTheVersion("--version")
}

/**
 * Outside UTC, as on a server set to its country's time zone: the native binary printed Joda-Time's
 * `Resource not found: "org/joda/time/tz/data/ZoneInfoMap"` on stderr at the first `now()` (its zone data was not in
 * the image), so stderr was no longer the JSON IASO reads. Not a [CliCase]: it runs in another time zone than UTC,
 * and the hour it expects is only known when it runs.
 */
class MainTimeZoneTest {

    @Test
    fun `now() outside UTC, nothing on stderr and the local hour`() {
        val zone = java.time.ZoneId.of("Africa/Kinshasa")
        fun hour() = "%02d".format(java.time.ZonedDateTime.now(zone).hour)
        val before = hour()
        val form = File(MainTimeZoneTest::class.java.getResource("/form_now_timezone.xml")!!.toURI()).path
        val (exitCode, stdout, stderr) = odkCli(listOf("new", "-x", form, "-a", """{"name":"Ana"}"""), zone.id)
        val after = hour()
        assertEquals("exit code, stderr: $stderr", 0, exitCode)
        assertEquals("stderr", "", stderr)
        val hour = Regex("<now_hour>([^<]*)</now_hour>").find(stdout)?.groupValues?.get(1)
        assertTrue("now_hour $hour, the hour in $zone was $before then $after", hour == before || hour == after)
    }
}
