package io.github.xzifork.echinos.ui.detail

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import io.github.xzifork.echinos.data.ImageFormat
import io.github.xzifork.echinos.data.ReceiptShareProvider
import io.github.xzifork.echinos.data.SharedPage
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One stored page of a receipt, as checked when Share is tapped. */
data class SharePageCheck(
    /** The page's 1-based number in the receipt (its place in page order). */
    val number: Int,
    /** Where the page is stored (its validated path), or null when its stored name is invalid. */
    val file: File?,
    /** The file exists, is a regular file, is not empty and opens for reading ([ShareRequest.isReadable]). */
    val readable: Boolean,
)

/** What tapping Share leads to. */
sealed interface SharePlan {
    /** No page can be read, or the receipt has no stored pages: "No images to share.", no share sheet. */
    data object NoImages : SharePlan

    /** The readable [pages] in page order; pages that cannot be read are left out without a question. */
    @Immutable
    data class Ready(val pages: List<SharedPage>) : SharePlan {
        /** Every MIME type among the pages, once. */
        val mimeTypes: List<String> get() = pages.map { it.mimeType }.distinct()

        /** The share's type: the pages' common MIME type, or the generic image type when their formats differ. */
        val mimeType: String get() = mimeTypes.singleOrNull() ?: ShareRequest.MIXED_IMAGES
    }
}

/**
 * Builds the share of one receipt: which pages, the names other apps see and their MIME types ([plan], pure), the page
 * check ([checkPages], file reads only), and the intent ([chooserIntent], which needs a Context to turn files into
 * [ReceiptShareProvider] URIs).
 *
 * Nothing is written: the other app reads the stored originals through a temporary, read-only grant. Save to gallery
 * uses the same page check and names ([checkPages], [plan]).
 */
object ShareRequest {

    /** `2026-11-03-1910`: the shared names' date and 24-hour time, always with ASCII digits. */
    private val NAME_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmm", Locale.ROOT)

    /**
     * Checks every stored page in page order ([files]: their stored paths, null for an invalid stored name) with
     * [isReadable] (replaced only by tests). Reads the file system; call it off the main thread.
     */
    fun checkPages(
        files: List<File?>,
        isReadable: (File) -> Boolean = { ShareRequest.isReadable(it) },
    ): List<SharePageCheck> =
        files.mapIndexed { index, file -> SharePageCheck(index + 1, file, file != null && isReadable(file)) }

    /**
     * A page can be shared when its file exists, is a regular file (not a link or a directory), is not empty and opens
     * for reading ([open]; replaced only by tests). The image header is not checked, unlike when a photo is imported: a
     * page this phone cannot decode is still the stored original, and another app may show it.
     */
    fun isReadable(file: File, open: (File) -> InputStream = ::FileInputStream): Boolean = try {
        val path = file.toPath()
        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
            Files.size(path) > 0 &&
            open(file).use { true }
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }

    /**
     * The share of a receipt whose stored pages were checked as [pages] (in page order), captured at
     * [capturedAtMillis], with names in [zone] (the phone's current zone, as the list shows the receipt). Pages that
     * cannot be read are left out; the others keep their original numbers in their names.
     */
    fun plan(pages: List<SharePageCheck>, capturedAtMillis: Long, zone: ZoneId): SharePlan {
        val total = pages.size
        val shared = pages.mapNotNull { page ->
            val file = page.file?.takeIf { page.readable } ?: return@mapNotNull null
            val format = ImageFormat.ofFileName(file.name) ?: return@mapNotNull null
            val displayName = displayName(capturedAtMillis, zone, page.number, total, format.extension)
            SharedPage(page.number, file, displayName, format.mimeType)
        }
        return if (shared.isEmpty()) SharePlan.NoImages else SharePlan.Ready(shared)
    }

    /**
     * The name other apps see for page [number] of [total]: `receipt-2026-11-03-1910.jpg` for a one-page receipt,
     * `receipt-2026-11-03-1910-page-1-of-3.jpg` otherwise, zero-padded from 10 pages (`page-01-of-12`) so the names
     * sort in page order. The date and time are the capture time in [zone].
     */
    fun displayName(capturedAtMillis: Long, zone: ZoneId, number: Int, total: Int, extension: String): String {
        val time = NAME_TIME.format(Instant.ofEpochMilli(capturedAtMillis).atZone(zone))
        val page = if (total > 1) "-page-${number.toString().padStart("$total".length, '0')}-of-$total" else ""
        return "receipt-$time$page.$extension"
    }

    /**
     * The share intent: `ACTION_SEND` with one stream for one page, `ACTION_SEND_MULTIPLE` with the streams in page
     * order for several; [SharePlan.Ready.mimeType] as its type; every URI in its ClipData (so the grant covers all of
     * them through the chooser); `FLAG_GRANT_READ_URI_PERMISSION` as its only flag; no text.
     */
    fun sendIntent(context: Context, plan: SharePlan.Ready): Intent {
        val uris = pageUris(context, plan.pages)
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = plan.mimeType
        lend(intent, uris, plan.mimeTypes)
        return intent
    }

    /** The URIs under which [ReceiptShareProvider] serves [pages]. */
    fun pageUris(context: Context, pages: List<SharedPage>): List<Uri> {
        val authority = ReceiptShareProvider.authority(context)
        return pages.map { FileProvider.getUriForFile(context, authority, it.file, it.displayName) }
    }

    /** Lets the app that receives [intent] read [uris], and only read them. */
    fun lend(intent: Intent, uris: List<Uri>, mimeTypes: List<String>) {
        intent.clipData = ClipData(null, mimeTypes.distinct().toTypedArray(), ClipData.Item(uris.first())).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        // Replaces every flag: read only; never write, persistable or prefix grants.
        intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
    }

    /** Android's share sheet for [plan], titled [title] (Android may not show a title for images). */
    fun chooserIntent(context: Context, plan: SharePlan.Ready, title: CharSequence): Intent =
        Intent.createChooser(sendIntent(context, plan), title)

    /** The share's type when the pages' formats differ. */
    internal const val MIXED_IMAGES = "image/*"
}
