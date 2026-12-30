package io.github.xzifork.echinos.testutil

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertFalse

/** Where every screenshot test writes its images (CI uploads this directory). */
fun screenshotPath(name: String): String = "build/outputs/roborazzi/$name.png"

/**
 * Captures the screenshot [name] with [capture] (which writes the file at the path it is given) after
 * [invalidateWindows], and fails the test when the image is one flat colour: every screen this app draws has more.
 */
fun captureNotBlank(name: String, capture: (path: String) -> Unit) {
    val path = screenshotPath(name)
    invalidateWindows()
    capture(path)
    assertFalse("Screenshot $path is a single flat colour: the frame was not rendered", isFlat(File(path)))
}

/**
 * Invalidates every window's views; needed before every capture.
 *
 * Robolectric's hardware-rendered capture draws one frame of the window's renderer into a new buffer and ignores the
 * result of that frame. When nothing in the window had been invalidated since the renderer's last frame, the frame was
 * sometimes skipped as having nothing to draw, and the capture returned the untouched buffer: a flat light-grey image
 * instead of the screen (seen at random in full test runs). Capturing again without a change gave the same flat image;
 * invalidating the views first always gave the real screen.
 */
private fun invalidateWindows() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.runOnMainSync { windowRoots().forEach(::invalidateTree) }
    instrumentation.waitForIdleSync()
}

/** The node's pixels, captured after [invalidateWindows]. */
fun SemanticsNodeInteraction.capturePixels(): PixelMap {
    invalidateWindows()
    return captureToImage().toPixelMap()
}

/** Captures every window in the screenshot [name], so dialogs and sheets are included. */
@OptIn(ExperimentalRoborazziApi::class)
fun captureScreen(name: String) = captureNotBlank(name) { captureScreenRoboImage(it) }

/** The root view of every window (the activity's and any dialog's or sheet's), as Robolectric's window manager has. */
private fun windowRoots(): List<View> {
    val globalClass = Class.forName("android.view.WindowManagerGlobal")
    val global = globalClass.getMethod("getInstance").invoke(null)
    val views = globalClass.getDeclaredField("mViews").apply { isAccessible = true }.get(global)
    return (views as List<*>).filterIsInstance<View>()
}

private fun invalidateTree(view: View) {
    view.invalidate()
    if (view is ViewGroup) for (i in 0 until view.childCount) invalidateTree(view.getChildAt(i))
}

/** True when every pixel of the PNG at [file] has the same colour (or the file cannot be read as an image). */
fun isFlat(file: File): Boolean {
    val image = ImageIO.read(file) ?: return true
    val first = image.getRGB(0, 0)
    for (y in 0 until image.height) {
        for (x in 0 until image.width) {
            if (image.getRGB(x, y) != first) return false
        }
    }
    return true
}
