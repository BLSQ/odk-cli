package com.bluesquare.iaso

import com.bluesquare.iaso.AnswerChecks.impossible
import com.bluesquare.iaso.AnswerChecks.notInXml
import org.javarosa.core.model.data.DecimalData
import org.javarosa.core.model.data.GeoPointData
import org.javarosa.core.model.data.IntegerData
import org.javarosa.core.model.data.StringData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerChecksTest {

    private fun point(vararg parts: Double) = GeoPointData(doubleArrayOf(*parts, 0.0, 0.0).copyOf(4))

    @Test
    fun `a decimal is possible, NaN and the infinities aren't`() {
        assertFalse("2.5", impossible(DecimalData(2.5)))
        assertFalse("-0.25", impossible(DecimalData(-0.25)))
        assertFalse("the largest finite one", impossible(DecimalData(Double.MAX_VALUE)))
        assertTrue("NaN", impossible(DecimalData(Double.NaN)))
        assertTrue("Infinity", impossible(DecimalData(Double.POSITIVE_INFINITY)))
        assertTrue("-Infinity", impossible(DecimalData(Double.NEGATIVE_INFINITY)))
    }

    @Test
    fun `a geopoint on the globe, its edges included`() {
        assertFalse("Brussels", impossible(point(50.85, 4.35)))
        assertFalse("a pole, the date line", impossible(point(90.0, -180.0)))
        assertFalse("the other pole and side", impossible(point(-90.0, 180.0)))
        assertFalse("altitude and accuracy, any number", impossible(GeoPointData(doubleArrayOf(0.0, 0.0, -400.0, Double.MAX_VALUE))))
    }

    @Test
    fun `a geopoint off the globe`() {
        assertTrue("latitude 91", impossible(point(91.0, 4.35)))
        assertTrue("latitude -90.5", impossible(point(-90.5, 4.35)))
        assertTrue("longitude 181", impossible(point(50.85, 181.0)))
        assertTrue("longitude -180.5", impossible(point(50.85, -180.5)))
    }

    @Test
    fun `a geopoint with a part that isn't a number`() {
        assertTrue("latitude NaN", impossible(point(Double.NaN, 4.35)))
        assertTrue("accuracy Infinity", impossible(GeoPointData(doubleArrayOf(50.85, 4.35, 0.0, Double.POSITIVE_INFINITY))))
    }

    @Test
    fun `other types aren't checked`() {
        assertFalse("text", impossible(StringData("NaN")))
        assertFalse("integer", impossible(IntegerData(Int.MAX_VALUE)))
    }

    @Test
    fun `XML holds text, tabs, new lines, accents, emojis`() =
        assertNull(notInXml("Liège\tok\nline\r 👍🏽 \uE000 \uFFFD"))

    @Test
    fun `XML can't hold a control character, the first one named`() {
        assertEquals("U+0001", notInXml("a\u0001b\u0002"))
        assertEquals("U+0000", notInXml("\u0000"))
        assertEquals("U+001F", notInXml("\u001F"))
        assertEquals("U+000B", notInXml("vertical\u000Btab"))
    }

    @Test
    fun `XML 1_0's ranges, each edge`() {
        val held = listOf(0x9, 0xA, 0xD, 0x20, 0xD7FF, 0xE000, 0xFFFD, 0x10000, 0x10FFFF)
        val refused = listOf(0x8, 0xC, 0x1F, 0xD800, 0xDFFF, 0xFFFE)
        for (c in held) assertNull("U+%04X".format(c), notInXml(String(Character.toChars(c))))
        for (c in refused) assertEquals("U+%04X".format(c), notInXml(String(Character.toChars(c))))
    }

    @Test
    fun `XML can't hold a lone surrogate, nor U+FFFE, U+FFFF`() {
        assertEquals("U+D83D", notInXml("half an emoji \uD83D"))
        assertEquals("U+FFFE", notInXml("\uFFFE"))
        assertEquals("U+FFFF", notInXml("\uFFFF"))
    }
}
