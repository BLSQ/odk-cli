package com.bluesquare.iaso

import org.javarosa.core.model.data.DecimalData
import org.javarosa.core.model.data.GeoPointData
import org.javarosa.core.model.data.IAnswerData

/**
 * What JavaRosa takes as a value of the question's type but Collect could never give: an answer to refuse as
 * `INVALID` all the same (see `InstanceEditor.answerData`).
 */
object AnswerChecks {

    /**
     * Not a value a person could enter: a decimal `NaN` or `Infinity` (Java's `Double.parseDouble` takes them), a
     * geopoint off the globe - a latitude beyond ±90, a longitude beyond ±180 - or with a part that isn't a number.
     */
    fun impossible(data: IAnswerData): Boolean = when (data) {
        is DecimalData -> !(data.value as Double).isFinite()
        is GeoPointData -> {
            val parts = (0 until PARTS).map { data.getPart(it) }
            parts.any { !it.isFinite() } || parts[0] !in -90.0..90.0 || parts[1] !in -180.0..180.0
        }
        else -> false
    }

    /**
     * The first character of the text that XML 1.0 can't hold - a control character but tab and new lines, a lone
     * surrogate, U+FFFE or U+FFFF -, as `U+0001`, else null. JavaRosa writes it anyway (`&#1;`), and no XML parser
     * then reads the submission.
     */
    fun notInXml(text: String): String? = text.codePoints().toArray().firstOrNull { !inXml(it) }
        ?.let { "U+%04X".format(it) }

    private fun inXml(c: Int) = c == 0x9 || c == 0xA || c == 0xD || c in 0x20..0xD7FF || c in 0xE000..0xFFFD ||
        c in 0x10000..0x10FFFF

    /** latitude, longitude, altitude, accuracy */
    private const val PARTS = 4
}
