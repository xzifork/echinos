package io.github.xzifork.echinos.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Lends receipt images to the app the owner picks in Android's share sheet and to the mail app: page files only
 * ([ReceiptFiles.isValidPageFileName]), from `filesDir/receipts/` (`res/xml/share_paths.xml`).
 *
 * The name other apps see is the share's `displayName` query parameter ([FileProvider.getUriForFile] with a display
 * name), accepted only when it has the shared name's form ([isValidDisplayName]); otherwise the stored file name.
 */
class ReceiptShareProvider : ReadOnlyFileProvider(ROOT_NAME, ::authority) {

    override fun isValidFileName(fileName: String): Boolean = ReceiptFiles.isValidPageFileName(fileName)

    override fun fileOf(files: ReceiptFiles, uuid: String, fileName: String): File = files.pageFile(uuid, fileName)

    override fun typeOf(fileName: String): String? = ImageFormat.ofFileName(fileName)?.mimeType

    override fun displayName(uri: Uri, fileName: String): String? =
        uri.getQueryParameter(DISPLAY_NAME_PARAMETER)?.takeIf { isValidDisplayName(it, fileName) }

    companion object {
        /** The paths file's single root name (`res/xml/share_paths.xml`): the first segment of every shared URI. */
        const val ROOT_NAME = "receipts"

        /** The pattern of a shared page's name: `receipt-2026-11-03-1910.jpg`, `…-page-1-of-3.jpg`. */
        private val DISPLAY_NAME = Regex(
            """receipt-\d{4}-\d{2}-\d{2}-\d{4}(-page-\d{1,6}-of-\d{1,6})?\.""" +
                ReceiptFiles.KNOWN_EXTENSIONS.joinToString("|", prefix = "(", postfix = ")"),
        )

        /** This app's share authority, `<packageName>.share` (the manifest's `${applicationId}.share`). */
        fun authority(context: Context): String = "${context.packageName}.share"

        /** True when [displayName] has the shared name's form and the same extension as the stored [fileName]. */
        fun isValidDisplayName(displayName: String, fileName: String): Boolean =
            DISPLAY_NAME.matches(displayName) && displayName.substringAfterLast('.') == fileName.substringAfterLast('.')
    }
}
