package org.opendatakit.validate

import org.javarosa.core.model.instance.CsvExternalInstance
import org.javarosa.core.model.instance.TreeElement
import org.javarosa.xform.parse.ExternalInstanceParser
import java.io.File

/**
 * The form's CSV attachments as its external secondary instances (`<instance id="facilities"
 * src="jr://file-csv/facilities.csv"/>`, as pyxform writes `select_one_from_file`), from the same CSVs as
 * `pulldata()` (see [CsvFunctionHandler]): by file name without `.csv`, as IASO gives them, or with it. Without it,
 * JavaRosa reads the stub reference's empty document: no choice offered, every answer dropped.
 */
class CsvInstanceProvider(private val csvs: Map<String, String>) : ExternalInstanceParser.InstanceProvider {

    override fun isSupported(instanceId: String, instanceSrc: String) = content(instanceSrc) != null

    override fun get(instanceId: String, instanceSrc: String): TreeElement {
        // JavaRosa's own CSV parser (header, quotes) reads a file: the content written to a temporary one
        val file = File.createTempFile("odk_cli-", ".csv")
        try {
            file.writeText(content(instanceSrc)!!)
            return CsvExternalInstance().parse(instanceId, file.path)
        } finally {
            file.delete()
        }
    }

    private fun content(instanceSrc: String): String? {
        if (!instanceSrc.startsWith(PREFIX)) {
            return null
        }
        val name = instanceSrc.removePrefix(PREFIX)
        return csvs[name.removeSuffix(".csv")] ?: csvs[name]
    }

    companion object {
        private const val PREFIX = "jr://file-csv/"
    }
}
