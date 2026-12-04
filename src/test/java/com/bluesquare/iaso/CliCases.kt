package com.bluesquare.iaso

import com.bluesquare.iaso.EditorCaseTest.Companion.canonical
import com.bluesquare.iaso.EditorCaseTest.Companion.withPlaceholders
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** One odk_cli call (see [CliCaseTest]). */
data class CliCase(
    val name: String,
    val args: List<String>,
    val exitCode: Int,
    /** the XML printed, compared as in [Case] (`{now}`, `{uuid}`...), or nothing */
    val stdout: String = "",
    /** compared as JSON when it is one, else as text; nothing by default */
    val stderr: String = "",
    val files: Map<String, String> = emptyMap(),
    val bug: String? = null,
) {
    override fun toString() = name
}

/**
 * Runs one [CliCase]: a subclass lists them with `@RunWith(Parameterized::class)` and `@Parameterized.Parameters`. In
 * the arguments, `res:form_basic.xml` is a form of `src/test/resources`, `tmp:saved.xml` a file written from the case's
 * `files`; `{tmp}` in stderr is that folder. Each call runs `Main` in its own JVM, or the native binary given by
 * [ODK_CLI_BINARY] (see [odkCli]).
 */
abstract class CliCaseTest(private val case: CliCase) {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun run() {
        recordCase(
            this, case.name,
            JSONObject()
                .put("args", case.args).put("files", case.files).put("exitCode", case.exitCode)
                .put("stdout", case.stdout).put("stderr", case.stderr).put("bug", case.bug),
        )
        assumeTrue("known bug: ${case.bug}", case.bug == null)
        case.files.forEach { (name, content) -> File(folder.root, name).writeText(content) }
        val args = case.args.map {
            it.replace(FILE) { match ->
                val (before, kind, name) = match.destructured
                before + if (kind == "res") File(CliCaseTest::class.java.getResource("/$name")!!.toURI()).path
                else File(folder.root, name).path
            }
        }
        val (exitCode, stdout, stderr) = odkCli(args)
        assertEquals(
            listOf(case.exitCode, case.stdout.ifEmpty { null }?.let(::canonical), stderrOf(case.stderr.replace("{tmp}", folder.root.path))),
            listOf(exitCode, stdout.ifEmpty { null }?.let { withPlaceholders(canonical(it)) }, stderrOf(stderr)),
        )
    }

    companion object {
        /** `res:name` or `tmp:name`, alone or after `=` (`-c countries=tmp:countries.csv`) */
        private val FILE = Regex("""(^|=)(res|tmp):(.+)$""")

        /** stderr as JSON when it is one (key order doesn't matter), else as text */
        private fun stderrOf(text: String): Any = text.trim().let {
            try {
                JSONObject(it).toMap()
            } catch (e: org.json.JSONException) {
                it
            }
        }
    }
}
