package com.bluesquare.iaso

import org.json.JSONObject

/**
 * `fake` for a caller without a command line (a web page, through Web Image): one JSON request in, one JSON response
 * out. The request: `{"xform": "<h:html...", "answers": {...}, "prefilled": {...}, "csvs": {"name": "a,b\n..."},
 * "seed": 1, "repeats": "1..3", "center": "LAT,LON", "marker": "..."}`, all but `xform` optional. The response:
 * `{"xml", "summary"}`, else what the command line prints on stderr: `{"refused": true, "errors"}` or `{"error"}`.
 */
object FakeJson {

    @JvmStatic
    fun run(request: String): String = try {
        val json = JSONObject(request)
        val args = FakeArgs().apply {
            seed = json.opt("seed")?.toString().orEmpty()
            repeats = json.optString("repeats", repeats)
            center = json.optString("center", center)
            marker = json.optString("marker", marker)
        }
        val csvs = json.optJSONObject("csvs")?.let { csvs -> csvs.keySet().associateWith { csvs.getString(it) } }
        val result = Faker(csvs.orEmpty(), Main.fakeOptions(args)).fake(
            json.getString("xform").toByteArray(Charsets.UTF_8),
            json.optJSONObject("prefilled") ?: JSONObject(),
            json.optJSONObject("answers") ?: JSONObject(),
        )
        JSONObject().put("xml", result.xml).put("summary", result.summary()).toString()
    } catch (e: InstanceEditor.EditException) {
        e.message.orEmpty()
    } catch (e: Exception) {
        JSONObject().put("error", e.message ?: e.toString()).toString()
    }
}
