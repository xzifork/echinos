package com.receiptvault.app.data.archive

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How export and import reach the document the owner picked in Android's save or open screen (the Storage Access
 * Framework). The defaults use [ContentResolver], [DocumentsContract] and [OpenableColumns]; tests replace the
 * functions. No persistable grant is ever taken.
 */
class ArchiveDocuments(
    /** Opens the document for writing from its start, replacing what it held. */
    val openOutput: (Uri) -> OutputStream,
    /** Opens the document for reading. */
    val openInput: (Uri) -> InputStream,
    /** Deletes the document; true when it is gone. */
    val delete: (Uri) -> Boolean,
    /** The document's display name, or null when the provider reports none. */
    val displayName: (Uri) -> String?,
    /** The document's size in bytes, or null when the provider reports none. */
    val size: (Uri) -> Long?,
) {
    companion object {
        private const val TAG = "ArchiveDocuments"

        fun of(resolver: ContentResolver) = ArchiveDocuments(
            openOutput = { uri -> openForWriting(resolver, uri) },
            openInput = { uri -> resolver.openInputStream(uri) ?: throw FileNotFoundException("No stream for $uri") },
            delete = { uri -> DocumentsContract.deleteDocument(resolver, uri) },
            displayName = { uri ->
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
                }
            },
            size = { uri ->
                resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                }
            },
        )

        /**
         * Write and truncate (`"wt"`); a provider that refuses that mode gets `"w"`. A provider whose `"w"` does not
         * truncate leaves old bytes after the end of a replaced file, which the export's check catches.
         */
        private fun openForWriting(resolver: ContentResolver, uri: Uri): OutputStream {
            try {
                resolver.openOutputStream(uri, "wt")?.let { return it }
            } catch (e: FileNotFoundException) {
                Log.w(TAG, "The provider refused mode \"wt\"; trying \"w\"", e)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "The provider refused mode \"wt\"; trying \"w\"", e)
            } catch (e: UnsupportedOperationException) {
                Log.w(TAG, "The provider refused mode \"wt\"; trying \"w\"", e)
            }
            return resolver.openOutputStream(uri, "w") ?: throw FileNotFoundException("No stream for $uri")
        }
    }
}

/**
 * Cancel for a running export or import. Checked between chunks and between receipts, so the job stops at a safe
 * point and cleans up itself; a stream is never closed from another thread.
 */
class CancelSignal {
    @Volatile
    var isCancelled: Boolean = false
        private set

    fun cancel() {
        isCancelled = true
    }

    /** Throws [JobCancelledException] once [cancel] was called. */
    fun check() {
        if (isCancelled) throw JobCancelledException()
    }

    /**
     * Waits until [block] returns, for at most [timeoutMillis]; false when the time ran out first. A Cancel meanwhile
     * stops the wait with [JobCancelledException].
     */
    suspend fun waitAtMost(timeoutMillis: Long, block: suspend () -> Unit): Boolean = withTimeoutOrNull(timeoutMillis) {
        coroutineScope {
            val waiting = launch { block() }
            while (withTimeoutOrNull(CANCEL_POLL_MS) { waiting.join() } == null) check()
        }
    } != null

    private companion object {
        const val CANCEL_POLL_MS = 100L
    }
}

/** The owner tapped Cancel; the job stops at the next safe point. Not a coroutine cancellation. */
class JobCancelledException : Exception("Cancelled")

/** Passes a job's progress on to [report]: the start of every stage, and in between at most one report every 100 ms. */
internal class ProgressReports<T>(private val report: (T) -> Unit) {
    private var lastNanos = System.nanoTime()

    /** A new stage begins. */
    fun stage(progress: T) {
        lastNanos = System.nanoTime()
        report(progress)
    }

    /** The current stage goes on. */
    fun update(progress: T) {
        if (System.nanoTime() - lastNanos >= INTERVAL_NANOS) stage(progress)
    }

    private companion object {
        const val INTERVAL_NANOS = 100_000_000L
    }
}
