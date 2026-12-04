package com.bluesquare.iaso

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * A parametrised case's inputs and expected response as JSON, one file each in the folder of the `odk_cli.cases`
 * system property (`build/test-cases/<class>/`, set by Gradle): `scripts/test_report.py` writes them out under each
 * case's result. Nothing without the property (a run from the IDE).
 */
fun recordCase(test: Any, name: String, case: JSONObject) {
    val root = System.getProperty("odk_cli.cases") ?: return
    val folder = File(root, test.javaClass.simpleName).apply { mkdirs() }
    val id = MessageDigest.getInstance("SHA-1").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
    File(folder, "$id.json").writeText(case.put("name", name).toString(2))
}
