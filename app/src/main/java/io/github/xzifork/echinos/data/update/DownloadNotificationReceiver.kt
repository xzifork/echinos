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
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let(context::startActivity)
    }
}
