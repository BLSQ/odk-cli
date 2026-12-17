package com.bluesquare.iaso

import com.beust.jcommander.Parameter
import com.beust.jcommander.ParametersDelegate
import com.beust.jcommander.converters.IParameterSplitter

data class EditArgs(
    @Parameter(names = ["-x", "--xform"], description = "The form definition (XForm XML) file", order = 0)
    var xform: String = "",
    @Parameter(names = ["-i", "--instance"], description = "edit: the submission XML file", order = 1)
    var instance: String = "",
    @Parameter(names = ["-a", "--answers"], description = "The answers as JSON: {\"group/question\": \"value\"}", order = 2)
    var answers: String = "",
    @Parameter(names = ["-af", "--answers-file"], description = "The answers JSON file", order = 3)
    var answersFile: String = "",
    @Parameter(
        names = ["-p", "--prefilled"],
        description = "The prefilled answers as JSON, by question name: {\"question\": \"value\"}",
        order = 4,
    )
    var prefilled: String = "",
    @Parameter(names = ["-pf", "--prefilled-file"], description = "The prefilled answers JSON file", order = 5)
    var prefilledFile: String = "",
    @Parameter(
        names = ["-c", "--csv"],
        description = "A CSV attachment for pulldata(), name=path - repeatable",
        order = 6,
        splitter = WholeValue::class,
    )
    var csvs: MutableList<String> = mutableListOf(),
    @Parameter(
        names = ["-k", "--keep-existing-problems"],
        description = "edit: the problems the submission already had on questions not answered don't refuse it",
        order = 7,
    )
    var keepExistingProblems: Boolean = false,
)

/**
 * A `--csv` value as given: JCommander's default splitter cuts a list option's value at its commas (a path with a comma
 * would break) and, created by reflection, needs its own native-image config. This one is listed in reflect-config.json.
 */
class WholeValue : IParameterSplitter {
    override fun split(value: String): List<String> = listOf(value)
}

/** `fake`'s arguments: `new`'s (`-a` optional), and how to make up the rest. */
class FakeArgs {
    @ParametersDelegate
    var edit = EditArgs()

    // a String, parsed by `Main.fakeOptions`: a Long field needs JCommander's converter, created by reflection, which
    // the native image doesn't have
    @Parameter(names = ["--seed"], description = "fake: same form, answers and seed, same submission (default: random)", order = 8)
    var seed: String = ""

    @Parameter(names = ["--repeats"], description = "fake: instances of a repeat without a count, MIN..MAX or N (default 1..3)", order = 9)
    var repeats: String = "1..3"

    @Parameter(names = ["--center"], description = "fake: geopoints around LAT,LON (default 0,0)", order = 10)
    var center: String = "0,0"

    @Parameter(names = ["--marker"], description = "fake: written to deviceid (and imei, simserial, subscriberid)", order = 11)
    var marker: String = ""
}
