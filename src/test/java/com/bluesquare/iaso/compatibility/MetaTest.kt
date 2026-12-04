package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import com.bluesquare.iaso.NEW
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * What the engine fills itself (see [Case]): preloads (`start`, `end`, `today`, `deviceid`, `username`), `once()`
 * calculates, `meta/instanceName`, `meta/instanceID` - on `new`, and what an edit keeps or recomputes. `once()` is
 * computed as soon as the form opens, as in Collect: written `once(if(${name} = '', '', ...))` so that it waits for
 * its answer.
 */
@RunWith(Parameterized::class)
class MetaTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private fun saved(name: String, code: String = "V-Zoé") =
            """<data id="patient_visit" version="2026120301">
                 <start>2025-06-15T08:00:00.000Z</start><end>2025-06-15T08:10:00.000Z</end><today>2025-06-15</today>
                 <deviceid>collect:abc123</deviceid><username>nurse_liege</username><name>$name</name>
                 <visit_code>$code</visit_code>
                 <meta><instanceID>uuid:2d6e0f2a-0000-4000-8000-000000000001</instanceID>
                 <instanceName>Visite de $name</instanceName></meta>
               </data>"""

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            Case(
                "new: start, end, today, once() and instanceName filled; deviceid and username left empty",
                "form_meta.xml", NEW, """{"name": "Zoé"}""",
                expected = """<data id="patient_visit" version="2026120301">
                    <start>{now}</start><end>{now}</end><today>{today}</today><deviceid/><username/><name>Zoé</name>
                    <visit_code>V-Zoé</visit_code>
                    <meta><instanceID>{uuid}</instanceID><instanceName>Visite de Zoé</instanceName></meta>
                  </data>""",
            ),
            Case(
                "edit keeps instanceID (no deprecatedID), the preloads and once() as saved, recomputes instanceName",
                "form_meta.xml", saved("Zoé"), """{"name": "Chloé"}""",
                expected = saved("Chloé", code = "V-Zoé"),
            ),
            Case(
                "edit: a once() value missing is computed from the saved answers, when opened, before the new ones",
                "form_meta.xml", saved("Zoé", code = ""), """{"name": "Chloé"}""",
                expected = saved("Chloé", code = "V-Zoé"),
            ),
        )
    }
}
