package com.bluesquare.iaso

import com.beust.jcommander.JCommander
import com.bluesquare.iaso.EditorCaseTest.Companion.canonical
import com.bluesquare.iaso.EditorCaseTest.Companion.line
import com.bluesquare.iaso.EditorCaseTest.Companion.withPlaceholders
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.time.LocalDate

/**
 * A case of `fake`: a form of `src/test/resources`, its options (`--seed`... always one: the made-up values are then
 * known), the answers and prefilled answers given, and the response - the submission and what was made up
 * (`{"seed", "generated", "given", "skipped"}`), or the problems refusing it as in [Case].
 */
data class FakeCase(
    val name: String,
    val form: String,
    val options: List<String>,
    /** compared as in [Case] (`{now}`, `{uuid}`, `{today}`), a date N days before or after written `{today-N}`, `{today+N}` */
    val expected: String? = null,
    val summary: String? = null,
    val refused: List<String> = emptyList(),
    /** an option refused: `{"error"}` on stderr, exit 1 */
    val error: String? = null,
    val answers: String = "{}",
    val prefilled: String = "{}",
    /** `pulldata()`'s CSV attachments, by name, given with `-c` */
    val csvs: Map<String, String> = emptyMap(),
    val bug: String? = null,
) {
    override fun toString() = name
}

/**
 * The `fake` cases (see [FakeCase]), each run in the test JVM (`Faker`), or through the native binary when
 * [ODK_CLI_BINARY] is set: same response expected.
 */
@RunWith(Parameterized::class)
class FakerTest(private val case: FakeCase) {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun run() {
        recordCase(
            this, case.name,
            JSONObject().put("form", case.form).put("options", case.options).put("answers", case.answers)
                .put("prefilled", case.prefilled).put("csvs", case.csvs).put("expected", case.expected).put("summary", case.summary)
                .put("refused", case.refused).put("error", case.error).put("bug", case.bug),
        )
        assumeTrue("known bug: ${case.bug}", case.bug == null || System.getenv("RUN_BUGS") != null)
        val (xml, summary) = if (ODK_CLI_BINARY == null) inProcess() else throughTheBinary()
        if (case.expected == null) {
            assertEquals(case.error?.let { "error: $it" } ?: case.refused.joinToString("\n"), xml)
            return
        }
        assertEquals(canonical(case.expected), withDates(xml))
        // through text: the seed is a Long on one side, an Integer on the other
        assertEquals(JSONObject(case.summary ?: "{}").toMap(), summary?.let { JSONObject(it.toString()).toMap() })
    }

    /** `fake`'s arguments, the answers, prefilled answers and CSVs in files. */
    private fun arguments(): List<String> {
        fun file(name: String, content: String) = File(folder.root, name).apply { writeText(content) }.path
        return listOf(
            "-x", File(FakerTest::class.java.getResource("/${case.form}")!!.toURI()).path,
            "-af", file("answers.json", case.answers), "-pf", file("prefilled.json", case.prefilled),
        ) + case.csvs.flatMap { (name, csv) -> listOf("-c", "$name=${file("$name.csv", csv)}") } + case.options
    }

    /** The canonical submission and the summary, or the refusal's lines and null; through `Main`, in this JVM. */
    private fun inProcess(): Pair<String, JSONObject?> {
        val args = FakeArgs()
        JCommander.newBuilder().addObject(args).build().parse(*arguments().toTypedArray())
        return try {
            val result = Main.fakeResult(args)
            withPlaceholders(canonical(result.xml)) to result.summary()
        } catch (e: IllegalStateException) {
            "error: ${e.message}" to null
        } catch (e: InstanceEditor.EditException) {
            e.errors.joinToString("\n") { line(it.toJson()) } to null
        }
    }

    private fun throughTheBinary(): Pair<String, JSONObject?> {
        val (exitCode, stdout, stderr) = odkCli(listOf("fake") + arguments())
        val json = JSONObject(stderr.ifEmpty { "{}" })
        if (exitCode == 0) return withPlaceholders(canonical(stdout)) to json
        if (json.has("error")) return "error: ${json.getString("error")}" to null
        if (!json.optBoolean("refused")) throw AssertionError("odk_cli exit code $exitCode: $stderr")
        return json.getJSONArray("errors").joinToString("\n") { line(it as JSONObject) } to null
    }

    companion object {
        /** A date within 400 days of today as `{today-N}` or `{today+N}`. */
        private fun withDates(xml: String): String = (1L..400L).fold(xml) { text, days ->
            text.replace(">${LocalDate.now().minusDays(days)}<", ">{today-$days}<")
                .replace(">${LocalDate.now().plusDays(days)}<", ">{today+$days}<")
        }

        private val VISIT = listOf("--seed", "16", "--center", "50.85,4.35", "--marker", "fake-test")

        /** `form_fake.xml` with [VISIT]: the values each question's rule gives (see `FakeValues`). */
        private const val VISIT_16 = """
            <data id="visit_form" version="2026121601">
              <deviceid>fake-test</deviceid>
              <card>CARD-1</card>
              <card_holder>Claire Ndiaye</card_holder>
              <code/>
              <nom_responsable>Fatou Nsimba</nom_responsable>
              <telephone_responsable>0836248486</telephone_responsable>
              <email>patrick.moreau@example.org</email>
              <village>Quatre-Chemins</village>
              <q1>Pierre Kamara</q1>
              <remarque>RAS</remarque>
              <motif>autre</motif>
              <motif_autre>Rupture de stock</motif_autre>
              <age>52</age>
              <poids>3.27</poids>
              <factor/>
              <children>3</children>
              <delta>-1</delta>
              <annee_prevue>2031</annee_prevue>
              <q3>70.1</q3>
              <population_cible>1438</population_cible>
              <q2>54</q2>
              <visit_date>{today-23}</visit_date>
              <next_visit>{today+2}</next_visit>
              <vaccine>1</vaccine>
              <doses>14</doses>
              <symptoms>fever rash</symptoms>
              <score>6</score>
              <level>0.0</level>
              <priorities>fever cough rash diarrhea</priorities>
              <route>50.826956 4.362319 0.0 0.0;50.858912 4.36652 0.0 0.0;50.858233 4.328522 0.0 0.0;50.836643 4.32377 0.0 0.0</route>
              <zone>50.860171 4.334169 0.0 0.0;50.86949 4.343815 0.0 0.0;50.856538 4.36212 0.0 0.0;50.829088 4.341298 0.0 0.0;50.860171 4.334169 0.0 0.0</zone>
              <meta><instanceID>{uuid}</instanceID></meta>
            </data>"""
        private const val CODE_SKIPPED =
            """{"path": "code", "message": "No value made up passed the constraint in 20 tries: Le code du carnet"}"""
        private const val FACTOR_SKIPPED =
            """{"path": "factor", "message": "No value made up passed the constraint in 20 tries: . = 1"}"""
        private const val NO_FILE = "No value can be made up for this question"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<FakeCase> = listOf(
            // ---------- made-up values ----------
            FakeCase(
                "every question shown answered: a text by its name or label, a number in the range its name or " +
                    "label tells within its constraint's bounds, a date in the future when the past ones fail, a yes showing what follows, an other choice " +
                    "and its text, the marker, read-only prefilled and what it shows; an exact value not found",
                "form_fake.xml", VISIT, prefilled = """{"card": "CARD-1"}""",
                expected = VISIT_16,
                summary = """{"seed": 16, "generated": 27, "given": 0, "skipped": [$CODE_SKIPPED, $FACTOR_SKIPPED]}""",
            ),
            FakeCase(
                "one of each type: a file left unanswered, listed",
                "form_types.xml", listOf("--seed", "2", "--center", "-4.36,15.25"),
                expected = """<data id="measures_form" version="2026120301">
                                <count>4</count><weight>5.7</weight><visit_date>{today-25}</visit_date>
                                <visit_time>09:25:00.000Z</visit_time><visited_at>{now}</visited_at>
                                <location>-4.382078 15.262003 53.0 14.0</location><comment>RAS</comment>
                                <photo/><signature/><document/><card>549078578931</card><consent>OK</consent>
                              </data>""",
                summary = """{"seed": 2, "generated": 9, "given": 0, "skipped": [
                    {"path": "photo", "message": "$NO_FILE"}, {"path": "signature", "message": "$NO_FILE"},
                    {"path": "document", "message": "$NO_FILE"}
                ]}""",
            ),
            FakeCase(
                "a choice among those the filter offers given the answers before it; a select without choices skipped",
                "form_choices.xml", listOf("--seed", "3"),
                expected = """<data id="facility_report" version="2026120301">
                                <region>flanders</region><district>ghent</district><symptoms>fever cough</symptoms>
                                <facility/>
                              </data>""",
                summary = """{"seed": 3, "generated": 3, "given": 0, "skipped": [{"path": "facility", "message": "$NO_FILE"}]}""",
            ),

            FakeCase(
                "a yes made likely only beside a no (yes, no, don't know, refused); codes 1 to 4 picked evenly",
                "form_fake_select.xml", listOf("--seed", "2"),
                expected = """<data id="fake_select_form" version="2026121701">
                                <education>4</education><consent>1</consent>
                              </data>""",
                summary = """{"seed": 2, "generated": 2, "given": 0, "skipped": []}""",
            ),

            FakeCase(
                "a pulldata() from the CSV given with -c",
                "form_pulldata.xml", listOf("--seed", "1"), answers = """{"code": "FR"}""",
                csvs = mapOf("countries" to "code,name\nBE,Belgium\nFR,France"),
                expected = """<data id="country_lookup" version="2026120301">
                                <code>FR</code><country>France</country><meta><instanceID>{uuid}</instanceID></meta>
                              </data>""",
                summary = """{"seed": 1, "generated": 0, "given": 1, "skipped": []}""",
            ),

            // ---------- answers given ----------
            FakeCase(
                "the answers given win, null clears, what they show or hide follows; a 0,0 center by default",
                "form_fake.xml", listOf("--seed", "1"),
                answers = """{"age": "30", "vaccine": "0", "code": "never made up", "email": null, "motif": "autre"}""",
                expected = """<data id="visit_form" version="2026121601">
                                <deviceid/><card/><code>never made up</code><nom_responsable>Joseph Moreau</nom_responsable>
                                <telephone_responsable>0989717015</telephone_responsable><email/><village>Colline Bleue</village>
                                <q1>Claire Kouassi</q1><remarque>À vérifier lors de la prochaine visite</remarque>
                                <motif>autre</motif><motif_autre>Absence de moyen de transport</motif_autre>
                                <age>30</age><poids>3.1</poids><factor/><children>3</children><delta>-1</delta>
                                <annee_prevue>2033</annee_prevue><q3>9.3</q3>
                                <population_cible>1030</population_cible><q2>79</q2>
                                <visit_date>{today-2}</visit_date><next_visit>{today+8}</next_visit>
                                <vaccine>0</vaccine><symptoms>fever cough rash</symptoms><score>6</score><level>0.0</level>
                                <priorities>diarrhea fever cough rash</priorities>
                                <route>0.006669 0.025971 0.0 0.0;-0.007137 -0.028123 0.0 0.0;-0.008032 -0.028868 0.0 0.0;-0.018725 -0.026975 0.0 0.0</route>
                                <zone>0.008331 -0.028803 0.0 0.0;0.014817 -0.014889 0.0 0.0;-0.024231 -0.013925 0.0 0.0;-0.027649 -0.021479 0.0 0.0;0.008331 -0.028803 0.0 0.0</zone>
                                <meta><instanceID>{uuid}</instanceID></meta>
                              </data>""",
                summary = """{"seed": 1, "generated": 21, "given": 5, "skipped": [$FACTOR_SKIPPED]}""",
            ),
            FakeCase(
                "regex() of production forms: the plausible text reshaped (capitals, without accents, letters and " +
                    "digits only), else made from the pattern (phones, codes, initials); a look-ahead not read",
                "form_fake_patterns.xml", listOf("--seed", "1"),
                expected = """<data id="fake_patterns_form" version="2026121601">
                                <nom_prenoms_rads>JOSEPH MOREAU</nom_prenoms_rads>
                                <nom_personne_menage>GRÂCE MOREAU</nom_personne_menage>
                                <initiales_nom>JET</initiales_nom>
                                <commentaires>RAS</commentaires>
                                <telephone0>0941894079</telephone0>
                                <tel_chef>971155967</tel_chef>
                                <cel_superviseur>99138908</cel_superviseur>
                                <contact_responsable>18570847997</contact_responsable>
                                <equipe_tel>237665966072</equipe_tel>
                                <lieu_dep>VAL-DORÉ</lieu_dep>
                                <num_lot>VR9603</num_lot>
                                <code_unique_genere>2381727-AIO-7284</code_unique_genere>
                                <autre_raison>Routeimpraticableensaisondespluies</autre_raison>
                                <mot_de_passe/>
                                <meta><instanceID>{uuid}</instanceID></meta>
                              </data>""",
                summary = """{"seed": 1, "generated": 13, "given": 0, "skipped": [{"path": "mot_de_passe",
                    "message": "No value made up passed the constraint in 20 tries: regex(., '^(?=.*[0-9])[a-z0-9]{8}$')"}]}""",
            ),
            FakeCase(
                "a value the form or -p gives is kept: a default, a setvalue on first load, prefilled",
                "form_defaults.xml", listOf("--seed", "1"), prefilled = """{"age": "40"}""",
                expected = """<data id="visit_form" version="2026120301">
                                <start>{now}</start><visit_date>{today}</visit_date><greeting>hello</greeting><age>40</age>
                                <meta><instanceID>{uuid}</instanceID></meta>
                              </data>""",
                summary = """{"seed": 1, "generated": 0, "given": 0, "skipped": []}""",
            ),
            FakeCase(
                "an answer given that a made-up one hides (a yes made up, the answer shown by a no): made up again",
                "form_relevant.xml", listOf("--seed", "2"), answers = """{"reason": "Away"}""",
                expected = """<data id="vaccination_form" version="2026120301">
                                <vaccinated>no</vaccinated><reason>Away</reason>
                              </data>""",
                summary = """{"seed": 2, "generated": 1, "given": 1, "skipped": []}""",
            ),
            FakeCase(
                "an answer given that another makes not relevant is refused, as in new",
                "form_fake.xml", listOf("--seed", "1"), answers = """{"vaccine": "0", "doses": "2"}""",
                refused = listOf("NOT_RELEVANT doses: Not relevant [2]"),
            ),
            FakeCase(
                "made up, then hidden or broken by an answer after it: left out; the constraint itself when no message",
                "form_fake_later.xml", listOf("--seed", "3"), answers = """{"has_details": "no", "household": "0"}""",
                expected = """<data id="later_form" version="2026121601">
                                <children/><has_details>no</has_details><household>0</household><reference/>
                              </data>""",
                summary = """{"seed": 3, "generated": 0, "given": 2, "skipped": [
                    {"path": "reference", "message": "No value made up passed the constraint in 20 tries: string-length(.) = 40"},
                    {"path": "children", "message": "Made up, then refused: CONSTRAINT"}
                ]}""",
            ),
            FakeCase(
                "a required question left unanswered refuses: NOT_GENERATED, why",
                "form_fake_required.xml", listOf("--seed", "1"),
                refused = listOf(
                    "NOT_GENERATED code: No value made up passed the constraint in 20 tries: The card's code",
                    "NOT_GENERATED photo: $NO_FILE",
                ),
            ),

            // ---------- options refused ----------
            FakeCase("--seed not an integer", "form_basic.xml", listOf("--seed", "abc"), error = "--seed expects an integer, got abc"),
            FakeCase(
                "--repeats neither MIN..MAX nor N", "form_basic.xml", listOf("--repeats", "3..1"),
                error = "--repeats expects MIN..MAX or N (up to 9999), got 3..1",
            ),
            FakeCase(
                "--repeats over 9999", "form_basic.xml", listOf("--repeats", "99999999999"),
                error = "--repeats expects MIN..MAX or N (up to 9999), got 99999999999",
            ),
            FakeCase("--center not LAT,LON", "form_basic.xml", listOf("--center", "north"), error = "--center expects LAT,LON, got north"),
            FakeCase(
                "--center with a part not a number", "form_basic.xml", listOf("--center", "abc,1,2"),
                error = "--center expects LAT,LON, got abc,1,2",
            ),
            FakeCase("--center with LAT not a number", "form_basic.xml", listOf("--center", "abc,1"), error = "--center expects LAT,LON, got abc,1"),
            FakeCase("--center with 3 numbers", "form_basic.xml", listOf("--center", "1,2,3"), error = "--center expects LAT,LON, got 1,2,3"),
            FakeCase(
                "--center at its bounds, -90,-180", "form_basic.xml", listOf("--seed", "1", "--center", "-90,-180"),
                expected = """<data id="person_form" version="2026120301">
                                <name>Joseph Moreau</name><age>4</age><meta><instanceID>{uuid}</instanceID></meta>
                              </data>""",
                summary = """{"seed": 1, "generated": 2, "given": 0, "skipped": []}""",
            ),
            FakeCase(
                "--center at its bounds, 90,180", "form_basic.xml", listOf("--seed", "1", "--center", "90,180"),
                expected = """<data id="person_form" version="2026120301">
                                <name>Joseph Moreau</name><age>4</age><meta><instanceID>{uuid}</instanceID></meta>
                              </data>""",
                summary = """{"seed": 1, "generated": 2, "given": 0, "skipped": []}""",
            ),
            FakeCase(
                "--center out of range: a latitude over 90", "form_basic.xml", listOf("--center", "95,20"),
                error = "--center expects LAT,LON, got 95,20: out of range",
            ),
            FakeCase(
                "--center out of range: a longitude over 180", "form_basic.xml", listOf("--center", "45,200"),
                error = "--center expects LAT,LON, got 45,200: out of range",
            ),

            // ---------- repeats ----------
            FakeCase(
                "--repeats N: each repeat without a count gets N instances, a repeat in a repeat too",
                "form_repeat_nested.xml", listOf("--seed", "1", "--repeats", "2"),
                expected = """<data id="children_vaccines" version="2026120301">
                                <child><name>Claire Nsimba</name>
                                  <vaccine><name>Pierre Kouassi</name></vaccine><vaccine><name>Jean Martin</name></vaccine>
                                </child>
                                <child><name>Esther Mensah</name>
                                  <vaccine><name>Jean Kamara</name></vaccine><vaccine><name>Emmanuel Sow</name></vaccine>
                                </child>
                              </data>""",
                summary = """{"seed": 1, "generated": 6, "given": 0, "skipped": []}""",
            ),
            FakeCase(
                "--repeats 1..3 by default",
                "form_repeat_nested.xml", listOf("--seed", "3"),
                expected = """<data id="children_vaccines" version="2026120301">
                                <child><name>Pierre Traoré</name><vaccine><name>Sarah Sow</name></vaccine></child>
                              </data>""",
                summary = """{"seed": 3, "generated": 2, "given": 0, "skipped": []}""",
            ),
            FakeCase(
                "--repeats 0: none, not even the one a blank form starts with",
                "form_repeat_nested.xml", listOf("--seed", "1", "--repeats", "0"),
                expected = """<data id="children_vaccines" version="2026120301"/>""",
                summary = """{"seed": 1, "generated": 0, "given": 0, "skipped": []}""",
            ),
            FakeCase(
                "at least the instances the answers name, those before made up",
                "form_repeat_nested.xml", listOf("--seed", "1", "--repeats", "1"),
                answers = """{"child[2]/name": "Eve", "child[3]/name": "Max"}""",
                expected = """<data id="children_vaccines" version="2026120301">
                                <child><name>Claire Nsimba</name><vaccine><name>Pierre Kouassi</name></vaccine></child>
                                <child><name>Eve</name><vaccine><name>Joseph Diallo</name></vaccine></child>
                                <child><name>Max</name><vaccine><name>David Lukusa</name></vaccine></child>
                              </data>""",
                summary = """{"seed": 1, "generated": 4, "given": 2, "skipped": []}""",
            ),
            FakeCase(
                "the question counting a repeat (jr:count) within --repeats, its instances follow",
                "form_repeat_count.xml", listOf("--seed", "1", "--repeats", "2"),
                expected = """<data id="beds_form" version="2026120301">
                                <beds>2</beds>
                                <bed><size>Observation sans particularité</size></bed>
                                <bed><size>Activité réalisée comme prévu</size></bed>
                              </data>""",
                summary = """{"seed": 1, "generated": 3, "given": 0, "skipped": []}""",
            ),
            FakeCase(
                "answers in a counted repeat's later instances: the count given with them, the instances before made up",
                "form_repeat_count.xml", listOf("--seed", "1", "--repeats", "2"),
                answers = """{"beds": "3", "bed[3]/size": "big"}""",
                expected = """<data id="beds_form" version="2026120301">
                                <beds>3</beds>
                                <bed><size>RAS</size></bed><bed><size>Observation sans particularité</size></bed>
                                <bed><size>big</size></bed>
                              </data>""",
                summary = """{"seed": 1, "generated": 2, "given": 2, "skipped": []}""",
            ),
        )
    }
}
