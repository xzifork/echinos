package io.github.xzifork.echinos.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SpaceToFreeTest {
    @Test
    fun theAmountIsRoundedUpToWholeMegabytes_atLeastOne() {
        assertEquals(1_000_000L, roundUpToWholeMegabytes(1))
        assertEquals(1_000_000L, roundUpToWholeMegabytes(0))
        assertEquals(1_000_000L, roundUpToWholeMegabytes(1_000_000))
        assertEquals(2_000_000L, roundUpToWholeMegabytes(1_000_001))
        assertEquals(15_000_000L, roundUpToWholeMegabytes(14_200_000))
    }
}
