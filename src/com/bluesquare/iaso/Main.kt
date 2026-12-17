package com.bluesquare.iaso

import com.beust.jcommander.JCommander
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import kotlin.system.exitProcess

/**
 * `edit -x form.xml -i submission.xml -a '{"group/question": "value"}'`: prints the edited submission XML (see
 * `InstanceEditor.edit`); `-p`/`-pf` prefilled answers as in `new`. `-k`: the problems the submission already had on
 * questions not answered are printed on stderr instead, `{"warnings": [{"code", "path", "message", "answer"}, ...]}`.
 * `new -x form.xml -p '{"name": "value"}' -a '{"group/question": "value"}'`: prints a new submission, the blank form
 * prefilled then answered (see `InstanceEditor.new`); `-pf` and `-af` read them from files.
 * `fake -x form.xml [-p ...] [-a ...] [--seed N] [--repeats MIN..MAX] [--center LAT,LON] [--marker TEXT]`: prints a new
 * submission with every question shown answered: the answers given, plausible ones made up for the others (see
 * `Faker`); what was made up on stderr, `{"seed", "generated", "given", "skipped": [{"path", "message"}]}`.
 * `version` (or `--version`): prints `{"version": "1.0.7", "commit": "<git sha>"}`, what the binary was built from.
 * Anything else is the entity workflow validator's arguments (`-y`/`-f`).
 *
 * Exit code 0 on success; 1 otherwise, with a JSON on stderr: `{"refused": true, "errors": [{"code", "path", "message",
 * "answer"}, ...]}` for an edit refused - every problem found (see `InstanceEditor.EditException`; an `UNKNOWN_CHOICE`
 * adds `suggestions`, `choices`, `choices_count`, `choices_truncated`), just `{"error"}` for a failure (unreadable
 * file, invalid XForm).
 */
object Main {
    @JvmStatic
    fun main(vararg argv: String) {
        // UTF-8 whatever the locale: without one (a slim container), Java writes `?` for any other character
        System.setErr(PrintStream(FileOutputStream(FileDescriptor.err), true, Charsets.UTF_8))
        val command = argv.firstOrNull()
        if (command == "version" || command == "--version") {
            println(JSONObject().put("version", BuildInfo.VERSION).put("commit", BuildInfo.COMMIT))
            return
        }
        if (command !in COMMANDS) {
            EntityWorkflowValidator.main(*argv)
            return
        }
        try {
            if (command == "fake") {
                fake(parsed(FakeArgs(), command, argv))
            } else {
                run(command!!, parsed(EditArgs(), command!!, argv))
            }
            exitProcess(0)
        } catch (e: InstanceEditor.EditException) {
            System.err.println(e.message)
        } catch (e: Exception) {
            System.err.println(JSONObject().put("error", e.message ?: e.toString()))
        }
        exitProcess(1)
    }

    /** `edit` or `new`: the submission on stdout, the warnings (`-k`) on stderr. */
    private fun run(command: String, args: EditArgs) {
        // JCommander's `required = true` isn't enforced on these Kotlin properties
        check(args.xform.isNotBlank()) { "--xform is required" }
        check(command == "new" || args.instance.isNotBlank()) { "--instance is required" }
        val answers = JSONObject(
            textOf(args.answersFile, args.answers) ?: error("--answers or --answers-file is required")
        )
        val prefilled = JSONObject(textOf(args.prefilledFile, args.prefilled) ?: "{}")
        val editor = InstanceEditor(csvsOf(args.csvs))
        val form = File(args.xform).readBytes()
        val warnings = if (args.keepExistingProblems) mutableListOf<InstanceEditor.EditError>() else null
        val xml = if (command == "new") editor.new(form, prefilled, answers)
        else editor.edit(form, File(args.instance).readBytes(), answers, prefilled, warnings)
        System.out.write(xml.toByteArray(Charsets.UTF_8))
        System.out.flush()
        if (!warnings.isNullOrEmpty()) {
            System.err.println(JSONObject().put("warnings", JSONArray(warnings.map { it.toJson() })).toString(0))
        }
    }

    private val COMMANDS = setOf("edit", "new", "fake")
    private val REPEATS = Regex("""(\d{1,4})(?:\.\.(\d{1,4}))?""")

    private fun <T : Any> parsed(args: T, command: String, argv: Array<out String>): T = args.also {
        JCommander.newBuilder().addObject(it).programName(command).build().parse(*argv.drop(1).toTypedArray())
    }

    /** `fake`: the submission on stdout, what was made up on stderr. */
    private fun fake(args: FakeArgs) {
        val result = fakeResult(args)
        System.out.write(result.xml.toByteArray(Charsets.UTF_8))
        System.out.flush()
        System.err.println(result.summary().toString(0))
    }

    /** `fake`'s submission and summary, for `FakerTest` too: the command line's options and files, in this JVM. */
    internal fun fakeResult(args: FakeArgs): Faker.Result {
        check(args.edit.xform.isNotBlank()) { "--xform is required" }
        val answers = JSONObject(textOf(args.edit.answersFile, args.edit.answers) ?: "{}")
        val prefilled = JSONObject(textOf(args.edit.prefilledFile, args.edit.prefilled) ?: "{}")
        val faker = Faker(csvsOf(args.edit.csvs), fakeOptions(args))
        return faker.fake(File(args.edit.xform).readBytes(), prefilled, answers)
    }

    /** `--seed 1`, `--repeats 1..3` or `2`, `--center -4.3,15.2`: refused with what was expected. */
    internal fun fakeOptions(args: FakeArgs): Faker.Options {
        val (lat, lon) = centerOf(args.center)
        return Faker.Options(
            seed = seedOf(args.seed), repeats = repeatsOf(args.repeats), centerLat = lat, centerLon = lon,
            marker = args.marker.ifBlank { null },
        )
    }

    private fun seedOf(seed: String): Long = if (seed.isBlank()) {
        kotlin.random.Random.nextLong(0, Long.MAX_VALUE)
    } else {
        seed.trim().toLongOrNull() ?: error("--seed expects an integer, got $seed")
    }

    /** At most 9999 instances. */
    private fun repeatsOf(repeats: String): IntRange = REPEATS.matchEntire(repeats.trim())?.destructured
        ?.let { (min, max) -> min.toInt()..max.ifEmpty { min }.toInt() }
        ?.takeUnless { it.isEmpty() }
        ?: error("--repeats expects MIN..MAX or N (up to 9999), got $repeats")

    /** A latitude within ±90, a longitude within ±180. */
    private fun centerOf(center: String): Pair<Double, Double> {
        val parts = center.split(",").map { it.trim().toDoubleOrNull() }
        val (lat, lon) = parts.takeIf { it.size == 2 }?.filterNotNull()?.takeIf { it.size == 2 }
            ?: error("--center expects LAT,LON, got $center")
        check(lat in -90.0..90.0 && lon in -180.0..180.0) { "--center expects LAT,LON, got $center: out of range" }
        return lat to lon
    }

    /** A file's content if one is given, which wins over the text given, else that text, else null. */
    private fun textOf(file: String, text: String): String? = when {
        file.isNotBlank() -> File(file).readText()
        text.isNotBlank() -> text
        else -> null
    }

    /** The `--csv name=path` values: name -> the CSV's content. */
    private fun csvsOf(values: List<String>): Map<String, String> = values.associate {
        val (name, path) = it.split("=", limit = 2).takeIf { parts -> parts.size == 2 }
            ?: error("--csv expects name=path, got $it")
        name to File(path).readText()
    }
}
