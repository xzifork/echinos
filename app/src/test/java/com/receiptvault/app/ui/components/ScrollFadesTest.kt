package com.receiptvault.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The height of [scrollEdgeFades], counted in the rows it tints. One pixel is one dp. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class ScrollFadesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val scroll = ScrollState(0)

    /** Black content of 1000 px in a view of [viewport] px, fading into white. */
    private fun show(viewport: Int) = composeRule.setContent {
        Box(Modifier.size(20.dp, viewport.dp).testTag("view").scrollEdgeFades(scroll, Color.White).verticalScroll(scroll)) {
            Box(Modifier.size(20.dp, 1000.dp).background(Color.Black))
        }
    }

    /** The rows tinted at the top and at the bottom with the content scrolled to [position]. */
    private fun fadesAt(position: Int): Pair<Int, Int> {
        composeRule.runOnIdle { runBlocking { scroll.scrollTo(position) } }
        composeRule.waitForIdle()
        val pixels = composeRule.onNodeWithTag("view").captureToImage().toPixelMap()
        val tinted = List(pixels.height) { pixels[10, it] != Color.Black }
        return tinted.takeWhile { it }.size to tinted.takeLastWhile { it }.size
    }

    @Test
    fun aFade_isNoHigherThanWhatIsLeftToScroll() {
        show(viewport = 400)
        assertEquals(0 to 32, fadesAt(0))
        assertEquals(10 to 32, fadesAt(10))
        assertEquals(32 to 32, fadesAt(300))
        assertEquals(32 to 10, fadesAt(590))
        assertEquals(32 to 0, fadesAt(600))
    }

    @Test
    fun aFade_isAtMostASixthOfTheView() {
        show(viewport = 120)
        assertEquals(20 to 20, fadesAt(300))
    }
}
