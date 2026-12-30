package io.github.xzifork.echinos.ui

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpaceToFreeTest {
    @Test
    fun aFileSize_hasOneDecimal_whateverItsAmount() {
        val sizes = listOf(1L, 980_000L, 1_000_000L, 12_000_000L, 412_340_000L, 1_200_000_000L)
            .map { fileSize(ApplicationProvider.getApplicationContext(), it) }
        assertEquals(listOf("0.1 MB", "1.0 MB", "1.0 MB", "12.0 MB", "412.3 MB", "1.2 GB").map { it.replace(' ', '\u00A0') }, sizes)
    }

    @Test
    fun theAmountIsRoundedUpToWholeMegabytes_atLeastOne() {
        assertEquals(1_000_000L, roundUpToWholeMegabytes(1))
        assertEquals(1_000_000L, roundUpToWholeMegabytes(0))
        assertEquals(1_000_000L, roundUpToWholeMegabytes(1_000_000))
        assertEquals(2_000_000L, roundUpToWholeMegabytes(1_000_001))
        assertEquals(15_000_000L, roundUpToWholeMegabytes(14_200_000))
    }
}
