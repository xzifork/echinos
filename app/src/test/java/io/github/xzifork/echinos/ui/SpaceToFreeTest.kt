package io.github.xzifork.echinos.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpaceToFreeTest {
    private fun assertSizes(size: (Context, Long) -> String, vararg expected: Pair<Long, String>) = expected.forEach { (bytes, text) ->
        assertEquals("$bytes bytes", text.replace(' ', '\u00A0'), size(ApplicationProvider.getApplicationContext(), bytes))
    }

    @Test
    fun aFileSize_hasOneDecimal_whateverItsAmount() = assertSizes(
        ::fileSize,
        0L to "0.1 MB",
        980_000L to "1.0 MB",
        12_000_000L to "12.0 MB",
        412_340_000L to "412.3 MB",
        999_949_999L to "999.9 MB",
        999_950_000L to "1.0 GB",
        1_240_000_000L to "1.2 GB",
    )

    @Test
    fun theSpaceToFree_isRoundedUp_neverZero() = assertSizes(
        ::spaceToFree,
        0L to "1 MB",
        1_000_000L to "1 MB",
        1_000_001L to "2 MB",
        14_200_000L to "15 MB",
        999_000_000L to "999 MB",
        999_000_001L to "1.0 GB",
        1_000_000_001L to "1.1 GB",
        1_240_000_000L to "1.3 GB",
    )
}
