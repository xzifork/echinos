package io.github.xzifork.echinos.ui.detail

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.Mistake
import io.github.xzifork.echinos.data.ReportFileProvider
import io.github.xzifork.echinos.data.SharedPage
import java.io.File

/** A report ready for the mail app: the receipt's readable pictures, the text file and what the user corrected. */
@Immutable
data class ReportMail(val pages: List<SharedPage>, val file: File, val mistakes: List<Mistake>)

/** Opens the user's mail app with a [ReportMail] filled in. The user sends it, or not. */
object ReportMailRequest {

    const val ADDRESS = "echinos@agentmail.to"

    /** What only mail apps answer to. */
    private fun mailApps(): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))

    fun hasMailApp(context: Context): Boolean =
        context.packageManager.queryIntentActivities(mailApps(), PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()

    /**
     * `ACTION_SEND_MULTIPLE`, because `ACTION_SENDTO` has no attachments; its selector offers it to mail apps only. The
     * pictures go as with Share ([ShareRequest]), and the text file the same way, both read only.
     */
    fun intent(context: Context, mail: ReportMail): Intent {
        val file = FileProvider.getUriForFile(context, ReportFileProvider.authority(context), mail.file)
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            selector = mailApps()
            type = "*/*"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            putExtra(Intent.EXTRA_SUBJECT, subject(context))
            putExtra(Intent.EXTRA_TEXT, text(context, mail.mistakes))
            val uris = ShareRequest.pageUris(context, mail.pages) + file
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            ShareRequest.lend(this, uris, mail.pages.map { it.mimeType } + ReportFileProvider.MIME_TYPE)
        }
    }

    private fun subject(context: Context): String = context.getString(
        R.string.report_mail_subject,
        context.getString(R.string.app_name),
        context.packageManager.getPackageInfo(context.packageName, 0).versionName,
    )

    private fun text(context: Context, mistakes: List<Mistake>): String {
        val lines = mistakes.joinToString("\n") { mistake ->
            context.getString(
                R.string.report_mail_mistake,
                context.getString(
                    when (mistake.value) {
                        Mistake.Value.MERCHANT -> R.string.edit_merchant
                        Mistake.Value.TOTAL -> R.string.edit_total
                        Mistake.Value.DATE -> R.string.edit_date
                    },
                ),
                (mistake.read ?: context.getString(R.string.report_mail_missed)) + if (mistake.isUnsure) "?" else "",
                mistake.corrected.ifEmpty { context.getString(R.string.report_mail_emptied) },
            )
        }
        return "$lines\n\n${context.getString(R.string.report_mail_message)}\n\n\n\n${context.getString(R.string.report_mail_file)}\n"
    }
}
