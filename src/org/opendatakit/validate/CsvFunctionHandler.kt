package org.opendatakit.validate

import org.javarosa.core.model.condition.EvaluationContext
import org.javarosa.core.model.condition.IFunctionHandler
import org.javarosa.xpath.expr.XPathFuncExpr


class CsvFunctionHandler(
    private val dataSets: Map<String, String>
) : IFunctionHandler {


    override fun getName(): String = "pulldata"

    override fun getPrototypes(): MutableList<Array<out Class<*>>> = mutableListOf()

    override fun rawArgs() = true

    @Deprecated("Deprecated by super class")
    override fun realTime() = false

    override fun eval(
        args: Array<out Any>,
        ec: EvaluationContext
    ): String {
        if (args.size != 4) {
            return ""
        }

        val dataSetName = XPathFuncExpr.toString(args[0])
        val queriedColumn = XPathFuncExpr.toString(args[1])
        val referenceColumn = XPathFuncExpr.toString(args[2])
        val referenceValue = XPathFuncExpr.toString(args[3])

        val csv = dataSets[dataSetName] ?: return ""

        // blank lines aren't rows: the one after a last newline would match an empty key (a blank form's)
        val rows = csv.lineSequence().filter { it.isNotBlank() }.map { it.split(",") }
        val columns = rows.firstOrNull() ?: return ""

        // a row without the column looked up: empty, as a cell left empty
        return rows.drop(1).firstOrNull { it.getOrNull(columns.indexOf(referenceColumn)) == referenceValue }
            ?.getOrNull(columns.indexOf(queriedColumn)).orEmpty()
    }
}