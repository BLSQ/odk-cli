package com.bluesquare.iaso

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory

/** In the `saved` column of a [Case]: no saved submission, `new` fills the blank form. */
val NEW: String? = null

/**
 * A case of `InstanceEditor`: a form of `src/test/resources`, a saved submission (`edit`) or [NEW], the answers, and
 * the response - the submission, or the problems that refuse it (`CODE path: message [answer refused]`).
 */
data class Case(
    val name: String,
    val form: String,
    val saved: String?,
    val answers: String,
    /**
     * the submission: compared on one line, without whitespace, namespace declarations or attribute order;
     * what changes on each `new` is written `{now}` (a `start`), `{today}`, `{uuid}`
     */
    val expected: String? = null,
    /** or the problems refusing it, in the order of the form */
    val refused: List<String> = emptyList(),
    val prefilled: String = "{}",
    /** the CSV attachments by the name `pulldata()` uses: `-c countries=countries.csv` */
    val csvs: Map<String, String> = emptyMap(),
    /** `--keep-existing-problems`: the problems already saved on questions not answered become `warnings` */
    val keepExistingProblems: Boolean = false,
    val warnings: List<String> = emptyList(),
    /** a known bug: the case is skipped, it should pass once fixed */
    val bug: String? = null,
) {
    override fun toString() = name
}

/**
 * Runs one [Case]: a subclass lists them with `@RunWith(Parameterized::class)` and `@Parameterized.Parameters`.
 * `InstanceEditor` is called in the test JVM, or, when [ODK_CLI_BINARY] is set, the native binary on the case's files
 * (`edit` or `new`, `-af`, `-pf`, `-c`, `-k`): same response expected, the refusal and the warnings read from stderr.
 */
abstract class EditorCaseTest(private val case: Case) {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun run() {
        recordCase(
            this, case.name,
            JSONObject()
                .put("form", case.form).put("saved", case.saved).put("answers", case.answers)
                .put("prefilled", case.prefilled).put("csvs", case.csvs).put("keepExistingProblems", case.keepExistingProblems)
                .put("expected", case.expected).put("refused", case.refused).put("warnings", case.warnings).put("bug", case.bug),
        )
        assumeTrue("known bug: ${case.bug}", case.bug == null || System.getenv("RUN_BUGS") != null)
        val (response, warnings) = if (ODK_CLI_BINARY == null) inProcess() else throughTheBinary()
        assertEquals(case.expected?.let(::canonical) ?: case.refused.joinToString("\n"), response)
        assertEquals("warnings", case.warnings, warnings)
    }

    /** The response (the canonical submission, or the refusal's lines) and the warnings' lines. */
    private fun inProcess(): Pair<String, List<String>> {
        val editor = InstanceEditor(case.csvs)
        val form = resource(case.form)
        val warnings = if (case.keepExistingProblems) mutableListOf<InstanceEditor.EditError>() else null
        val response = try {
            if (case.saved == null) {
                withPlaceholders(canonical(editor.new(form, JSONObject(case.prefilled), JSONObject(case.answers))))
            } else {
                canonical(
                    editor.edit(
                        form, case.saved.toByteArray(Charsets.UTF_8), JSONObject(case.answers),
                        JSONObject(case.prefilled), warnings,
                    )
                )
            }
        } catch (e: InstanceEditor.EditException) {
            e.errors.joinToString("\n") { line(it.toJson()) }
        }
        return response to warnings.orEmpty().map { line(it.toJson()) }
    }

    /** As [inProcess], from the binary's exit code, stdout and stderr; any other failure (`{"error"}`) fails the case. */
    private fun throughTheBinary(): Pair<String, List<String>> {
        fun file(name: String, content: String) = File(folder.root, name).apply { writeText(content) }.path
        val args = mutableListOf(
            if (case.saved == null) "new" else "edit",
            "-x", File(EditorCaseTest::class.java.getResource("/${case.form}")!!.toURI()).path,
            // files, not -a/-p: the native binary decodes its arguments as ASCII
            "-af", file("answers.json", case.answers),
            "-pf", file("prefilled.json", case.prefilled),
        )
        case.saved?.let { args += listOf("-i", file("saved.xml", it)) }
        case.csvs.forEach { (name, content) -> args += listOf("-c", "$name=${file("$name.csv", content)}") }
        if (case.keepExistingProblems) args += "-k"
        val (exitCode, stdout, stderr) = odkCli(args)
        val json = stderr.ifEmpty { "{}" }.let {
            try {
                JSONObject(it)
            } catch (e: org.json.JSONException) {
                throw AssertionError("odk_cli exit code $exitCode, stderr not JSON: $it", e)
            }
        }
        if (exitCode == 0) {
            val warnings = json.optJSONArray("warnings")?.map { line(it as JSONObject) }.orEmpty()
            val xml = canonical(stdout)
            return (if (case.saved == null) withPlaceholders(xml) else xml) to warnings
        }
        if (!json.optBoolean("refused")) throw AssertionError("odk_cli exit code $exitCode: $stderr")
        return json.getJSONArray("errors").joinToString("\n") { line(it as JSONObject) } to emptyList()
    }

    companion object {
        private val NOW = Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d+(Z|[+-]\d\d:\d\d)""")
        private val UUID = Regex("""uuid:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""")

        fun withPlaceholders(xml: String) = xml.replace(NOW, "{now}").replace(UUID, "{uuid}")
            .replace(LocalDate.now().toString(), "{today}")

        /**
         * An error as odk_cli prints it on stderr (`EditError.toJson`, also on the JVM), on one line:
         * `CODE path: message [answer]` - a null `path` or `answer` is left out of its JSON. The choice fields of an
         * `UNKNOWN_CHOICE` are checked against its message (see [checkChoiceFields]).
         */
        fun line(e: JSONObject): String {
            checkChoiceFields(e)
            val path = e.optString("path").ifEmpty { "-" }
            val answer = if (e.has("answer")) " [${e.getString("answer")}]" else ""
            return "${e.getString("code")} $path: ${e.getString("message")}$answer"
        }

        private val DID_YOU_MEAN = Regex("""; did you mean: (.+)\?$""")
        private val CHOICES = Regex("""; choices(?: \(first (\d+) of (\d+)\))?: (.+?)(, \.\.\.)?$""")

        /**
         * An `UNKNOWN_CHOICE`'s `suggestions`, `choices`, `choices_count` and `choices_truncated` say what its message
         * says (IASO reads the fields, a person the message); no other error has them.
         */
        private fun checkChoiceFields(e: JSONObject) {
            val code = e.getString("code")
            val fields = listOf("suggestions", "choices", "choices_count", "choices_truncated").filter(e::has)
            if (code != "UNKNOWN_CHOICE") {
                assertEquals("choice fields of a $code", emptyList<String>(), fields)
                return
            }
            val message = e.getString("message")
            val suggestions = DID_YOU_MEAN.find(message)?.groupValues?.get(1)?.split(", ").orEmpty()
            assertEquals("suggestions of: $message", suggestions, e.getJSONArray("suggestions").map { it as String })
            val choices = e.getJSONArray("choices").map { it as String }
            val count = e.getInt("choices_count")
            assertEquals("choices_truncated of: $message", choices.size < count, e.getBoolean("choices_truncated"))
            val listed = CHOICES.find(message) ?: return
            assertEquals("choices of: $message", listed.groupValues[3].split(", "), choices)
            val counted = listed.groupValues[2].ifEmpty { "${choices.size}" }.toInt()
            assertEquals("choices_count of: $message", counted, count)
        }

        /** The XML on one line: no whitespace between elements, no namespace declarations, attributes sorted. */
        fun canonical(xml: String): String = canonical(
            DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))).documentElement
        )

        private fun canonical(element: Element): String {
            val attributes = (0 until element.attributes.length).map { element.attributes.item(it) }
                .filterNot { it.nodeName == "xmlns" || it.nodeName.startsWith("xmlns:") }
                .sortedBy { it.nodeName }
                .joinToString("") { " ${it.nodeName}=\"${it.nodeValue}\"" }
            val children = (0 until element.childNodes.length).map { element.childNodes.item(it) }
            val elements = children.filterIsInstance<Element>()
            val content = if (elements.isNotEmpty()) elements.joinToString("") { canonical(it) }
            else children.joinToString("") { it.textContent }.trim()
            return if (content.isEmpty()) "<${element.tagName}$attributes/>"
            else "<${element.tagName}$attributes>$content</${element.tagName}>"
        }

        fun resource(name: String): ByteArray =
            EditorCaseTest::class.java.getResourceAsStream("/$name")!!.readBytes()
    }
}
