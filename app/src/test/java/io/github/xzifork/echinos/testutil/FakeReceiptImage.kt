package io.github.xzifork.echinos.testutil

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import io.github.xzifork.echinos.ui.detail.LocalDecodeDispatcher
import io.github.xzifork.echinos.ui.detail.ReceiptDetail
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import java.io.File
import kotlinx.coroutines.Dispatchers

/**
 * The app's theme around [content], in which every thumbnail shows [image] and no file is read; a page of the receipt screen
 * is decoded from its file ([withImage]) before the screen is idle.
 */
@OptIn(ExperimentalCoilApi::class)
@Composable
fun ThemeWithFakeImages(image: Bitmap, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalInspectionMode provides true,
        LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { image.asImage() },
        LocalDecodeDispatcher provides Dispatchers.Unconfined,
    ) {
        EchinosTheme(content = content)
    }
}

/** This receipt with [image] in the file of every page that has one. */
fun ReceiptDetail.withImage(image: Bitmap): ReceiptDetail {
    val file = File.createTempFile("page", ".png").apply { deleteOnExit() }
    file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return copy(pages = pages.map { page -> if (page.file == null) page else page.copy(file = file) })
}

/**
 * A white paper receipt with grey text lines, standing in for a scanned page in screenshots; or, when [isDark], a
 * screenshot of a receipt in an app's dark mode.
 */
fun fakeReceiptBitmap(width: Int = 240, height: Int = 320, isDark: Boolean = false): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(if (isDark) android.graphics.Color.rgb(18, 18, 18) else android.graphics.Color.rgb(250, 249, 245))
    val paint = Paint().apply {
        color = if (isDark) android.graphics.Color.rgb(200, 200, 200) else android.graphics.Color.rgb(120, 120, 120)
    }
    val unit = width / 240f
    canvas.drawRect(70f * unit, 24f * unit, 170f * unit, 40f * unit, paint)
    var y = 70f * unit
    while (y < height - 30f * unit) {
        canvas.drawRect(24f * unit, y, 140f * unit, y + 8f * unit, paint)
        canvas.drawRect(180f * unit, y, 216f * unit, y + 8f * unit, paint)
        y += 22f * unit
    }
    return bitmap
}
