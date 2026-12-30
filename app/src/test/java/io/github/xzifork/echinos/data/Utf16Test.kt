package io.github.xzifork.echinos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Utf16Test {

    @Test
    fun isWellFormed_refusesEveryUnpairedSurrogate() {
        for (good in listOf("", "plain", "\uD83E\uDDFE", "a \uD83E\uDDFE b")) assertTrue(good, Utf16.isWellFormed(good))
        for (bad in listOf("\uD83E", "\uDDFE", "\uD83Ex", "x\uDDFE", "\uDDFE\uD83E", "\uD83E\uD83E\uDDFE", "\uD83E\uDDFE\uDDFE")) {
            assertFalse(bad, Utf16.isWellFormed(bad))
        }
    }

    @Test
    fun replaceLoneSurrogates_replacesOnlyUnpairedOnes() {
        assertEquals("plain", Utf16.replaceLoneSurrogates("plain"))
        assertEquals("a \uD83E\uDDFE b", Utf16.replaceLoneSurrogates("a \uD83E\uDDFE b"))
        assertEquals("\uFFFDx", Utf16.replaceLoneSurrogates("\uD83Ex"))
        assertEquals("x\uFFFD", Utf16.replaceLoneSurrogates("x\uDDFE"))
        assertEquals("\uFFFD\uD83E\uDDFE\uFFFD", Utf16.replaceLoneSurrogates("\uDDFE\uD83E\uDDFE\uD83E"))
        assertTrue(Utf16.isWellFormed(Utf16.replaceLoneSurrogates("\uD83E\uD83E\uDDFE\uDDFE\uDDFE")))
    }
}
