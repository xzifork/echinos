package io.github.xzifork.echinos.testutil

import android.content.Context
import android.net.Uri
import io.github.xzifork.echinos.data.update.AppRelease
import io.github.xzifork.echinos.data.update.DownloadState
import io.github.xzifork.echinos.data.update.UpdateDownloads

fun appRelease(version: String) =
    AppRelease(version, "https://github.com/x/Echinos-$version.apk", 33_000_000, version.replace(".", "").padEnd(64, 'a'))

/** Android's download service, played by the test: one download at a time is enough. */
class FakeUpdateDownloads(context: Context) : UpdateDownloads(context) {
    val started = mutableListOf<AppRelease>()
    val ids = mutableSetOf<Long>()
    val uri: Uri = Uri.parse("content://downloads/all_downloads/1")
    var state: DownloadState = DownloadState.Running(0, isWaitingForInternet = false)
    var sha256: String? = null
    var hashes = 0
    var free = Long.MAX_VALUE
    var isTurnedOff = false

    /** Deleting fails, as [UpdateDownloads] logs and swallows it. */
    var keepsEverything = false

    /** Runs before old downloads are deleted, to hold that up. */
    @Volatile
    var beforeRemoving: () -> Unit = {}

    fun finish(sha256: String) {
        state = DownloadState.Done
        this.sha256 = sha256
    }

    fun cancelledInTheNotification() = ids.clear()

    override fun start(release: AppRelease): Long {
        check(!isTurnedOff) { "The service is turned off" }
        started += release
        state = DownloadState.Running(0, isWaitingForInternet = false)
        return started.size.toLong().also { ids += it }
    }

    override fun state(id: Long) = if (id in ids) state else DownloadState.Gone

    override fun sha256(id: Long): String? {
        hashes++
        return sha256
    }

    override fun fileUri(id: Long): Uri? = uri.takeIf { id in ids }

    override fun removeAllExcept(id: Long?) {
        beforeRemoving()
        if (!keepsEverything) ids.retainAll { it == id }
    }

    override fun freeBytes(): Long = free
}
