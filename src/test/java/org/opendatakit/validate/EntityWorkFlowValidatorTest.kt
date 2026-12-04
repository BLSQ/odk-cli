package org.opendatakit.validate

import com.bluesquare.iaso.EntityWorkflowValidator
import org.junit.Test
import java.net.URISyntaxException
import java.nio.file.Path
import kotlin.io.path.inputStream
import kotlin.io.path.toPath

class EntityWorkFlowValidatorTest {

    @Test
    fun `validate workflow`() {
        EntityWorkflowValidator("test.yaml".path().inputStream()).validate()
    }

    @Throws(URISyntaxException::class)
    private fun String.path(): Path {
        return FormValidatorTest::class.java.getResource(if (this.startsWith("/")) this else "/$this")!!.toURI().toPath()
    }
}