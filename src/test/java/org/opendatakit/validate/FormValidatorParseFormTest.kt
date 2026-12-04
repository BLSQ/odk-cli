package org.opendatakit.validate

import org.javarosa.core.model.instance.InstanceInitializationFactory
import org.javarosa.form.api.FormEntryController
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** What `FormValidator` shares with `InstanceEditor`: `parseForm`, `outcomeMessage`, and `validate` built on them. */
class FormValidatorParseFormTest {

    private fun resource(name: String): ByteArray =
        FormValidatorParseFormTest::class.java.getResourceAsStream("/$name")!!.readBytes()

    @Test
    fun `parseForm - not initialized, pulldata() reads the CSVs given`() {
        val formDef = FormValidator.parseForm(resource("form_pulldata.xml"), mapOf("countries" to "code,name\nBE,Belgium"))
        val instanceId = formDef.mainInstance.root.getChild("meta", 0)!!.getChild("instanceID", 0)!!
        assertNull("no preload before initialize", instanceId.value)
        formDef.initialize(true, InstanceInitializationFactory())
        assertEquals(true, instanceId.value!!.displayText.startsWith("uuid:"))

        val validated = FormValidator().validate(
            resource("form_pulldata.xml"), JSONObject("""{"code": "BE"}"""), mapOf("countries" to "code,name\nBE,Belgium"),
        )
        assertEquals(true, validated.contains("<code>BE</code><country>Belgium</country>"))
    }

    @Test
    fun `parseForm - not XML`() {
        val error = assertThrows(RuntimeException::class.java) { FormValidator.parseForm("<h:html>".toByteArray(), emptyMap()) }
        assertEquals(">> XML is invalid.", error.message)
    }

    @Test
    fun `outcomeMessage`() {
        assertEquals("Answer was required but empty", FormValidator.outcomeMessage(FormEntryController.ANSWER_REQUIRED_BUT_EMPTY))
        assertEquals("Answer is violating a constraint", FormValidator.outcomeMessage(FormEntryController.ANSWER_CONSTRAINT_VIOLATED))
        assertEquals("Unknown error", FormValidator.outcomeMessage(FormEntryController.ANSWER_OK))
    }

    @Test
    fun `validate - the first question failing, as JSON`() {
        val form = resource("form_constraint.xml")
        val required = assertThrows(RuntimeException::class.java) { FormValidator().validate(form, JSONObject()) }
        assertEquals(
            JSONObject("""{"question": "population", "error": "Answer was required but empty"}""").toMap(),
            JSONObject(required.message).toMap(),
        )
        val constraint = assertThrows(RuntimeException::class.java) {
            FormValidator().validate(form, JSONObject("""{"population": "0"}"""))
        }
        assertEquals(
            JSONObject("""{"question": "population", "error": "Answer is violating a constraint", "answer": "0"}""").toMap(),
            JSONObject(constraint.message).toMap(),
        )
    }
}
