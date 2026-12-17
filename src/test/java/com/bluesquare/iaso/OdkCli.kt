package com.bluesquare.iaso

import org.junit.Assert.assertTrue
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit

/**
 * The native binary the tests run instead of the JVM when set: `ODK_CLI_BINARY=dist/1.0.4/odk_cli-linux-amd64`.
 * [MainTest] then calls it in place of `Main` in a child JVM, and the `InstanceEditor*Test` cases go through it instead
 * of calling `InstanceEditor` (see [EditorCaseTest]). `scripts/test.sh` runs the tests both ways.
 */
val ODK_CLI_BINARY: String? = System.getenv("ODK_CLI_BINARY")?.ifBlank { null }

/**
 * One odk_cli call: the exit code, stdout, stderr (trimmed). The native binary when [ODK_CLI_BINARY] is set, else
 * `Main` in its own JVM (it ends with `exitProcess`), with the test JVM's JaCoCo agent so that it counts in the
 * coverage. In UTC as the test JVM (`{today}`), unless `timeZone` is given.
 */
fun odkCli(args: List<String>, timeZone: String = "UTC"): Triple<Int, String, String> {
    val command = if (ODK_CLI_BINARY != null) {
        listOf(ODK_CLI_BINARY)
    } else {
        val jvm = ManagementFactory.getRuntimeMXBean().inputArguments.filter {
            it.startsWith("-javaagent:")
        }
        listOf(File(System.getProperty("java.home"), "bin/java").path) + jvm + "-Duser.timezone=$timeZone" +
            listOf("-cp", System.getProperty("java.class.path"), Main::class.java.name)
    }
    val process = ProcessBuilder(command + args).apply {
        // without a locale, as in a slim container: nothing may depend on it
        environment().keys.removeAll { it == "LANG" || it.startsWith("LC_") }
        environment()["LC_ALL"] = "C"
        environment()["TZ"] = timeZone
    }.start()
    val stdout = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
    val stderr = process.errorStream.bufferedReader(Charsets.UTF_8).readText()
    assertTrue("odk_cli ${args.joinToString(" ")} took too long", process.waitFor(60, TimeUnit.SECONDS))
    return Triple(process.exitValue(), stdout, stderr.trim())
}
