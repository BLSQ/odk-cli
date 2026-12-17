package com.bluesquare.iaso

import org.javarosa.core.model.FormDef
import org.javarosa.core.model.FormIndex
import org.javarosa.core.model.GroupDef
import org.javarosa.core.model.IFormElement
import org.javarosa.core.model.data.AnswerDataFactory
import org.javarosa.core.model.data.IAnswerData
import org.javarosa.core.model.data.UncastData
import org.javarosa.core.model.instance.InstanceInitializationFactory
import org.javarosa.core.model.instance.TreeReference
import org.javarosa.form.api.FormEntryController
import org.javarosa.form.api.FormEntryModel
import org.javarosa.form.api.FormEntryPrompt
import org.javarosa.xpath.XPathConditional
import org.json.JSONArray
import org.json.JSONObject
import org.opendatakit.validate.FormValidator
import kotlin.random.Random

/**
 * `fake`: a new submission with every question a form client would show answered - plausible values made up for those
 * not answered (see [FakeValues]).
 *
 * The form is walked as a form client steps through it, from the blank form prefilled: each question shown and not
 * read-only gets its answer from `answers`, else keeps the value it has (a default, a setvalue, prefilled), else a
 * made-up one the engine accepts (its constraint, given the answers before it; [TRIES] tries), and a repeat without a
 * `jr:count` its number of instances (`repeats`, at least as many as the answers name). Then all the answers, given and
 * made up, go through `new`: recomputed, validated, serialized as in `new`. A made-up answer `new` refuses (made not
 * relevant or broken by an answer after it) is left out. Any other refusal may come from the values made up (a "no"
 * hiding an answer given): the form is walked again, new values made up; refused as in `new` after [WALKS] walks.
 */
class Faker(private val csvs: Map<String, String> = emptyMap(), private val options: Options) {

    data class Options(
        val seed: Long,
        val repeats: IntRange = 1..3,
        val centerLat: Double = 0.0,
        val centerLon: Double = 0.0,
        val marker: String? = null,
    )

    /** A question left unanswered: no value passed its constraint, or none can be made up (a file...). */
    data class Skipped(val path: String, val message: String) {
        fun toJson(): JSONObject = JSONObject().put("path", path).put("message", message)
    }

    /** The submission, and what was made up: `{"seed", "generated", "given", "skipped": [{"path", "message"}]}`. */
    class Result(
        val xml: String,
        private val seed: Long,
        private val generated: Int,
        private val given: Int,
        private val skipped: List<Skipped>,
    ) {
        fun summary(): JSONObject = JSONObject().put("seed", seed).put("generated", generated).put("given", given)
            .put("skipped", JSONArray(skipped.map { it.toJson() }))
    }

    private val random = Random(options.seed)
    private val values = FakeValues(random, options.centerLat, options.centerLon)

    fun fake(xform: ByteArray, prefilled: JSONObject, answers: JSONObject): Result {
        val prefilledWithMarker = withMarker(prefilled)
        var walks = 1
        while (true) {
            val walk = Walk(answers)
            walk.run(xform, prefilledWithMarker)
            try {
                val xml = fill(xform, prefilledWithMarker, answers, walk)
                return Result(xml, options.seed, walk.generated.size, answers.length(), walk.skipped)
            } catch (e: InstanceEditor.EditException) {
                // the made-up answers may be why (a "no" hiding an answer given): made up again
                if (walks++ >= WALKS || walk.generated.isEmpty()) throw e
            }
        }
    }

    /** The marker in `deviceid` and the other device metadata the form has, unless prefilled. */
    private fun withMarker(prefilled: JSONObject): JSONObject {
        val result = JSONObject(prefilled.toMap())
        options.marker?.let { marker -> DEVICE_METADATA.filterNot(result::has).forEach { result.put(it, marker) } }
        return result
    }

    /**
     * `new` on the answers given and made up. A made-up answer it refuses is dropped and `new` runs again; a problem
     * on a question left unanswered (`skipped`) is `NOT_GENERATED`; any other refuses the fake.
     */
    private fun fill(xform: ByteArray, prefilled: JSONObject, answers: JSONObject, walk: Walk): String {
        val editor = InstanceEditor(csvs)
        while (true) {
            val all = JSONObject(answers.toMap()).apply { walk.generated.forEach { (path, value) -> put(path, value) } }
            try {
                return editor.new(xform, prefilled, all)
            } catch (e: InstanceEditor.EditException) {
                val dropped = e.errors.filter { it.path in walk.generated }
                if (dropped.isEmpty()) throw withSkipped(e, walk.skipped)
                dropped.forEach { walk.drop(it) }
            }
        }
    }

    private fun withSkipped(e: InstanceEditor.EditException, skipped: List<Skipped>): InstanceEditor.EditException {
        val reasons = skipped.associate { it.path to it.message }
        return InstanceEditor.EditException(e.errors.map { error ->
            reasons[error.path]?.let { InstanceEditor.EditError("NOT_GENERATED", error.path, it) } ?: error
        })
    }

    /** One walk through the form: the made-up answers, by path, and the questions left unanswered. */
    private inner class Walk(private val answers: JSONObject) {
        val generated = linkedMapOf<String, String>()
        val skipped = mutableListOf<Skipped>()
        private val repeats = RepeatPlan(random, options.repeats, answers.keySet())
        private var counts = emptySet<TreeReference>()

        fun run(xform: ByteArray, prefilled: JSONObject) {
            val formDef = FormValidator.parseForm(xform, csvs)
            formDef.initialize(true, InstanceInitializationFactory())
            val editor = InstanceEditor(csvs)
            editor.prefill(formDef, prefilled)
            counts = countReferences(formDef)
            val controller = FormEntryController(FormEntryModel(formDef))
            controller.jumpToIndex(FormIndex.createBeginningOfFormIndex())
            var event = controller.stepToNextEvent()
            while (event != FormEntryController.EVENT_END_OF_FORM) {
                val index = controller.model.formIndex
                val path = editor.pathOf(index.reference)
                when (event) {
                    FormEntryController.EVENT_REPEAT -> repeats.entered(path, isFree(formDef, index))
                    FormEntryController.EVENT_PROMPT_NEW_REPEAT -> if (repeats.wants(path)) controller.newRepeat()
                    FormEntryController.EVENT_QUESTION -> answer(controller, path)
                }
                event = controller.stepToNextEvent()
            }
        }

        /** A dropped made-up answer: one `new` found not relevant, or breaking a constraint once all are set. */
        fun drop(error: InstanceEditor.EditError) {
            val path = error.path ?: return
            generated.remove(path)
            if (error.code != "NOT_RELEVANT") skipped += Skipped(path, "Made up, then refused: ${error.code}")
        }

        /** The questions giving a repeat its number of instances (`jr:count`), generic. */
        private fun countReferences(element: IFormElement): Set<TreeReference> = element.children.orEmpty().flatMap { child ->
            val own = (child as? GroupDef)?.countReference?.reference as? TreeReference
            listOfNotNull(own?.genericize()) + countReferences(child)
        }.toSet()

        private fun isFree(formDef: FormDef, index: FormIndex) = (formDef.getChild(index) as GroupDef).countReference == null

        private fun answer(controller: FormEntryController, path: String) {
            val prompt = controller.model.questionPrompt
            if (prompt.isReadOnly || !repeats.within(path)) return
            if (answers.has(path)) {
                // set now for what follows (relevance, choice filters); `new` reports it if refused
                val value = if (answers.isNull(path)) "" else answers.get(path).toString()
                cast(prompt, value)?.let { controller.answerQuestion(controller.model.formIndex, it, true) }
                return
            }
            // a value the form (default, setvalue) or `-p` gives is kept
            if (prompt.answerValue == null) generate(controller, prompt, path)
        }

        private fun generate(controller: FormEntryController, prompt: FormEntryPrompt, path: String) {
            val reference = controller.model.formIndex.reference
            val count = options.repeats.takeIf { reference.genericize() in counts }
            val patterns = patternsOf(constraintXPath(controller).orEmpty())
            repeat(TRIES) { attempt ->
                val value = values.valueFor(prompt, reference.nameLast, count, future = attempt >= TRIES / 2, patterns)
                    ?: return skip(path, "No value can be made up for this question")
                val data = cast(prompt, value) ?: return@repeat
                if (controller.answerQuestion(controller.model.formIndex, data, true) == FormEntryController.ANSWER_OK) {
                    generated[path] = value
                    return
                }
            }
            skip(path, "No value made up passed the constraint in $TRIES tries: ${constraintOf(controller, prompt)}")
        }

        /** The form's message for the constraint, else the constraint itself. */
        private fun constraintOf(controller: FormEntryController, prompt: FormEntryPrompt): String =
            prompt.constraintText ?: constraintXPath(controller) ?: "-"

        private fun constraintXPath(controller: FormEntryController): String? =
            (
                controller.model.form.mainInstance.resolveReference(controller.model.formIndex.reference)
                    ?.constraint?.constraint as? XPathConditional
                )?.xpath?.trim()

        private fun skip(path: String, message: String) {
            skipped += Skipped(path, message)
        }

        private fun cast(prompt: FormEntryPrompt, value: String): IAnswerData? = try {
            if (value.isEmpty()) null else AnswerDataFactory.templateByDataType(prompt.dataType).cast(UncastData(value))
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val TRIES = 20
        const val WALKS = 10
        private val DEVICE_METADATA = listOf("deviceid", "imei", "simserial", "subscriberid")
        private val REGEX_CALL = Regex("""regex\(\s*\.\s*,\s*(['"])(.*?)\1\s*\)""")

        /** The patterns of a constraint's `regex(., '...')` calls on the question itself; one Java can't read is left out. */
        internal fun patternsOf(constraint: String): List<Regex> = REGEX_CALL.findAll(constraint).mapNotNull {
            runCatching { Regex(it.groupValues[2]) }.getOrNull()
        }.toList()
    }
}

/**
 * How many instances each repeat without a `jr:count` gets: within `range`, at least as many as the answers name. A
 * repeat is told by the path of its first instance (`child`, `child[2]/vaccine`), the instances by their number.
 */
class RepeatPlan(private val random: Random, private val range: IntRange, answered: Collection<String>) {
    private val named = mutableMapOf<String, Int>()
    private val counts = mutableMapOf<String, Int>()
    private val free = mutableSetOf<String>()

    init {
        for (path in answered) {
            instancesOf(path).forEach { (repeat, number) -> named.merge(repeat, number, ::maxOf) }
        }
    }

    /** An instance entered: the blank form's first, or one added. */
    fun entered(instance: String, isFree: Boolean) {
        if (isFree) free += split(instance).first
    }

    /** Whether to add the instance a form client offers to add. */
    fun wants(instance: String): Boolean {
        val (repeat, number) = split(instance)
        free += repeat
        return number <= count(repeat)
    }

    /** Whether a question is in instances the plan keeps: the blank form's first one is there even for 0. */
    fun within(path: String): Boolean = instancesOf(path).all { (repeat, number) -> repeat !in free || number <= count(repeat) }

    private fun count(repeat: String): Int = counts.getOrPut(repeat) {
        maxOf(if (range.isEmpty()) 0 else random.nextInt(range.first, range.last + 1), named[repeat] ?: 0)
    }

    companion object {
        private val SEGMENT = Regex("""^(.*?)\[([1-9]\d*)]$""")

        /** `a[2]/b[3]` → (`a[2]/b`, 3); `a[2]/b` → (`a[2]/b`, 1). */
        fun split(instance: String): Pair<String, Int> {
            val match = SEGMENT.matchEntire(instance) ?: return instance to 1
            return match.groupValues[1] to match.groupValues[2].toInt()
        }

        /** The instances a question's path goes through, if they are repeats: `a[2]/b/q` → (a, 2), (a[2]/b, 1). */
        fun instancesOf(path: String): List<Pair<String, Int>> {
            val segments = path.trim('/').split('/').dropLast(1)
            return segments.indices.map { split(segments.subList(0, it + 1).joinToString("/")) }
        }
    }
}
