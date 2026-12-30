package io.github.xzifork.echinos.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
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

    /** Whether the user has a mail app that [intent] can open. */
    fun hasMailApp(context: Context): Boolean = toMailApps(context, sendIntent()).isNotEmpty()

    /**
     * Opens the user's mail app, or Android's list of them when there are several. The pictures go as with Share
     * ([ShareRequest]), and the text file the same way, both read only.
     *
     * @throws ActivityNotFoundException when there is no mail app any more.
     */
    fun intent(context: Context, mail: ReportMail): Intent {
        val file = FileProvider.getUriForFile(context, ReportFileProvider.authority(context), mail.file)
        val uris = ShareRequest.pageUris(context, mail.pages) + file
        val send = sendIntent().apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            putExtra(Intent.EXTRA_SUBJECT, subject(context))
            putExtra(Intent.EXTRA_TEXT, text(context, mail.mistakes))
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            ShareRequest.lend(this, uris, mail.pages.map { it.mimeType } + ReportFileProvider.MIME_TYPE)
        }
        val toApps = toMailApps(context, send)
        val first = toApps.firstOrNull() ?: throw ActivityNotFoundException("No mail app takes attachments")
        if (toApps.size == 1) return first
        // Not EXTRA_INITIAL_INTENTS, of which Android shows only two.
        return Intent.createChooser(first, null).putExtra(Intent.EXTRA_ALTERNATE_INTENTS, toApps.drop(1).toTypedArray())
    }

    /** With a type, because mail apps answer to it only then. */
    private fun sendIntent(): Intent = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")

    /**
     * [send], addressed to each mail app that takes it: `ACTION_SENDTO` finds the mail apps, but carries no attachments;
     * `ACTION_SEND_MULTIPLE` carries them, but other apps answer to it, too. Both in one intent, one as the other's
     * selector, find no app: Android then compares the mail filter with the type as well.
     */
    private fun toMailApps(context: Context, send: Intent): List<Intent> {
        fun activitiesFor(intent: Intent): List<ActivityInfo> = context.packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo }
        return activitiesFor(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")))
            .groupBy({ it.packageName }, { it.name })
            .mapNotNull { (app, mailActivities) ->
                val toApp = Intent(send).setPackage(app)
                val takers = activitiesFor(toApp).map { it.name }
                // An app can take files for something else as well: Gmail also holds Google Chat.
                takers.firstOrNull { it in mailActivities }?.let { toApp.setClassName(app, it) }
                toApp.takeIf { takers.isNotEmpty() }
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
