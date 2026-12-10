package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.CliCase
import com.bluesquare.iaso.CliCaseTest
import org.json.JSONObject
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Functions and formats of XPath (or of Enketo) the engine doesn't have, as Collect, the same engine: the form can't
 * be filled, odk_cli answers `{"error"}` (exit 1) naming what it can't handle. A form using one fails in Collect too,
 * so an XLSForm that works in Enketo only is found here. What is supported: [FunctionsTest].
 */
@RunWith(Parameterized::class)
class UnsupportedFunctionsTest(case: CliCase) : CliCaseTest(case) {

    companion object {
        /** a form with one calculate, `result`, over a text, a decimal and a date answered */
        private fun form(calculate: String) = """<?xml version="1.0"?>
            <h:html xmlns="http://www.w3.org/2002/xforms" xmlns:h="http://www.w3.org/1999/xhtml">
              <h:head>
                <h:title>One calculate</h:title>
                <model>
                  <instance><data id="unsupported" version="2026120302"><name/><amount/><day/><result/></data></instance>
                  <bind nodeset="/data/amount" type="decimal"/>
                  <bind nodeset="/data/day" type="date"/>
                  <bind nodeset="/data/result" type="string" calculate="$calculate"/>
                </model>
              </h:head>
              <h:body>
                <input ref="/data/name"><label>Nom</label></input>
                <input ref="/data/amount"><label>Montant</label></input>
                <input ref="/data/day"><label>Jour</label></input>
              </h:body>
            </h:html>"""

        private const val ANSWERS = """{"name": "Liege", "amount": "2.5", "day": "2026-02-28"}"""
        private const val EVALUATING = "Error evaluating field 'result' (/data/result[1]): "
        private const val IN_CALCULATE = "The problem was located in Calculate expression for /data/result\nXPath evaluation: "

        private fun refused(name: String, calculate: String, error: String) = CliCase(
            name, listOf("new", "-x", "tmp:form.xml", "-a", ANSWERS), 1,
            stderr = JSONObject().put("error", error).toString(),
            files = mapOf("form.xml" to form(calculate)),
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<CliCase> = listOf(
            refused(
                "floor(): not supported, int() or round() instead", "floor(/data/amount)",
                "$EVALUATING${IN_CALCULATE}cannot handle function 'floor'",
            ),
            refused(
                "ceiling(): not supported", "ceiling(/data/amount)",
                "$EVALUATING${IN_CALCULATE}cannot handle function 'ceiling'",
            ),
            refused(
                "upper-case() (XPath 2): not supported, translate() instead", "upper-case(/data/name)",
                "$EVALUATING${IN_CALCULATE}cannot handle function 'upper-case'",
            ),
            refused(
                "lower-case() (XPath 2): not supported", "lower-case(/data/name)",
                "$EVALUATING${IN_CALCULATE}cannot handle function 'lower-case'",
            ),
            refused(
                "format-date() %A (the full day name): not supported, %a is", "format-date(/data/day, '%A')",
                "${EVALUATING}unsupported escape in date format string [%A]",
            ),
            refused(
                "format-date() %j (the day of the year): not supported", "format-date(/data/day, '%j')",
                "${EVALUATING}unrecognized escape in date format string [%j]",
            ),
            refused(
                "digest() with an algorithm other than MD5, SHA-1, SHA-256, SHA-384, SHA-512",
                "digest(/data/name, 'SHA-3')",
                "$EVALUATING${IN_CALCULATE}unsupported construct [digest(/data/name, 'SHA-3')]",
            ),
            refused(
                "intersects() (whether a trace crosses itself): not supported", "intersects(/data/name)",
                "$EVALUATING${IN_CALCULATE}cannot handle function 'intersects'",
            ),
            refused(
                "count-non-empty() of a union (|): not supported, of a repeat's question is",
                "count-non-empty(/data/name | /data/amount)",
                "$EVALUATING${IN_CALCULATE}unsupported construct [count-non-empty(/data/name | /data/amount)]",
            ),
            refused(
                "a number in scientific notation (1.5e3): not XPath 1.0, the form doesn't load", "1.5e3",
                "Invalid calculate for the bind attached to \"/data/result\" : " +
                    "Couldn't understand the expression starting at this point: 1.5͎e3 in expression 1.5e3",
            ),
        )
    }
}
