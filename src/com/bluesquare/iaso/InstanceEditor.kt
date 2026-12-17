package com.bluesquare.iaso

import org.javarosa.core.model.Constants
import org.javarosa.core.model.FormDef
import org.javarosa.core.model.FormIndex
import org.javarosa.core.model.GroupDef
import org.javarosa.core.model.IFormElement
import org.javarosa.core.model.QuestionDef
import org.javarosa.core.model.data.AnswerDataFactory
import org.javarosa.core.model.data.IAnswerData
import org.javarosa.core.model.data.StringData
import org.javarosa.core.model.data.UncastData
import org.javarosa.core.model.instance.InstanceInitializationFactory
import org.javarosa.core.model.instance.TreeElement
import org.javarosa.core.model.instance.TreeReference
import org.javarosa.form.api.FormEntryController
import org.javarosa.form.api.FormEntryModel
import org.javarosa.model.xform.XFormSerializingVisitor
import org.javarosa.xform.parse.XFormParser
import org.json.JSONArray
import org.json.JSONObject
import org.opendatakit.validate.FormValidator

/**
 * Edits a saved submission the way Collect reopens one: the submission is loaded into the form definition (repeat
 * instances, metadata and root attributes kept, preloads not run again), the answers are set, everything depending on
 * them is recomputed (calculates, relevance), then the whole form is validated (required, constraints) and the
 * submission serialized - without the questions that are no longer relevant, as Collect would send it.
 *
 * Answers are keyed by their path below the root, `group/question`, with a 1-based index for repeat instances:
 * `child[2]/child_age` (`child/child_age` is the first one). A repeat instance an answer names is added if missing, with
 * those before it, where the form lets the user add one (see `createRepeats`). `null` or `""` clears an answer. Only questions can be
 * answered: not the calculates, nor the metadata, nor the read-only questions; and an answer must still be relevant
 * once all the answers are set.
 *
 * A refused edit reports every problem found, as a form shows them all (`EditException`): each answer that can't be
 * set, then each question of the whole form left required but empty or breaking its constraint.
 *
 * `new` fills a blank form instead, as Collect starts one: see there.
 */
class InstanceEditor(private val csvs: Map<String, String> = emptyMap()) {

    /**
     * `prefilled`: as in `new`, set before the answers - what the server injects (the org unit context), which Collect
     * doesn't set again on an edit but Enketo does.
     *
     * `existingProblems`: when given, the problems the submission already had (once prefilled) on questions the edit
     * doesn't answer don't refuse it: they are added there - a submission saved before its form changed can still be
     * edited elsewhere. Any other problem still refuses the edit.
     */
    fun edit(
        xform: ByteArray,
        instance: ByteArray,
        answers: JSONObject,
        prefilled: JSONObject,
        existingProblems: MutableList<EditError>?,
    ): String {
        val formDef = FormValidator.parseForm(xform, csvs)
        val saved = load(formDef, instance)
        formDef.initialize(false, InstanceInitializationFactory())
        prefill(formDef, prefilled)
        val before = existingProblems?.let { validate(formDef).map { it.code to it.path }.toSet() }
        answerAndValidate(formDef, answers, tolerated = before, tolerating = existingProblems)
        keepOriginalTexts(formDef.mainInstance.root, saved, answers.keySet())
        return String(XFormSerializingVisitor().serializeInstance(formDef.instance), Charsets.UTF_8)
    }

    /**
     * Fills a blank form the way Collect starts one, in its order: a new submission (`odk-instance-first-load`
     * actions - the defaults that are expressions, `today()`... -, preloads: `uid`, `start`...), then the prefilled
     * answers (`FormEntryActivity`'s `PRE_FILLED_ANSWERS`: by question name, else `_name`, read-only questions and
     * calculates too, a name the form doesn't have ignored), then the answers as in `edit`.
     *
     * A repeat has the instances the answers name, none if none: the one a blank form starts with (pyxform writes it
     * after the template) is removed when no answer names it - a repeat with a `jr:count` keeps what its count gives.
     * Then finalized as Collect does it: `end` is set.
     */
    fun new(xform: ByteArray, prefilled: JSONObject, answers: JSONObject): String {
        val formDef = FormValidator.parseForm(xform, csvs)
        formDef.initialize(true, InstanceInitializationFactory())
        prefill(formDef, prefilled)
        answerAndValidate(formDef, answers, removeUnnamedRepeats = true)
        // as Collect finalizing it: the post-processing preloads, the `end` timestamp
        formDef.postProcessInstance()
        return String(XFormSerializingVisitor().serializeInstance(formDef.instance), Charsets.UTF_8)
    }

    /** Collect's prefilled answers: by question name, else `_name`; a name the form doesn't have is ignored. */
    internal fun prefill(formDef: FormDef, prefilled: JSONObject) {
        for (name in prefilled.keySet()) {
            val value = if (prefilled.isNull(name)) "" else prefilled.get(name).toString()
            val element = firstNamed(formDef.mainInstance.root, name)
                ?: firstNamed(formDef.mainInstance.root, "_$name")
                ?: continue
            // Collect's FormController.answerQuestion(name, data, true): no read-only check; what depends on it follows
            formDef.setValue(prefilledData(element, value), element.ref, true)
        }
    }

    /**
     * Sets the answers, then validates the whole form: every problem found refuses the fill (`EditException`) - but
     * those `tolerated` ((code, path) already there) on a question not answered, added to `tolerating`.
     * `removeUnnamedRepeats`: see `new`.
     */
    private fun answerAndValidate(
        formDef: FormDef,
        answers: JSONObject,
        removeUnnamedRepeats: Boolean = false,
        tolerated: Set<Pair<String, String?>>? = null,
        tolerating: MutableList<EditError>? = null,
    ) {
        val questions = mutableMapOf<TreeReference, QuestionDef>()
        collectQuestions(formDef, questions)
        val errors = mutableListOf<EditError>()
        val answered = setAnswers(formDef, answers, questions, errors)
        removeRepeatsBeyondCount(formDef)
        errors += unknownItemsetChoices(formDef, answers, answered, questions)
        if (removeUnnamedRepeats) {
            // once every answer is set: the relevance of the repeats is final
            removeRepeatsOtherThan(formDef, answers.keySet())
        }
        errors += answered.filter { (_, element) -> !element.isRelevant }
            .map { (path, element) -> EditError("NOT_RELEVANT", path, "Not relevant", element.value?.displayText) }
        // a question already refused isn't reported twice
        val refused = errors.map { it.path }.toSet()
        val answeredPaths = answered.map { it.first }.toSet()
        val (kept, problems) = validate(formDef).filter { it.path !in refused }.partition {
            tolerated != null && (it.code to it.path) in tolerated && it.path !in answeredPaths
        }
        errors += problems
        // in the order the questions are declared in the XLSForm (pyxform writes the instance in that order), as the
        // form shows them - the answers' JSON keeps no order
        val order = leaves(formDef.mainInstance.root).withIndex().associate { (index, leaf) -> leaf.first to index }
        if (errors.isNotEmpty()) {
            throw EditException(errors.sortedBy { order[it.path] ?: Int.MAX_VALUE })
        }
        tolerating?.addAll(kept.sortedBy { order[it.path] ?: Int.MAX_VALUE })
    }

    /**
     * Sets each answer, the repeat instances it names first; an answer in a repeat that another answer makes relevant
     * once that one is set - round after round, a repeat in a repeat each shown by an answer taking one more. The
     * answers refused go to `errors`; returns those set, with their element.
     */
    private fun setAnswers(
        formDef: FormDef,
        answers: JSONObject,
        questions: Map<TreeReference, QuestionDef>,
        errors: MutableList<EditError>,
    ): List<Pair<String, TreeElement>> {
        fun set(paths: List<String>) = paths.mapNotNull { path ->
            try {
                setAnswer(formDef, path, answerOf(answers, path), questions)
            } catch (e: EditException) {
                errors += e.errors
                null
            }
        }
        val answered = mutableListOf<Pair<String, TreeElement>>()
        var pending = answers.keySet().toList()
        while (pending.isNotEmpty()) {
            createRepeats(formDef, pending)
            val (ready, later) = pending.partition { elementAt(formDef, it) != null }
            if (ready.isEmpty()) {
                break
            }
            answered += set(ready)
            pending = later
        }
        // the instances the form doesn't offer: UNKNOWN_QUESTION
        return answered + set(pending)
    }

    /** Sets one answer - what depends on it is recomputed -, or refuses it (`EditException`). */
    private fun setAnswer(
        formDef: FormDef,
        path: String,
        value: String,
        questions: Map<TreeReference, QuestionDef>,
    ): Pair<String, TreeElement> {
        val element = elementAt(formDef, path)
            ?: throw EditException(EditError("UNKNOWN_QUESTION", path, "No such question in this submission", value))
        val question = questions[element.ref.genericize()]
            ?: throw EditException(EditError("NOT_A_QUESTION", path, "Not a question: computed or metadata", value))
        if (!element.isEnabled) {
            throw EditException(EditError("READ_ONLY", path, "Read only", value))
        }
        formDef.setValue(answerData(formDef, path, element, question, value), element.ref, true)
        return path to element
    }

    /**
     * The answers to an itemset's select that it doesn't offer, once every answer is set (a cascade's filter reads the
     * others): JavaRosa would drop them when validating, silently. The answers as given: JavaRosa may have cleared them.
     */
    private fun unknownItemsetChoices(
        formDef: FormDef,
        answers: JSONObject,
        answered: List<Pair<String, TreeElement>>,
        questions: Map<TreeReference, QuestionDef>,
    ): List<EditError> = answered.mapNotNull { (path, element) ->
        val question = questions[element.ref.genericize()]
        val value = answerOf(answers, path)
        if (question?.dynamicChoices == null || value.isEmpty() || !element.isRelevant) null
        else unknownChoice(formDef, path, question, element, value)
    }

    /** An answer as text: `null` and `""` clear it, a number is taken as its text. */
    private fun answerOf(answers: JSONObject, path: String): String =
        if (answers.isNull(path)) "" else answers.get(path).toString()

    /** The first element named `name`, depth first, as Collect's `FormController` finds a prefilled answer's. */
    private fun firstNamed(element: TreeElement, name: String): TreeElement? {
        for (i in 0 until element.numChildren) {
            val child = element.getChildAt(i)
            if (child.mult == TreeReference.INDEX_TEMPLATE) {
                continue
            }
            if (child.name == name) {
                return child
            }
            firstNamed(child, name)?.let { return it }
        }
        return null
    }

    /** A prefilled value in the question's type; as text when it isn't one (the phone doesn't check it either). */
    private fun prefilledData(element: TreeElement, value: String): IAnswerData? {
        if (value.isEmpty()) {
            return null
        }
        return try {
            AnswerDataFactory.templateByDataType(element.dataType).cast(UncastData(value))
        } catch (e: Exception) {
            StringData(value)
        }
    }

    /**
     * Every question left required but empty or breaking its constraint: `FormDef.validate()`'s walk through the
     * form, without stopping at the first one. With the form's own constraint message (`jr:constraintMsg`) if any.
     */
    private fun validate(formDef: FormDef): List<EditError> {
        val controller = FormEntryController(FormEntryModel(formDef))
        controller.jumpToIndex(FormIndex.createBeginningOfFormIndex())
        val errors = mutableListOf<EditError>()
        while (controller.stepToNextEvent() != FormEntryController.EVENT_END_OF_FORM) {
            if (controller.model.event != FormEntryController.EVENT_QUESTION) {
                continue
            }
            val index = controller.model.formIndex
            val prompt = controller.model.questionPrompt
            val answer = prompt.answerValue
            val outcome = controller.answerQuestion(index, answer, false)
            if (outcome == FormEntryController.ANSWER_OK) {
                continue
            }
            val element = formDef.mainInstance.resolveReference(index.reference)!!
            val (code, message) = when (outcome) {
                FormEntryController.ANSWER_REQUIRED_BUT_EMPTY ->
                    "REQUIRED" to (requiredMessage(formDef, element) ?: "Answer is required")
                FormEntryController.ANSWER_CONSTRAINT_VIOLATED ->
                    "CONSTRAINT" to (prompt.getConstraintText(answer) ?: FormValidator.outcomeMessage(outcome))
                else -> "INVALID" to FormValidator.outcomeMessage(outcome)
            }
            errors += EditError(code, pathOf(element), message, answer?.displayText)
        }
        return errors
    }

    /** Collect's `FormLoaderTask.importData()`: the submission's values in a copy of the form's own instance. */
    private fun load(formDef: FormDef, instance: ByteArray): TreeElement {
        val saved = try {
            XFormParser.restoreDataModel(instance, null).root
        } catch (e: Exception) {
            throw EditException(EditError("INVALID_SUBMISSION", null, "The submission isn't valid XML: ${e.message}"))
        }
        val template = formDef.mainInstance.root.deepCopy(true)
        if (saved.name != template.name || saved.mult != 0) {
            throw EditException(
                EditError(
                    "INVALID_SUBMISSION",
                    null,
                    "The submission (<${saved.name}>) isn't one of this form (<${template.name}>)",
                )
            )
        }
        // pyxform names every root <data>: the form is told by its id (the version may differ, an older one)
        val savedId = saved.getAttributeValue(null, "id")
        val formId = template.getAttributeValue(null, "id")
        if (savedId != null && savedId != formId) {
            throw EditException(
                EditError("INVALID_SUBMISSION", null, "The submission (id $savedId) isn't one of this form (id $formId)")
            )
        }
        // also keeps the root's attributes the form doesn't know, as the server's `iasoInstance`
        template.populate(saved, formDef)
        formDef.mainInstance.root = template
        return saved
    }

    /**
     * The values the edit didn't change written as in the submission: JavaRosa would otherwise rewrite each one in its
     * own format - a `dateTime` in the server's time zone, `5.0` for `5`... - changing answers nobody touched. A saved
     * value not of its question's type (the form changed it since), which JavaRosa drops when loading, is kept as saved
     * too - unless the edit answers that question.
     */
    private fun keepOriginalTexts(root: TreeElement, saved: TreeElement, answered: Set<String>) {
        val originals = leaves(saved).mapNotNull { (path, element) -> element.value?.let { path to it.uncast().string } }
            .toMap()
        for ((path, element) in leaves(root)) {
            val original = originals[path] ?: continue
            val cast = try {
                AnswerDataFactory.templateByDataType(element.dataType).cast(UncastData(original)).uncast().string
            } catch (e: Exception) {
                null
            }
            val value = element.value?.uncast()?.string
            val unchanged = if (cast == null) value == null && path !in answered else cast == value
            if (unchanged) {
                element.setValue(UncastData(original))
            }
        }
    }

    /** Every element with no children, by path (see `pathOf()`): repeat templates left out. */
    private fun leaves(element: TreeElement, path: String = ""): Sequence<Pair<String, TreeElement>> = sequence {
        for (i in 0 until element.numChildren) {
            val child = element.getChildAt(i)
            if (child.mult == TreeReference.INDEX_TEMPLATE) {
                continue
            }
            val segment = if (child.mult > 0) "${child.name}[${child.mult + 1}]" else child.name
            val childPath = if (path.isEmpty()) segment else "$path/$segment"
            if (child.numChildren == 0) {
                yield(childPath to child)
            } else {
                yieldAll(leaves(child, childPath))
            }
        }
    }

    private fun collectQuestions(element: IFormElement, questions: MutableMap<TreeReference, QuestionDef>) {
        for (child in element.children.orEmpty()) {
            if (child is QuestionDef) {
                questions[(child.bind.reference as TreeReference).genericize()] = child
            }
            collectQuestions(child, questions)
        }
    }

    private fun elementAt(formDef: FormDef, path: String): TreeElement? {
        var element: TreeElement = formDef.mainInstance.root
        for (segment in path.trim('/').split('/')) {
            val match = SEGMENT.matchEntire(segment) ?: return null
            val (name, index) = match.destructured
            element = element.getChild(name, (index.ifEmpty { "1" }.toInt()) - 1) ?: return null
        }
        return element
    }

    private fun answerData(
        formDef: FormDef,
        path: String,
        element: TreeElement,
        question: QuestionDef,
        value: String,
    ): IAnswerData? {
        if (value.isEmpty()) {
            return null
        }
        AnswerChecks.notInXml(value)?.let {
            throw EditException(EditError("INVALID", path, "Invalid value: a character XML can't hold ($it)", value))
        }
        // static choices now; an itemset's once every answer is set (see answerAndValidate)
        if (question.dynamicChoices == null && !question.choices.isNullOrEmpty()) {
            unknownChoice(formDef, path, question, element, value)?.let { throw EditException(it) }
        }
        val data = try {
            AnswerDataFactory.templateByDataType(element.dataType).cast(UncastData(value))
        } catch (e: Exception) {
            null
        }
        if (data == null || AnswerChecks.impossible(data)) {
            throw EditException(EditError("INVALID", path, "Invalid value", value))
        }
        return data
    }

    /**
     * The form's own message for a required question left empty (`jr:requiredMsg`): the text, or its translation in the
     * form's default language (`jr:itext('...')`, as pyxform writes it for a form in several languages).
     */
    private fun requiredMessage(formDef: FormDef, element: TreeElement): String? {
        val message = element.getBindAttributeValue(JAVAROSA, "requiredMsg") ?: return null
        val itext = ITEXT.matchEntire(message.trim()) ?: return message
        val localizer = formDef.localizer ?: return null
        return localizer.getRawText(localizer.defaultLocale ?: localizer.locale, itext.groupValues[1])
    }

    /**
     * `UNKNOWN_CHOICE` when the value names a choice the select doesn't offer there - its static choices, or its
     * itemset's given the other answers -, else null. A select_one's value is one choice name, which
     * may have spaces (pyxform allows it); a select_multiple's, its choice names separated by spaces (pyxform refuses a
     * space in them). With what may have been meant (see [ChoiceSuggestions]) and the choices offered, the first ones
     * only.
     */
    private fun unknownChoice(
        formDef: FormDef,
        path: String,
        question: QuestionDef,
        element: TreeElement,
        value: String,
    ): EditError? {
        val offered = question.dynamicChoices?.getChoices(formDef, element.ref) ?: question.choices.orEmpty()
        val offeredNames = offered.map { it.value }.toSet()
        val selected = if (question.controlType == Constants.CONTROL_SELECT_ONE) listOf(value) else value.split(' ')
        val unknown = selected.filter { it.isNotEmpty() && it !in offeredNames }
        if (unknown.isEmpty()) {
            return null
        }
        val localizer = formDef.localizer
        val choices = offered.map { choice ->
            // an itemset's label is an itext id (pyxform's in several languages) or the text itself
            val itext = choice.textID?.let { id ->
                localizer?.availableLocales.orEmpty().mapNotNull { locale -> localizer?.getRawText(locale, id) }
            }.orEmpty()
            ChoiceSuggestions.Choice(choice.value, listOfNotNull(choice.labelInnerText) + itext)
        }
        val suggestions = ChoiceSuggestions.suggest(unknown, choices)
        val names = choices.map { it.name }
        return EditError(
            "UNKNOWN_CHOICE", path,
            "Unknown choice(s): ${unknown.joinToString(", ")}; ${ChoiceSuggestions.hint(suggestions, names)}", value,
            suggestions = suggestions, choices = names.take(ChoiceSuggestions.MAX_CHOICES_LISTED),
            choicesCount = names.size,
        )
    }

    /**
     * Creates the repeat instances the paths name, and those before them (`child[3]/name`: `child`, `child[2]`,
     * `child[3]`), as Collect's "Add" does: walking the form, only where it offers one - a relevant repeat without a
     * `jr:count`. An instance it doesn't offer stays missing: its answers are then `UNKNOWN_QUESTION`.
     */
    private fun createRepeats(formDef: FormDef, paths: Collection<String>) {
        val wanted = paths.flatMap { instancesUpTo(it) }.toSet()
        if (wanted.isEmpty()) {
            return
        }
        val controller = FormEntryController(FormEntryModel(formDef))
        controller.jumpToIndex(FormIndex.createBeginningOfFormIndex())
        var event = controller.stepToNextEvent()
        while (event != FormEntryController.EVENT_END_OF_FORM) {
            // the reference is the instance it would add
            if (event == FormEntryController.EVENT_PROMPT_NEW_REPEAT &&
                pathOf(controller.model.formIndex.reference) in wanted
            ) {
                // the walk then goes into the new instance, where its nested repeats are offered in turn
                controller.newRepeat()
            }
            event = controller.stepToNextEvent()
        }
    }

    /**
     * Removes the repeat instances the paths don't name (see `instancesUpTo`), but those of a repeat with a `jr:count`.
     * As Collect's "Remove": what depends on them follows. An instance a path names is never renumbered: the ones
     * before it are named too.
     */
    private fun removeRepeatsOtherThan(formDef: FormDef, paths: Collection<String>) {
        val wanted = paths.flatMap { instancesUpTo(it) }.toSet()
        removeRepeatsWhere(formDef) { index, repeat ->
            repeat.countReference == null && pathOf(index.reference) !in wanted
        }
    }

    /**
     * Removes the instances of a repeat with a `jr:count` beyond its count, with their answers, as Collect does when
     * the count goes down: 0, a negative count or none leaves none. (The walk itself adds those missing up to it.)
     */
    private fun removeRepeatsBeyondCount(formDef: FormDef) {
        removeRepeatsWhere(formDef) { index, repeat ->
            // JavaRosa's contextualizing throws on a repeat without a count
            val count = repeat.countReference?.let {
                val node = formDef.mainInstance.resolveReference(repeat.getConextualizedCountReference(index.reference))
                // no answer counts as 0, as JavaRosa reads it
                node?.value?.uncast()?.string?.toDoubleOrNull() ?: 0.0
            }
            count != null && instanceNumber(index) >= count
        }
    }

    /**
     * The 0-based number of the repeat instance an index is on, in its own repeat: `index.instanceIndex` is the
     * outermost repeat's, so in a repeat in another it gives the outer instance's number.
     */
    private fun instanceNumber(index: FormIndex): Int = index.reference.getMultiplicity(index.reference.size() - 1)

    /** Removes each repeat instance `remove` says, walking the form as Collect: the instance's index, its repeat. */
    private fun removeRepeatsWhere(formDef: FormDef, remove: (FormIndex, GroupDef) -> Boolean) {
        do {
            // each removal changes the indexes after it: walk again from the start
            val controller = FormEntryController(FormEntryModel(formDef))
            controller.jumpToIndex(FormIndex.createBeginningOfFormIndex())
            var removed = false
            var event = controller.stepToNextEvent()
            while (event != FormEntryController.EVENT_END_OF_FORM && !removed) {
                val index = controller.model.formIndex
                if (event == FormEntryController.EVENT_REPEAT && remove(index, formDef.getChild(index) as GroupDef)) {
                    formDef.deleteRepeat(index)
                    removed = true
                }
                event = controller.stepToNextEvent()
            }
        } while (removed)
    }

    /** The instances a path goes through, with those before them: `a[2]/b[2]/q` → `a`, `a[2]`, `a[2]/b`, `a[2]/b[2]`. */
    private fun instancesUpTo(path: String): List<String> {
        val instances = mutableListOf<String>()
        var parent = ""
        for (segment in path.trim('/').split('/').dropLast(1)) {
            val (name, index) = SEGMENT.matchEntire(segment)?.destructured ?: return instances
            val prefix = if (parent.isEmpty()) "" else "$parent/"
            for (n in 1..index.ifEmpty { "1" }.toInt()) {
                instances += if (n == 1) "$prefix$name" else "$prefix$name[$n]"
            }
            parent = "$prefix$segment"
        }
        return instances
    }

    /** In the syntax of the answers' keys: below the root, `[n]` from the 2nd repeat instance on. */
    private fun pathOf(element: TreeElement): String = pathOf(element.ref)

    internal fun pathOf(ref: TreeReference): String {
        return (1 until ref.size()).joinToString("/") { level ->
            val multiplicity = ref.getMultiplicity(level)
            if (multiplicity > 0) "${ref.getName(level)}[${multiplicity + 1}]" else ref.getName(level)
        }
    }

    /**
     * One problem of a refused edit. `code`: `UNKNOWN_QUESTION`, `NOT_A_QUESTION`, `READ_ONLY`, `UNKNOWN_CHOICE`,
     * `INVALID` (not a value of the question's type), `NOT_RELEVANT`, `REQUIRED`, `CONSTRAINT`, `INVALID_SUBMISSION`
     * (not a submission of this form: no `path`). `answer`: the value refused, when there is one.
     * `UNKNOWN_CHOICE` also gives the choice names that may have been meant (`suggestions`, best first), and the
     * choices offered there: the first [ChoiceSuggestions.MAX_CHOICES_LISTED] (`choices`), of `choicesCount`.
     */
    data class EditError(
        val code: String,
        val path: String?,
        private val message: String,
        private val answer: String? = null,
        private val suggestions: List<String>? = null,
        private val choices: List<String>? = null,
        private val choicesCount: Int? = null,
    ) {
        fun toJson(): JSONObject = JSONObject().put("code", code).put("path", path).put("message", message)
            .put("answer", answer).apply {
                if (choices != null) {
                    put("suggestions", JSONArray(suggestions.orEmpty()))
                    put("choices", JSONArray(choices))
                    put("choices_count", choicesCount)
                    put("choices_truncated", choices.size < (choicesCount ?: 0))
                }
            }
    }

    /** A refused edit, as `{"refused": true, "errors": [{"code", "path", "message", "answer"}, ...]}`. */
    class EditException(val errors: List<EditError>) : RuntimeException(
        JSONObject().put("refused", true).put("errors", JSONArray(errors.map { it.toJson() })).toString(0)
    ) {
        constructor(error: EditError) : this(listOf(error))
    }

    companion object {
        private const val JAVAROSA = "http://openrosa.org/javarosa"
        private val ITEXT = Regex("""jr:itext\('([^']+)'\)""")
        private val SEGMENT = Regex("""([^\[\]]+)(?:\[([1-9]\d*)])?""")
    }
}
