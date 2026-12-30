package io.github.xzifork.echinos.testutil

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.xzifork.echinos.AppContainer
import io.github.xzifork.echinos.data.ReceiptSource
import io.github.xzifork.echinos.ui.home.HomeTestTags
import org.robolectric.shadows.ShadowDialog

/** Waits for the list. It shows only once the database is ready, so receipts can be saved then. */
fun ComposeTestRule.awaitTheList() = waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)

/** Opens the list's ⋮ menu and taps its entry [entry] (one of `HomeTestTags.MENU_*`). */
fun ComposeTestRule.tapMenuEntry(entry: String) {
    onNodeWithTag(HomeTestTags.MORE).performClick()
    waitUntilExactlyOneExists(hasTestTag(entry), timeoutMillis = 10_000)
    onNodeWithTag(entry).performClick()
}

/**
 * A tap above and left of the newest dialog's window, as the system delivers a touch outside a dialog to it (the
 * question's window is not the whole screen).
 */
fun ComposeTestRule.tapOutsideTheLatestDialog() {
    val dialog = checkNotNull(ShadowDialog.getLatestDialog()) { "No dialog is showing" }
    runOnUiThread {
        val time = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(time, time, action, -10f, -10f, 0)
            dialog.dispatchTouchEvent(event)
            event.recycle()
        }
    }
}

/** Whether this view or one inside it keeps the screen on. */
fun View.keepsScreenOn(): Boolean =
    keepScreenOn || (this is ViewGroup && (0 until childCount).any { getChildAt(it).keepsScreenOn() })

/** Saves a scan with [pages] pages through the app's repository; returns the receipt's uuid. */
suspend fun AppContainer.saveScan(pages: Int = 1): String {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val uris = (0 until pages).map { scannerOutputFile(context, "scan_$it.jpg", jpegBytes()) }
    return receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
}

/** Saves a scan ([saveScan]) and moves it to the trash; returns the receipt's uuid. */
suspend fun AppContainer.saveTrashedScan(pages: Int = 1): String {
    val uuid = saveScan(pages)
    check(receiptRepository.moveToTrash(database.findReceiptByUuid(uuid)!!.id))
    return uuid
}
