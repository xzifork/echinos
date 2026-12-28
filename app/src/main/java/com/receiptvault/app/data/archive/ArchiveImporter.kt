package com.receiptvault.app.data.archive

import android.net.Uri
import android.util.Log
import com.receiptvault.app.data.DatabaseFailedException
import com.receiptvault.app.data.FileTrees
import com.receiptvault.app.data.PageRecognition
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptRepository.ImportCommitResult
import com.receiptvault.app.data.ReceiptRepository.ImportedPage
import com.receiptvault.app.data.StoredValues
import com.receiptvault.app.data.TrashRetention
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the import's preview shows before anything changes. Counted like the import's result: [toAdd] are the receipts
 * the import will add (also those that go into the trash), [present] those already on this phone; receipts of the file
 * whose 30 days in the trash are over are in neither.
 */
data class ImportPreview(
    val exportedAt: TimeCodec.ParsedTime,
    val toAdd: Int,
    val present: Int,
)

/** What an import does right now. */
enum class ImportPhase { CHECKING, ADDING }

/** Phase A: image bytes read of the file's total; phase B: receipts done of those in the file. */
data class ImportProgress(val phase: ImportPhase, val done: Long, val total: Long)

/**
 * What an import did: the receipts it added, those of the file it found already on this phone (left exactly as they
 * are), and those it could not add. Receipts of the file whose 30 days in the trash are over are neither added nor
 * counted. A Cancel stops after the current receipt, so the counts are those of the receipts handled until then;
 * importing the same file again adds the rest.
 */
data class ImportSummary(
    val added: Int = 0,
    /** Of [added], those that went into the trash (they were in the file's trash). */
    val addedToTrash: Int = 0,
    /** Receipts of the file that are already on this phone: none of their values or files changed. */
    val present: Int = 0,
    /** Could not be added: damaged or missing in the file, a leftover that did not match, or not saved. */
    val failed: Int = 0,
    /** Stopped by Cancel before every receipt was handled: the result is "Import cancelled" with [added] only. */
    val cancelled: Boolean = false,
)

/**
 * Imports a backup archive into the phone: every receipt of the file that is not on the phone (by uuid) is added with
 * all its values, pages and trash state; every receipt already on the phone stays exactly as it is (none of its values
 * or files is written or deleted). Import never deletes a receipt.
 *
 * Before anything else an import waits until text recognition reads no page ([awaitRecognitionIdle]); when that takes
 * too long the file is refused with [ImportRefusal.RECOGNITION_STUCK] and nothing is written.
 *
 * Phase A reads README, manifest and receipts.json (every index check), asks the database which receipts are on the
 * phone, and checks the free space for the additions; a file that fails any of these throws [ArchiveRefusedException]
 * before anything is written. It then reads every image, checks it, and stages the receipts it will add in
 * filesDir/staging/ (synced); nothing else is written. Phase B commits them receipt by receipt under the storage lock
 * ([ReceiptRepository.commitImportedReceipt]). Before the import, [check] runs the same index and space checks for the
 * preview and writes nothing.
 *
 * No path ever comes from the archive; staged files are named by validated uuids and page ids only.
 */
class ArchiveImporter(
    private val repository: ReceiptRepository,
    private val files: ReceiptFiles,
    private val documents: ArchiveDocuments,
    private val clock: Clock,
    /** Usable space of filesDir; replaceable only by tests. */
    private val usableSpace: () -> Long = { files.receiptsRoot.parentFile!!.usableSpace },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val readerLimits: ArchiveReader.Limits = ArchiveReader.Limits(),
    /** Test seam: runs between phase A and phase B. */
    private val beforePhaseBForTest: suspend () -> Unit = {},
    /** Test seam: runs in phase B before (true) and after (false) each receipt's commit. */
    private val aroundCommitForTest: suspend (uuid: String, before: Boolean) -> Unit = { _, _ -> },
    /**
     * Returns once text recognition reads no page and starts none until the import ends
     * ([PageRecognition.awaitNoPageInFlight]).
     */
    private val awaitRecognitionIdle: suspend () -> Unit = {},
    /** How long the import waits for [awaitRecognitionIdle] before the file is refused; lowered only by tests. */
    private val recognitionWaitMs: Long = PageRecognition.ARCHIVE_JOB_WAIT_MS,
) {
    private enum class Action { ADD, PRESENT, EXPIRED }

    /** One receipt of the file during an import. */
    private class Item(val archive: ArchiveReceipt, val action: Action) {
        val uuid: String get() = archive.uuid

        /** An addition whose pages did not all pass: not added. */
        var damaged = false

        var stagingCreated = false
    }

    // ---- Preview ----

    /**
     * The preview: reads only README, manifest and receipts.json (every index check), asks the database which receipts
     * are on the phone and checks the free space for the additions, exactly as phase A starts; throws
     * [ArchiveRefusedException] for a file the import would refuse. Writes nothing.
     */
    suspend fun check(uri: Uri, cancel: CancelSignal): ImportPreview = withContext(ioDispatcher) {
        repository.checkDatabaseUsable()
        openArchive(uri, cancel).use { session ->
            val items = plan(session.index.receipts)
            ImportPreview(
                exportedAt = session.index.manifest.exportedAt,
                toAdd = items.count { it.action == Action.ADD },
                present = items.count { it.action == Action.PRESENT },
            )
        }
    }

    // ---- Import ----

    /**
     * Imports [uri]. A Cancel in phase A adds nothing and throws [JobCancelledException]; in phase B it stops after the
     * current receipt, and the summary counts what was done.
     */
    suspend fun import(uri: Uri, cancel: CancelSignal, onProgress: (ImportProgress) -> Unit): ImportSummary =
        withContext(ioDispatcher) {
            repository.checkDatabaseUsable()
            if (!cancel.waitAtMost(recognitionWaitMs, awaitRecognitionIdle)) {
                throw ArchiveRefusedException(ImportRefusal.RECOGNITION_STUCK, "Text recognition did not finish its page")
            }
            val throttle = ProgressThrottle()
            val report: (ImportProgress, Boolean) -> Unit = { p, force -> if (throttle.shouldReport(force)) onProgress(p) }
            var items: List<Item> = emptyList()
            try {
                openArchive(uri, cancel).use { session ->
                    items = plan(session.index.receipts)
                    phaseA(session, items, cancel, report)
                }
                beforePhaseBForTest()
                phaseB(items, cancel, report)
            } finally {
                items.forEach(::clearStaging)
            }
        }

    /** Phase A, once the index is read and planned: checks every image, stages the additions. Writes only into staging/. */
    private fun phaseA(
        session: ArchiveReader.Session,
        items: List<Item>,
        cancel: CancelSignal,
        report: (ImportProgress, Boolean) -> Unit,
    ) {
        val total = session.index.manifest.imageBytes
        report(ImportProgress(ImportPhase.CHECKING, 0, total), true)
        readImages(session, items, cancel) {
            report(ImportProgress(ImportPhase.CHECKING, session.imageBytesRead, total), false)
        }
        // An addition that misses a page in the archive is damaged.
        for ((receiptIndex, pages) in session.missingEntries().groupBy { it.receiptIndex }) {
            val item = items[receiptIndex]
            if (item.action == Action.ADD) markDamaged(item, "pages ${pages.map { it.pageIndex + 1 }} are missing in the backup")
        }
        // Staged pages are durable before anything is committed.
        for (item in items) {
            if (item.stagingCreated && !item.damaged) FileTrees.syncDirectory(files.stagingDir(item.uuid))
        }
    }

    private fun readImages(session: ArchiveReader.Session, items: List<Item>, cancel: CancelSignal, onBytes: () -> Unit) {
        while (true) {
            cancel.check()
            val entry = try {
                session.nextImage()
            } catch (e: ArchiveStreamBrokenException) {
                // What is complete stays usable; the rest counts as damaged or missing.
                Log.w(TAG, "The backup cannot be read further", e)
                return
            } ?: return
            val item = items[entry.ref.receiptIndex]
            val position = entry.ref.pageIndex
            val adding = item.action == Action.ADD
            try {
                when {
                    entry.duplicate -> {
                        entry.read(null)
                        if (adding) markDamaged(item, "page ${position + 1} appears twice")
                    }
                    adding && !item.damaged -> {
                        if (!stage(item, entry)) markDamaged(item, "page ${position + 1} is damaged in the backup")
                    }
                    else -> {
                        // Already on the phone, expired or already damaged: read through, bounded, and never written.
                        entry.read(null)
                    }
                }
            } catch (e: IOException) {
                if (e is ArchiveStreamBrokenException) {
                    if (adding) markDamaged(item, "the backup ends inside page ${position + 1}")
                    Log.w(TAG, "The backup cannot be read further", e)
                    return
                }
                // Staging failed (for example a full storage): this receipt is not added.
                Log.w(TAG, "Could not stage page ${position + 1} of ${item.uuid}", e)
                if (adding) markDamaged(item, "page ${position + 1} could not be saved")
            }
            onBytes()
        }
    }

    /**
     * Writes one page from [entry] into staging/<uuid>/<id>.part (synced), checks its size and SHA-256 (by the reader),
     * then renames it to `<id>.<ext>`. Returns false (and deletes the part) when the backup's copy fails any check.
     */
    private fun stage(item: Item, entry: ArchiveReader.Session.ImageEntry): Boolean {
        val page = entry.page
        if (!item.stagingCreated) {
            // A stale staging/<uuid>/ (only from an earlier import in this process whose cleanup failed) never holds
            // committed data.
            if (!files.deleteStagingDir(item.uuid)) throw IOException("Could not clear staging for ${item.uuid}")
            val dir = files.stagingDir(item.uuid)
            if (!dir.mkdirs()) throw IOException("Could not create $dir")
            item.stagingCreated = true
        }
        val part = files.stagingPartFile(item.uuid, page.id)
        val result = try {
            FileOutputStream(part).use { out ->
                val result = entry.read(out)
                if (result == PageReadResult.OK) {
                    out.flush()
                    out.fd.sync()
                }
                result
            }
        } catch (e: Throwable) {
            // A broken stream, Cancel or a write error inside the entry: nothing of it stays.
            part.delete()
            throw e
        }
        if (result != PageReadResult.OK) {
            Log.w(TAG, "Page ${page.fileName} of ${item.uuid} in the backup: $result")
            part.delete()
            if (result == PageReadResult.SINK_FAILED) throw IOException("Could not write the staged page")
            return false
        }
        // The bytes are those that were exported (size and SHA-256). Whether they are a readable image is not checked: a
        // page that was already damaged on the phone is in the backup as it was, and refusing it would lose the receipt.
        files.renameStagedPart(item.uuid, page.id, page.extension)
        return true
    }

    private fun markDamaged(item: Item, why: String) {
        if (item.damaged) return
        item.damaged = true
        Log.w(TAG, "Receipt ${item.uuid} will not be added: $why")
        clearStaging(item)
    }

    /**
     * Phase B: one receipt at a time, in archive order; each addition is committed under the storage lock. A Cancel or a
     * failed database stops it before the next receipt.
     */
    private suspend fun phaseB(
        items: List<Item>,
        cancel: CancelSignal,
        report: (ImportProgress, Boolean) -> Unit,
    ): ImportSummary {
        var added = 0
        var addedToTrash = 0
        var present = 0
        var failed = 0
        var cancelled = false
        val total = items.size.toLong()
        report(ImportProgress(ImportPhase.ADDING, 0, total), true)
        for ((index, item) in items.withIndex()) {
            if (cancel.isCancelled) {
                Log.i(TAG, "Import cancelled after $index of ${items.size} receipts")
                cancelled = true
                break
            }
            if (repository.isDatabaseFailed()) {
                Log.w(TAG, "Database FAILED; the import stops")
                break
            }
            when {
                item.action == Action.EXPIRED -> Unit
                item.action == Action.PRESENT -> present++
                item.damaged -> failed++
                else -> {
                    aroundCommitForTest(item.uuid, true)
                    val result = try {
                        repository.commitImportedReceipt(entityOf(item.archive), importedPagesOf(item.archive))
                    } catch (e: DatabaseFailedException) {
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not add receipt ${item.uuid}", e)
                        null
                    } finally {
                        clearStaging(item)
                    }
                    aroundCommitForTest(item.uuid, false)
                    when (result) {
                        ImportCommitResult.Added -> {
                            added++
                            if (item.archive.deletedAtMillis != null) addedToTrash++
                        }
                        ImportCommitResult.AlreadyPresent -> present++
                        ImportCommitResult.Expired -> Unit
                        is ImportCommitResult.NotAdded, null -> failed++
                    }
                    if (repository.isDatabaseFailed()) break
                }
            }
            report(ImportProgress(ImportPhase.ADDING, index + 1L, total), false)
        }
        val summary = ImportSummary(added, addedToTrash, present, failed, cancelled)
        Log.i(TAG, "Import: $summary")
        return summary
    }

    private fun entityOf(archive: ArchiveReceipt) = ReceiptEntity(
        uuid = archive.uuid,
        capturedAt = archive.capturedAtMillis,
        capturedUtcOffsetMin = archive.capturedOffsetMinutes,
        addedAt = archive.addedAtMillis,
        source = archive.source,
        note = archive.note?.let(StoredValues::note),
        updatedAt = archive.updatedAtMillis,
        deletedAt = archive.deletedAtMillis,
        values = archive.values,
    )

    private fun importedPagesOf(archive: ArchiveReceipt) = archive.pages.map { ImportedPage(it.fileName, it.bytes, it.sha256) }

    // ---- Shared ----

    /**
     * Decides per receipt: on the phone (left as it is), expired (not added), or to add. Throws
     * [ImportRefusal.NO_SPACE] when the additions do not fit.
     */
    private suspend fun plan(receipts: List<ArchiveReceipt>): List<Item> {
        val phone = repository.receiptUuids().toHashSet()
        val now = clock.instant().toEpochMilli()
        val items = receipts.map { archive ->
            val action = when {
                archive.uuid in phone -> Action.PRESENT
                archive.deletedAtMillis != null && TrashRetention.isExpired(archive.deletedAtMillis, now) -> Action.EXPIRED
                else -> Action.ADD
            }
            Item(archive, action)
        }
        requireSpace(items.filter { it.action == Action.ADD }.sumOf { item -> item.archive.pages.sumOf { it.bytes } })
        return items
    }

    /** Throws [ImportRefusal.NO_SPACE] unless filesDir has [needed] bytes plus the headroom free. */
    private fun requireSpace(needed: Long) {
        val free = usableSpace()
        val required = needed + ArchiveFormat.FREE_SPACE_HEADROOM_BYTES
        if (free < required) {
            throw ArchiveRefusedException(
                ImportRefusal.NO_SPACE,
                "Needs $required bytes, $free free",
                bytesToFree = required - free,
            )
        }
    }

    /** Opens the backup and reads its index; throws [ArchiveRefusedException] when the whole file must be refused. */
    private fun openArchive(uri: Uri, cancel: CancelSignal): ArchiveReader.Session {
        val input = try {
            documents.openInput(uri)
        } catch (e: IOException) {
            throw ArchiveRefusedException(ImportRefusal.UNREADABLE, "The file could not be opened", e)
        } catch (e: SecurityException) {
            throw ArchiveRefusedException(ImportRefusal.UNREADABLE, "No permission to open the file", e)
        } catch (e: IllegalArgumentException) {
            throw ArchiveRefusedException(ImportRefusal.UNREADABLE, "The file could not be opened", e)
        }
        return ArchiveReader(readerLimits).open(CancellableInputStream(input, cancel))
    }

    /** Deletes [item]'s staging/<uuid>/ if it made one; a failure is only logged (staging is wiped at the next start). */
    private fun clearStaging(item: Item) {
        if (!item.stagingCreated) return
        if (files.deleteStagingDir(item.uuid)) {
            item.stagingCreated = false
        } else {
            Log.w(TAG, "Could not delete the staging of ${item.uuid}; it is wiped at the next start")
        }
    }

    /** Checks [cancel] on every read, so Cancel also works while a provider downloads or the index is parsed. */
    private class CancellableInputStream(input: InputStream, private val cancel: CancelSignal) : FilterInputStream(input) {
        override fun read(): Int {
            cancel.check()
            return super.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            cancel.check()
            return super.read(b, off, len)
        }
    }

    private companion object {
        const val TAG = "ArchiveImporter"
    }
}
