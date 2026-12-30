package io.github.xzifork.echinos.data

import android.content.Context
import java.io.File

/**
 * Lends the text file of the last report to the mail app: only that file ([ReceiptFiles.reportFile]), from
 * `cacheDir/report/` (`res/xml/report_paths.xml`).
 */
class ReportFileProvider : ReadOnlyFileProvider(ReceiptFiles.REPORT_DIR, ::authority) {

    override fun isValidFileName(fileName: String): Boolean = ReceiptFiles.isValidReportFileName(fileName)

    override fun fileOf(files: ReceiptFiles, uuid: String, fileName: String): File = files.reportFile(uuid, fileName)

    override fun typeOf(fileName: String): String = MIME_TYPE

    companion object {
        const val MIME_TYPE = "text/plain"

        /** `<packageName>.report` (the manifest's `${applicationId}.report`). */
        fun authority(context: Context): String = "${context.packageName}.report"
    }
}
