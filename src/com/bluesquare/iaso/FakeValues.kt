package com.bluesquare.iaso

import org.javarosa.core.model.Constants
import org.javarosa.core.model.RangeQuestion
import org.javarosa.core.model.SelectChoice
import org.javarosa.core.model.condition.pivot.IntegerRangeHint
import org.javarosa.core.model.condition.pivot.RangeHint
import org.javarosa.form.api.FormEntryPrompt
import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random

/**
 * A plausible answer to one question, as text (see `fake` in the README): among the choices offered, within the bounds
 * the constraint gives (JavaRosa's `RangeHint`, as Collect shows them), or chosen by the question's name or label for a
 * text. Null for a question no value can be made up for: a file, a select without any choice.
 *
 * Made-up data only: the names, places and phrases below are lists of common words, not people or places.
 */
class FakeValues(
    private val random: Random,
    private val centerLat: Double,
    private val centerLon: Double,
    private val today: LocalDate = LocalDate.now(),
) {

    private val fakePattern = FakePattern(random)

    /**
     * `count`: the question gives a repeat its number of instances (`jr:count`): an integer within it. `future`: a
     * date after today rather than before. `patterns`: its constraint's `regex(., '...')`, that a text matches.
     */
    fun valueFor(
        prompt: FormEntryPrompt,
        name: String,
        count: IntRange? = null,
        future: Boolean = false,
        patterns: List<Regex> = emptyList(),
    ): String? = when (prompt.controlType) {
        Constants.CONTROL_SELECT_ONE -> selectOne(prompt.selectChoices.orEmpty())?.value
        Constants.CONTROL_SELECT_MULTI -> several(prompt.selectChoices.orEmpty())
        Constants.CONTROL_RANK -> prompt.selectChoices.orEmpty().shuffled(random).joinToString(" ") { it.value }
            .ifEmpty { null }
        Constants.CONTROL_RANGE -> range(prompt.question as RangeQuestion)
        Constants.CONTROL_TRIGGER -> "OK"
        in FILES -> null
        else -> byType(prompt, name, count, future, patterns)
    }

    private fun byType(prompt: FormEntryPrompt, name: String, count: IntRange?, future: Boolean, patterns: List<Regex>): String? =
        when (prompt.dataType) {
        Constants.DATATYPE_INTEGER, Constants.DATATYPE_LONG -> fakePattern.fit(integer(prompt, name, count), patterns)
        Constants.DATATYPE_DECIMAL -> decimal(prompt, name)
        in DATES -> dateOrTime(prompt.dataType, future)
        in GEOMETRIES -> geometry(prompt.dataType)
        Constants.DATATYPE_BARCODE -> List(12) { random.nextInt(10) }.joinToString("")
        Constants.DATATYPE_BINARY -> null
        else -> fakePattern.fit(text(name, prompt.longText.orEmpty()), patterns)
    }

    /** A point, or 4 for a trace, 5 for a shape (closed). */
    private fun geometry(dataType: Int): String = when (dataType) {
        Constants.DATATYPE_GEOPOINT -> point(withAccuracy = true)
        Constants.DATATYPE_GEOTRACE -> List(4) { point(withAccuracy = false) }.joinToString(";")
        else -> List(4) { point(withAccuracy = false) }.let { it + it.first() }.joinToString(";")
    }

    /**
     * A yes/no question's yes 4 times in 5, so that what it shows gets answered too (the fake is for testing the
     * form): a yes (`1`, `oui`...) with a no (`0`, `non`...) among the choices, not codes `1` to `4`; else as [pick].
     */
    private fun selectOne(choices: List<SelectChoice>): SelectChoice? {
        val yes = choices.firstOrNull { normalized(it.value) in YES }
        val yesNo = yes != null && choices.any { normalized(it.value) in NO }
        return if (yesNo && random.nextInt(5) != 0) yes else pick(choices)
    }

    /** A choice, an "other" one 1 time in 5 only (when there are others). */
    private fun pick(choices: List<SelectChoice>): SelectChoice? {
        val (others, usual) = choices.partition(::isOther)
        val pool = if (usual.isEmpty() || (others.isNotEmpty() && random.nextInt(5) == 0)) choices else usual
        return pool.randomOrNull(random)
    }

    /** 1 to 3 choices, in the order of the form. */
    private fun several(choices: List<SelectChoice>): String? {
        val chosen = mutableSetOf<SelectChoice>()
        repeat(random.nextInt(1, minOf(3, choices.size).coerceAtLeast(1) + 1)) {
            pick(choices.filter { it !in chosen })?.let(chosen::add)
        }
        return choices.filter { it in chosen }.joinToString(" ") { it.value }.ifEmpty { null }
    }

    private fun isOther(choice: SelectChoice): Boolean =
        normalized(choice.value) in OTHER_CHOICES || normalized(choice.labelInnerText.orEmpty()).startsWith("autre")

    private fun range(question: RangeQuestion): String {
        // JavaRosa gives a range its start, end and step (1, 10, 1 by default)
        val start = question.rangeStart
        val end = question.rangeEnd
        val step = question.rangeStep.abs()
        val low = start.min(end)
        val high = start.max(end)
        val steps = (high - low).divide(step, 0, java.math.RoundingMode.DOWN).toInt()
        return (low + step * BigDecimal(random.nextInt(steps + 1))).stripTrailingZeros().toPlainString()
    }

    /**
     * Within the range the question's name or label gives (see [quantity]; `count` for a repeat's count), narrowed to
     * the constraint's bounds when JavaRosa can read them.
     */
    private fun integer(prompt: FormEntryPrompt, name: String, count: IntRange?): String {
        val range = withinBounds(count ?: quantity(name, prompt.longText.orEmpty()), hintOf(prompt, IntegerRangeHint()))
        return random.nextInt(range.first, maxOf(range.first, range.last) + 1).toString()
    }

    /**
     * As [integer], 1 or 2 decimals: JavaRosa's `DecimalRangeHint` gives no bounds (`. > 2 and . < 5`), its
     * `IntegerRangeHint` does, as whole numbers.
     */
    private fun decimal(prompt: FormEntryPrompt, name: String): String {
        val range = withinBounds(quantity(name, prompt.longText.orEmpty()), hintOf(prompt, IntegerRangeHint()))
        val value = range.first + random.nextDouble() * (range.last - range.first)
        return BigDecimal(value).setScale(random.nextInt(1, 3), java.math.RoundingMode.HALF_UP).toPlainString()
    }

    /**
     * The range of a number by the words of its name, else of its label: a year, an age, a percentage, a large
     * quantity (a population, a cost...), else a count (0..20).
     */
    private fun quantity(name: String, label: String): IntRange {
        val kind = numberKindOf(words(name)) ?: numberKindOf(words(label))
        return when (kind) {
            NumberKind.YEAR -> today.year - 5..today.year
            NumberKind.AGE -> 0..80
            NumberKind.PERCENT -> 0..100
            NumberKind.LARGE -> 100..5000
            null -> 0..20
        }
    }

    private fun numberKindOf(words: Set<String>): NumberKind? =
        NUMBER_KINDS.firstOrNull { (_, keys) -> keys.any(words::contains) }?.first

    /**
     * The range narrowed to the constraint's bounds (included). When they leave none of it: below it, from 0 to the
     * maximum (`. <= 50` with 100..5000 gives 0..50, `. <= -1` gives -1); above it, as wide as the range from the
     * minimum (`. >= 2030` with 2021..2026 gives 2030..2035).
     */
    private fun withinBounds(range: IntRange, hint: IntegerRangeHint?): IntRange {
        val min = hint?.min?.value?.let { (it as Int) + if (hint.isMinInclusive) 0 else 1 }
        val max = hint?.max?.value?.let { (it as Int) - if (hint.isMaxInclusive) 0 else 1 }
        val narrowed = maxOf(range.first, min ?: range.first)..minOf(range.last, max ?: range.last)
        return when {
            !narrowed.isEmpty() -> narrowed
            min == null -> minOf(0, max!!)..max
            else -> min..minOf(min + (range.last - range.first), max ?: Int.MAX_VALUE)
        }
    }

    /**
     * In the last 30 days, or the next 30 (`future`: the later tries, for a constraint like `. >= today()`).
     * JavaRosa reads no bounds from a date's constraint (`today()`, `date('...')`).
     */
    private fun date(future: Boolean): LocalDate =
        if (future) today.plusDays(random.nextLong(1, DATE_SPAN + 1)) else today.minusDays(random.nextLong(DATE_SPAN + 1))

    private fun time(): String = "%02d:%02d:00".format(Locale.ROOT, random.nextInt(7, 18), random.nextInt(12) * 5)

    /** Within ~3 km of the center; `lat lon altitude accuracy`, or `lat lon 0 0` for a trace or shape's points. */
    private fun point(withAccuracy: Boolean): String {
        val lat = centerLat + random.nextDouble(-POINT_SPREAD, POINT_SPREAD)
        val lon = centerLon + random.nextDouble(-POINT_SPREAD, POINT_SPREAD)
        return if (withAccuracy) "%.6f %.6f %d %d".format(Locale.ROOT, lat, lon, random.nextInt(0, 500), random.nextInt(5, 21))
        else "%.6f %.6f 0 0".format(Locale.ROOT, lat, lon)
    }

    /** By the name's words, else the label's: the first kind in [TEXT_KINDS] one of them names. */
    private fun dateOrTime(dataType: Int, future: Boolean): String = when (dataType) {
        Constants.DATATYPE_DATE -> date(future).toString()
        Constants.DATATYPE_TIME -> time()
        else -> "${date(future)}T${time()}"
    }

    private fun text(name: String, label: String): String {
        val kind = kindOf(words(name)) ?: kindOf(words(label)) ?: TextKind.SENTENCE
        return when (kind) {
            TextKind.PHONE -> "0" + random.nextInt(8, 10) + List(8) { random.nextInt(10) }.joinToString("")
            TextKind.EMAIL -> "${normalized(FIRST_NAMES.random(random))}.${normalized(LAST_NAMES.random(random))}@example.org"
            TextKind.PERSON -> "${FIRST_NAMES.random(random)} ${LAST_NAMES.random(random)}"
            TextKind.CODE -> code()
            else -> TEXTS.getValue(kind).random(random)
        }
    }

    /** A lot, register or plate number: `KN-4827`, 2 letters and 4 digits. */
    private fun code(): String =
        List(2) { random.nextInt('A'.code, 'Z'.code + 1).toChar() }.joinToString("") + "-" + random.nextInt(1000, 10000)

    private fun kindOf(words: Set<String>): TextKind? = TEXT_KINDS.firstOrNull { (_, keys) -> keys.any(words::contains) }?.first

    enum class NumberKind { YEAR, AGE, PERCENT, LARGE }

    enum class TextKind { PHONE, EMAIL, OTHER, CODE, PERSON, PLACE, SENTENCE }

    companion object {
        private const val DATE_SPAN = 30L
        private const val POINT_SPREAD = 0.03
        private val DATES = setOf(Constants.DATATYPE_DATE, Constants.DATATYPE_TIME, Constants.DATATYPE_DATE_TIME)
        private val GEOMETRIES = setOf(Constants.DATATYPE_GEOPOINT, Constants.DATATYPE_GEOTRACE, Constants.DATATYPE_GEOSHAPE)
        private val FILES = setOf(
            Constants.CONTROL_UPLOAD, Constants.CONTROL_IMAGE_CHOOSE, Constants.CONTROL_AUDIO_CAPTURE,
            Constants.CONTROL_VIDEO_CAPTURE, Constants.CONTROL_FILE_CAPTURE, Constants.CONTROL_OSM_CAPTURE,
        )
        private val YES = setOf("1", "1.0", "yes", "oui", "true", "y", "o")
        private val NO = setOf("0", "0.0", "no", "non", "false", "n")
        private val OTHER_CHOICES = setOf("other", "others", "autre", "autres", "99", "-99")

        /** In this order: `annee_source_population` is a year, `taux_croissance_population` a percentage. */
        private val NUMBER_KINDS = listOf(
            NumberKind.YEAR to setOf("annee", "year"),
            NumberKind.AGE to setOf("age", "ages"),
            NumberKind.PERCENT to setOf("taux", "pourcentage", "percent", "percentage", "rate", "proportion"),
            NumberKind.LARGE to setOf(
                "population", "pop", "habitants", "inhabitants", "menages", "households", "budget", "cout", "couts",
                "cost", "prix", "price", "montant", "amount", "salaire", "salary",
            ),
        )

        /** In this order: `tel_responsable` is a phone number, `nom_autre` a phrase, `numero_lot` a code. */
        private val TEXT_KINDS = listOf(
            TextKind.PHONE to setOf("tel", "telephone", "phone", "gsm", "mobile", "whatsapp", "cellulaire", "cel", "cell", "portable"),
            TextKind.EMAIL to setOf("mail", "email", "courriel"),
            TextKind.OTHER to setOf("autre", "other", "preciser", "precisez", "specify", "precision"),
            TextKind.CODE to setOf(
                "code", "num", "numero", "number", "lot", "lots", "immat", "immatriculation", "matricule", "bordereau",
                "bl", "reference", "registre",
            ),
            TextKind.PERSON to setOf(
                "nom", "name", "prenom", "postnom", "firstname", "lastname", "surname", "responsable", "chef",
                "contact", "agent", "enqueteur", "interviewer",
            ),
            TextKind.PLACE to setOf(
                "village", "localite", "quartier", "avenue", "adresse", "address", "lieu", "ville", "commune",
                "location", "place",
            ),
        )
        private val FIRST_NAMES = listOf(
            "Marie", "Jean", "Amina", "Joseph", "Grâce", "Paul", "Fatou", "David", "Esther", "Patrick", "Sarah",
            "Emmanuel", "Claire", "Moussa", "Ruth", "Pierre", "Aline", "Samuel",
        )
        private val LAST_NAMES = listOf(
            "Ngoma", "Diallo", "Mukendi", "Mensah", "Kouassi", "Ndiaye", "Okafor", "Dupont", "Martin", "Banda",
            "Moreau", "Sow", "Kamara", "Lukusa", "Nsimba", "Traoré",
        )
        /** Made up, descriptive: not the name of a real locality, an org unit maybe. */
        private val PLACES = listOf(
            "Les Acacias", "Colline Bleue", "Les Manguiers", "Bois-Joli", "Les Palmiers", "Source Claire", "Pont-Rouge",
            "Mont-Fleuri", "Bonne-Espérance", "Quatre-Chemins", "Val-Doré", "Clair-Matin",
        )
        private val PHRASES = listOf(
            "Manque de personnel", "Route impraticable en saison des pluies", "Rupture de stock",
            "Absence de moyen de transport", "Retard de la paie", "Panne d'électricité",
        )
        private val SENTENCES = listOf(
            "RAS", "Observation sans particularité", "Activité réalisée comme prévu",
            "À vérifier lors de la prochaine visite", "Données confirmées avec le responsable",
        )
        private val TEXTS = mapOf(TextKind.PLACE to PLACES, TextKind.OTHER to PHRASES, TextKind.SENTENCE to SENTENCES)

        /** Lowercase, without accents: `Téléphone` → `telephone`. */
        fun normalized(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)

        /** The words of a name or label, also without a number at the end: `nom_chef-Village2` → nom, chef, village2, village. */
        fun words(text: String): Set<String> =
            normalized(text).split(Regex("[^a-z0-9]+")).flatMap { listOf(it, it.trimEnd { c -> c.isDigit() }) }.toSet()

        /** The constraint's bounds as Collect reads them, or null when it has none JavaRosa can read. */
        private fun <T : RangeHint<*>> hintOf(prompt: FormEntryPrompt, hint: T): T? = try {
            prompt.requestConstraintHint(hint)
            hint
        } catch (e: Exception) {
            null
        }
    }
}
