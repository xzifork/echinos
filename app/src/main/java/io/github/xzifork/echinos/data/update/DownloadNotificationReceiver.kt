package io.github.xzifork.echinos.data.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * A tap on Android's download notification opens the app, as its icon does. Nothing else happens here: a process started
 * for the tap opens no database until the screen opens (docs/CONSTRAINTS.md, rule 6).
 */
class DownloadNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_NOTIFICATION_CLICKED) return
        // The icon's intent names no package; until Android 13 one that does opens the app a second time on top of itself.
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.setPackage(null)?.let(context::startActivity)
    }
}
