package com.bluesquare.iaso

import com.beust.jcommander.JCommander
import com.bluesquare.iaso.usecase.EvaluateLogic
import com.charleskorn.kaml.*
import org.json.JSONObject
import org.opendatakit.validate.FormValidator
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import kotlin.system.exitProcess

class EntityWorkflowValidator(
    inputStream: InputStream,
) {
    private val formValidator = FormValidator()
    private val yaml = Yaml.default.parseToYamlNode(inputStream)

    fun validate() {
        val workflow = yaml["workflow"]
        val changes = workflow["changes"]
        val followUps = workflow["follow_ups"]
        val forms = yaml["forms"]
        val attachments = yaml["form_attachments"]
        val profileForm = forms[yaml["profile_form"].content].content

        val profileXml = formValidator.validate(profileForm.toByteArray(), yaml["profile"].asMap().toJSON())
        var profile = getFormContent(profileXml)
        checkResult(
            formId = "profile",
            formValues = profile,
            checks = yaml["checks"].asMap()
        )
        yaml["steps"].yamlList.items.forEachIndexed { i, step ->
            val nextFormId = evaluateNextForms(i, followUps, step, profile) ?: return
            val nextForm = try {
                val attachments = attachments.yamlList.items
                    .filter {
                        it["form_ids"].listItems.contains(nextFormId)
                    }
                    .associateBy({ it["name"].content }) { it["content"].content }
                createNextForm(forms[nextFormId].content, profile, step["answers"].asMap(), attachments)
            } catch (e: Exception) {
                error("Could create next form[$nextFormId] for step ${i + 1}, ${e.message}")
            }
            profile = applyChanges(changes[nextFormId].asMap(), profile, nextForm)
            checkResult(
                formId = "Step ${i + 1} - $nextFormId",
                formValues = profile,
                checks = step["checks"].asMap()
            )
        }
    }

    private fun getFormContent(xml: String): Map<String, String> {
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
            .run {
                setInput(xml.reader())
                var eventType = this.eventType
                var currentQuestionName: String? = null
                val json = mutableMapOf<String, String>()
                while (eventType != XmlPullParser.END_DOCUMENT) {
                    if (eventType == XmlPullParser.START_TAG) {
                        currentQuestionName = name
                    } else if (eventType == XmlPullParser.END_TAG) {
                        currentQuestionName = null
                    } else if (eventType == XmlPullParser.TEXT && currentQuestionName != null) {
                        json[currentQuestionName] = text
                    }
                    eventType = next()
                }
                return json
            }
    }

    private fun checkResult(
        formId: String,
        formValues: Map<String, String>,
        checks: Map<String, String>,
    ) {
        checks.forEach { (key, _) ->
            if (!formValues.contains(key)) {
                error("$formId has no value for $key")
            }
            if (formValues[key] != checks[key]) {
                error(
                    "Check failed for form[$formId], value for '$key' was '${formValues.get(key)}', should have been '${
                        checks.get(key)
                    }'"
                )
            }
        }
    }

    private fun evaluateNextForms(
        stepId: Int,
        followUps: YamlNode,
        step: YamlNode,
        profile: Map<String, String>
    ): String? {
        val expectedNextForms = step.getOrNull("next_forms")?.listItems ?: return null
        val nextFormIds = followUps.yamlList.items
            .sortedBy { it["order"].content.toInt() }
            .filter { EvaluateLogic(JSONObject(it["condition"].content), profile) == true }
            .flatMap { it["form_ids"].listItems }

        check(nextFormIds == expectedNextForms) {
            "Next forms at step[$stepId] do not match. Should have been '${step["next_forms"].listItems.joinToString()}' but were '${nextFormIds.joinToString()}'"
        }

        return step.getOrNull("form")?.content
    }

    private fun createNextForm(
        nextForm: String,
        profile: Map<String, String>,
        answers: Map<String, String>,
        attachments: Map<String, String>,
    ): Map<String, String> {
        // update evaluation context for function handlers
        val nextFormXml = formValidator.validate(
            nextForm.toByteArray(), (profile + answers).toJSON(), attachments,
        )
        return getFormContent(nextFormXml)
    }

    fun applyChanges(
        changes: Map<String, String>,
        profile: Map<String, String>,
        nextForm: Map<String, String>
    ): Map<String, String> {
        val newProfile = profile.toMutableMap()
        nextForm.forEach { (key, value) ->
            val target = changes[key]
            if (target != null) {
                newProfile[target] = value
            }
        }
        return newProfile
    }

    private operator fun YamlNode.get(key: String) = yamlMap.get<YamlNode>(key)!!
    private fun YamlNode.getOrNull(key: String) = yamlMap.get<YamlNode>(key)
    private val YamlNode.content get() = yamlScalar.content
    private fun YamlNode.asMap(): Map<String, String> =
        yamlMap.entries.asIterable().associateBy({ (key, _) -> key.content }) { (_, value) -> value.content }

    private val YamlNode.listItems get() = yamlList.items.map { it.content }
    private fun Map<String, String>.toJSON() = entries.fold(JSONObject()) { json, (key, value) -> json.put(key, value) }

    companion object {

        @JvmStatic
        fun main(vararg argv: String) {
            try {
                val args = Args()
                val jCommander = JCommander.newBuilder().addObject(args).build()
                jCommander.parse(*argv)
                if (args.yaml.isNotBlank()) {
                    EntityWorkflowValidator(args.yaml.byteInputStream()).validate()
                    exitProcess(0)
                }

                if (args.yamlFile.isNotBlank()) {
                    EntityWorkflowValidator(File(args.yamlFile).inputStream()).validate()
                    exitProcess(0)
                }

                jCommander.usage()
            } catch (e: Exception) {
                val json = JSONObject()
                json.put("error", e.message)
                System.err.println(json.toString())
            }
            exitProcess(1)
        }
    }
}