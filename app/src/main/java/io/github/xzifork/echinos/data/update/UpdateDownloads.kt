package io.github.xzifork.echinos.data.update

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.util.Log
import io.github.xzifork.echinos.R
import io.github.xzifork.echinos.data.FileTrees
import java.security.DigestInputStream
import java.security.MessageDigest

/** What Android's download service says about a download. */
sealed interface DownloadState {
    data class Running(val bytes: Long, val isWaitingForInternet: Boolean) : DownloadState
    data object Done : DownloadState
    data class Failed(val isOutOfSpace: Boolean) : DownloadState

    /** Cancelled in Android's notification, or deleted by Android. */
    data object Gone : DownloadState
}

/**
 * The updates Android's download service ([DownloadManager]) downloads for the app. It works without the app, also after a
 * restart, and keeps the file in its own cache, from where the app reads it and hands it to Android's installer. The app
 * downloads nothing else this way. Every call may block; open only so that tests can play the service.
 */
open class UpdateDownloads(private val context: Context) {
    private val service get() = checkNotNull(context.getSystemService(DownloadManager::class.java)) { "No download service" }

    /**
     * Starts the download and returns its id. Throws when the service is turned off. Android's notification shows it only
     * while it runs: a tap on a "Download complete" notification would open the file before the app has checked it.
     */
    open fun start(release: AppRelease): Long = service.enqueue(
        DownloadManager.Request(Uri.parse(release.url))
            .setTitle("${context.getString(R.string.app_name)} ${release.version}")
            .setMimeType(APK_MIME_TYPE)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE),
    )

    open fun state(id: Long): DownloadState = try {
        query(DownloadManager.Query().setFilterById(id)) { rows ->
            if (!rows.moveToFirst()) {
                DownloadState.Gone
            } else {
                downloadState(
                    status = rows.number(DownloadManager.COLUMN_STATUS).toInt(),
                    reason = rows.number(DownloadManager.COLUMN_REASON).toInt(),
                    bytes = rows.number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
                )
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "The download service does not answer", e)
        DownloadState.Gone
    }

    /** The finished file's SHA-256, or null when the file is gone. */
    open fun sha256(id: Long): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        val file = ParcelFileDescriptor.AutoCloseInputStream(service.openDownloadedFile(id))
        DigestInputStream(file, digest).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (input.read(buffer) >= 0) { /* The digest takes it. */ }
        }
        FileTrees.sha256Hex(digest)
    } catch (e: Exception) {
        Log.w(TAG, "The downloaded file cannot be read", e)
        null
    }

    /** The finished file, for Android's installer. */
    open fun fileUri(id: Long): Uri? = try {
        service.getUriForDownloadedFile(id)
    } catch (e: Exception) {
        Log.w(TAG, "The downloaded file is not there", e)
        null
    }

    /** Stops and deletes every download but [id], so also one an earlier version of the app left. */
    open fun removeAllExcept(id: Long?) {
        try {
            val others = query(DownloadManager.Query()) { rows ->
                buildList { while (rows.moveToNext()) add(rows.number(DownloadManager.COLUMN_ID)) }
            }.filter { it != id }
            if (others.isNotEmpty()) service.remove(*others.toLongArray())
        } catch (e: Exception) {
            Log.w(TAG, "Old downloads are not deleted yet; the next opening tries again", e)
        }
    }

    /**
     * The room for the download and the installer's copies. The download service leaves Android's reserve alone (up to
     * 500 MB) and may clear caches, so the free space alone would say too much.
     */
    open fun freeBytes(): Long = try {
        val storage = context.getSystemService(StorageManager::class.java)
        storage.getAllocatableBytes(storage.getUuidForPath(context.filesDir))
    } catch (e: Exception) {
        Log.w(TAG, "The room that may be used is not known", e)
        context.filesDir.usableSpace
    }

    private fun <T> query(query: DownloadManager.Query, read: (Cursor) -> T): T =
        checkNotNull(service.query(query)) { "The download service is turned off" }.use(read)

    private fun Cursor.number(column: String): Long = getLong(getColumnIndexOrThrow(column))

    companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val TAG = "UpdateDownloads"
    }
}

/** Reads a [status] and [reason] of [DownloadManager]. */
internal fun downloadState(status: Int, reason: Int, bytes: Long): DownloadState = when (status) {
    DownloadManager.STATUS_SUCCESSFUL -> DownloadState.Done
    DownloadManager.STATUS_FAILED -> DownloadState.Failed(isOutOfSpace = reason == DownloadManager.ERROR_INSUFFICIENT_SPACE)
    else -> DownloadState.Running(
        bytes = bytes,
        // After an error of the server the service also pauses, but not for the internet.
        isWaitingForInternet = status == DownloadManager.STATUS_PAUSED &&
            (reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK || reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI),
    )
}
