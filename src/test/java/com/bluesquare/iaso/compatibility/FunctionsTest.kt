package com.bluesquare.iaso.compatibility

import com.bluesquare.iaso.Case
import com.bluesquare.iaso.EditorCaseTest
import com.bluesquare.iaso.NEW
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The XPath functions of ODK forms, a form per family (see [Case]): what the engine computes, checked against values
 * found elsewhere - digests by Python's hashlib, days since 1970, distances and areas by the haversine on JavaRosa's
 * earth radius (6378100 m). Run against the native binary too, they show a function GraalVM would have left out
 * (`MessageDigest` algorithms, Base64, regex, date names).
 *
 * As in Collect, the same engine: a boolean saved in a text calculate is `1` / `0` (but `string(true())` is `true`),
 * `string(now())` is only the date, a large number is written as Java does (`1.0E11`), `number('1,5')` is 1.5, dates
 * are formatted in English and times in the server's time zone (UTC in IASO; Collect uses the phone's).
 * `checklist()` counts a text answer as true, whatever it says: a `no` too (a select's `yes`/`no` must be compared).
 * What isn't supported: [UnsupportedFunctionsTest].
 */
@RunWith(Parameterized::class)
class FunctionsTest(case: Case) : EditorCaseTest(case) {

    companion object {
        private fun submission(id: String, vararg values: Pair<String, String>) =
            """<data id="$id" version="2026120302">""" + values.joinToString("") { (name, value) -> "<$name>$value</$name>" } + "</data>"

        private const val SHAPE = "50.0 4.0 0 0;50.0 4.001 0 0;50.001 4.001 0 0;50.001 4.0 0 0;50.0 4.0 0 0"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf(
            Case(
                "text: concat, join, substr (from 0), substrings, translate, length, regex, digest and base64 on an accented answer",
                "form_functions_text.xml", NEW, """{"name": "Liège", "code": "be-01"}""",
                expected = submission(
                    "functions_text",
                    "name" to "Liège", "code" to "be-01",
                    "concat" to "Liège / be-01", "join" to "Liège be-01", "substr" to "Liè",
                    "before" to "be", "after" to "01", "translate" to "BE_01",
                    // characters, not UTF-8 bytes
                    "length" to "5", "normalized" to "a b",
                    "contains" to "1", "starts" to "1", "ends" to "1", "regex_ok" to "1", "regex_accent" to "1",
                    "from_string" to "1",
                    // of the UTF-8 bytes, as hashlib.sha256("Liège".encode())
                    "sha256" to "e6b7e9e423c91569b964dbc0d6850dbf623f60ff4a3aad469de898ff08362a04",
                    "sha1" to "fd131cce7945f5754c9e954a5245a8b56aed2848",
                    "sha384" to "5e109bafb750606ac98a0fddc6ecf435c226c065bf54530bcd6f6d7000e886b5ca29247bf27610b66f3776d54dbe9fb8",
                    // base64 by default
                    "sha512" to "yxRTdyvJbTGUvmVqDznMC1G/yKiwgzrWex6mAGSMnVFYwtTQfLJoNXGbwesmc+W4yGVlZxzng3oNHicpKHN7LA==",
                    "md5" to "94ng7mtXWFnhtTatMPkn+g==",
                    "base64" to "Liège",
                    // a version 4 UUID, uuid(10) 10 characters
                    "uuid_shape" to "1", "uuid_length" to "10",
                ),
            ),
            Case(
                "numbers: round (half up, digits), int (towards 0), pow, sqrt, logs, trigonometry, max/min, as text, random",
                "form_functions_numbers.xml", NEW, """{"a": "2.5", "b": "-7"}""",
                expected = submission(
                    "functions_numbers",
                    "a" to "2.5", "b" to "-7",
                    "round_digits" to "2.57", "round_half" to "3", "round_half_negative" to "-2",
                    "int_negative" to "-3", "int_positive" to "2",
                    "abs" to "7", "pow" to "1024", "sqrt" to "4", "exp_log" to "4", "pi" to "3.1416",
                    "trigonometry" to "1.7854", "max" to "5", "min" to "-7",
                    // an integer without `.0`, a large number in Java's notation, a comma read as a decimal point
                    "as_text" to "5", "third" to "0.3333333333333333", "large" to "1.0E11",
                    "parsed" to "2.5", "comma" to "1.5",
                    "random_range" to "1", "as_boolean_text" to "true",
                    // the same order for the same seed, on every device
                    "random_seeded" to "apple plum cherry pear",
                ),
            ),
            Case(
                "dates: date arithmetic, days since 1970, format-date in English, times in UTC, today() and now()",
                "form_functions_dates.xml", NEW,
                """{"day": "2026-02-28", "moment": "2026-03-29T01:30:00.000+01:00", "hour": "12:00:00.000+00:00"}""",
                expected = submission(
                    "functions_dates",
                    // the answers in UTC; a dateTime reads `{now}` in a `new` case: `time_of` and `moment_date` check it
                    "day" to "2026-02-28", "moment" to "{now}", "hour" to "12:00:00.000Z",
                    "next_day" to "2026-03-01", "days" to "20512", "difference" to "28",
                    "formatted" to "2026/02/28", "named" to "Sat 28 Feb 2026",
                    "time_of" to "00:30", "decimal_time" to "0.5", "moment_date" to "2026-03-29",
                    "today_shape" to "1", "now_shape" to "1", "now_as_text" to "1", "now_after_today" to "1",
                ),
            ),
            Case(
                "geo: the parts of a point, distance of a trace and between points, area and perimeter of a shape",
                "form_functions_geo.xml", NEW,
                """{"point": "50.0 4.0 0 0", "trace": "50.0 4.0 0 0;50.001 4.0 0 0", "shape": "$SHAPE",
                   "centre": "50.0005 4.0005 0 0", "away": "50.01 4.0005 0 0"}""",
                expected = submission(
                    "functions_geo",
                    // the altitude and accuracy as decimals
                    "point" to "50.0 4.0 0.0 0.0", "trace" to "50.0 4.0 0.0 0.0;50.001 4.0 0.0 0.0",
                    "shape" to SHAPE.replace(" 0 0", " 0.0 0.0"),
                    "latitude" to "50.0", "longitude" to "4.0",
                    // 0.001° of latitude: 111.3 m; of longitude at 50°: 71.6 m
                    "trace_length" to "111.3", "shape_area" to "7965", "shape_perimeter" to "365.7",
                    "between_points" to "111.3",
                    // geofence(): inside the shape or not
                    "centre" to "50.0005 4.0005 0.0 0.0", "centre_inside" to "1",
                    "away" to "50.01 4.0005 0.0 0.0", "away_inside" to "0",
                ),
            ),
            Case(
                "logic: not, false, boolean, checklist and weighted-checklist, count-non-empty; exp10 and the trigonometry",
                "form_functions_logic.xml", NEW,
                """{"a": "1", "b": "2", "c": "-1", "reply": "no", "dose/given": "1", "dose[3]/given": "3"}""",
                expected = """<data id="functions_logic" version="2026121001">
                                <a>1</a><b>2</b><c>-1</c><d/><reply>no</reply>
                                <dose><given>1</given></dose><dose><given/></dose><dose><given>3</given></dose>
                                <negation>0</negation><never>0</never><as_boolean>1</as_boolean>
                                <empty_as_boolean>0</empty_as_boolean>
                                <checklist>1</checklist><weighted>1</weighted>
                                <reply_counted>1</reply_counted>
                                <non_empty>2</non_empty><exp10>100</exp10><trigonometry>2.9025</trigonometry>
                              </data>""",
            ),
            Case(
                "selects: count-selected, selected, selected-at (from 0), jr:choice-name",
                "form_functions_selects.xml", NEW, """{"fruits": "apple pear"}""",
                expected = submission(
                    "functions_selects",
                    "fruits" to "apple pear", "count" to "2", "has_pear" to "1", "has_plum" to "0",
                    "second" to "pear", "second_label" to "Poire", "labels" to "Pomme, Poire",
                ),
            ),
            Case(
                "repeats: count, sum, max, min, indexed-repeat, a filter, join, position(..) in each instance",
                "form_functions_repeats.xml", NEW,
                """{"person[1]/first_name": "Anne", "person[1]/age": "30", "person[2]/first_name": "Élise",
                   "person[2]/age": "5", "person[3]/first_name": "Jan", "person[3]/age": "70"}""",
                expected = """<data id="functions_repeats" version="2026120302">""" +
                    "<person><first_name>Anne</first_name><age>30</age><position>1</position><adult>1</adult></person>" +
                    "<person><first_name>Élise</first_name><age>5</age><position>2</position><adult>0</adult></person>" +
                    "<person><first_name>Jan</first_name><age>70</age><position>3</position><adult>1</adult></person>" +
                    "<count>3</count><total_age>105</total_age><oldest>70</oldest><youngest>5</youngest>" +
                    "<second_age>5</second_age><adults>2</adults><names>Anne, Élise, Jan</names></data>",
            ),
        )
    }
}
