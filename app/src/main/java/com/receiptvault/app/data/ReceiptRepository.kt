package com.receiptvault.app.data

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Receipts: Room rows plus image files below filesDir/receipts/.
 *
 * Save rule: the database row is written only after every image file is complete and re-checked, so a row never points
 * at missing images. The worst case after a crash is an unreferenced directory, which is left on disk ("leak rather
 * than lose"). A save prepares its files in its own staging directory without the storage lock, and takes the lock only
 * to commit them.
 *
 * Trash rule: a receipt in the trash is an ordinary receipt with `deleted_at` set. Moving into or out of the trash
 * changes that one column, never a file. Only a permanent delete removes files, and only of a receipt that is still in
 * the trash exactly as the caller saw it.
 *
 * Delete rule: the row goes first, then the directory, guarded by a delete marker that lets an interrupted delete be
 * finished at the next start.
 *
 * Once [isDatabaseFailed] reports [DatabaseStatus.FAILED] or [DatabaseStatus.BACKUP_FAILED] (open failure, failed
 * safety copy, corruption or a failed query), nothing reaches the database: not even a cleanup query, and files are
 * kept ("leak rather than lose").
 */
class ReceiptRepository(
    private val dao: ReceiptDao,
    private val files: ReceiptFiles,
    private val contentResolver: ContentResolver,
    private val clock: Clock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * True once the database status is [DatabaseStatus.FAILED] or [DatabaseStatus.BACKUP_FAILED]: nothing may be
     * written for the rest of the session.
     */
    val isDatabaseFailed: () -> Boolean = { false },
    /**
     * Called after a save inserted a receipt's rows, or "Read again" put pages back in the queue, so text recognition
     * reads them. A failure here never fails the save (docs/CONSTRAINTS.md, rule 18). Not called for an import of a
     * backup, which pauses recognition; the app starts a run when the import ends.
     */
    private val onPagesAdded: () -> Unit = {},
    /**
     * The header check every page must pass: this phone can read the image's dimensions from its header. Replaceable
     * only so tests can accept HEIC, whose headers Robolectric cannot read.
     */
    private val hasReadableImageHeader: (File) -> Boolean = ReceiptStager.Companion::hasImageBounds,
    /**
     * Test seam: runs once the prepare phase is complete, immediately before waiting for the storage lock (the wait
     * is the next and only suspension point), without the lock.
     */
    private val beforeStorageLockForTest: (stagingDir: File) -> Unit = {},
    /** Test seam: runs after the move into receipts/ and before the pre-insert re-check. */
    private val afterCommitForTest: (receiptDir: File) -> Unit = {},
    /** Test seam: runs after the delete marker is written, before the status re-check that precedes the row delete. */
    private val beforeRowDeleteForTest: () -> Unit = {},
    /** Test seam: runs after the row delete and before the status re-check that precedes the directory delete. */
    private val afterRowDeleteForTest: () -> Unit = {},
    /** Test seam: runs between the purge's candidate query and its first delete. */
    private val afterPurgeCandidatesForTest: (List<TrashedRef>) -> Unit = {},
    /** Deletes filesDir/receipts/<uuid>; replaceable only so tests can make the directory delete fail. */
    private val deleteReceiptDir: (uuid: String) -> Boolean = files::deleteReceiptDir,
) {
    /**
     * Serializes the operations that touch both files and rows (saves, permanent deletes, finishing interrupted
     * deletes, committing an imported receipt), so they never interleave their file steps. Note writes, moves to the
     * trash and restores from the trash touch one column and no files, and do not take it.
     */
    private val storageMutex = Mutex()

    /**
     * Pauses permanent deletes while a backup export reads and writes the files of its snapshot: only a permanent
     * delete can remove files of a receipt that still has a row, so pausing permanent deletes and nothing else keeps
     * every file of the snapshot in place. Lock order: this gate, then [storageMutex]; nothing takes them the other way
     * round. Saves, note writes, moves to the trash and restores from the trash never take it, so they never wait for
     * an export. A restore never takes it either (export and restore never run at the same time).
     */
    private val permanentDeleteGate = Mutex()

    private val stager = ReceiptStager(files, contentResolver, hasReadableImageHeader)

    /** Throws [DatabaseFailedException] once the database is failed: the check before every use of it. */
    fun checkDatabaseUsable() {
        if (isDatabaseFailed()) throw DatabaseFailedException()
    }

    fun observeReceiptList(): Flow<List<ReceiptListItem>> = dao.observeReceiptList()

    /** The text read from the receipts that are not in the trash, page by page: for a search, which only reads. */
    fun observePageTexts(): Flow<List<PageText>> = dao.observePageTexts()

    /** The trash, most recently moved to the trash first. */
    fun observeTrash(): Flow<List<ReceiptListItem>> = dao.observeTrash()

    /**
     * One receipt with its pages (in no particular order), or null once the row does not exist. The row says whether
     * it is in the trash (`deleted_at`).
     */
    fun observeReceipt(id: Long): Flow<ReceiptWithPages?> = dao.observeReceiptWithPages(id)

    /**
     * Every receipt (trash included) with all its pages, in row-id order, read in one transaction (the export's
     * snapshot). Throws [DatabaseFailedException] without a query once the database is failed.
     */
    suspend fun allReceiptsWithPages(): List<ReceiptWithPages> = withContext(ioDispatcher) {
        checkDatabaseUsable()
        dao.allReceiptsWithPages()
    }

    /**
     * The uuids of all receipts on this phone (trash included), for the import's plan. Throws [DatabaseFailedException]
     * without a query once the database is failed.
     */
    suspend fun receiptUuids(): List<String> = withContext(ioDispatcher) {
        checkDatabaseUsable()
        dao.receiptUuids()
    }

    /**
     * Runs [block] while permanent deletes are paused (a backup export, from before its snapshot until its last image is
     * written). A permanent delete, including the 30-day purge, waits per receipt until [block] returns; nothing else
     * waits. [block] must not delete permanently itself (the gate is not reentrant).
     */
    suspend fun <T> withPermanentDeletesPaused(block: suspend () -> T): T = permanentDeleteGate.withLock { block() }

    /**
     * Copies [sources] (one per page, in page order) into app-private storage and inserts the receipt.
     * Works for `file://` and `content://` URIs. Throws if anything fails; nothing half-saved is left behind
     * except, in rare cases, an unreferenced directory in receipts/ (never a row without its images).
     *
     * Every page must be JPEG, PNG, WebP or HEIC, detected from its own bytes, and a scanned page must be JPEG;
     * otherwise [UnsupportedImageException]. A page whose header this phone cannot read fails like an unreadable
     * source (an [IOException], not [UnsupportedImageException]). One failing page fails the whole receipt.
     * For an import, `captured_at` is the earliest photo time found in the pages' EXIF data, or the import time
     * (see [PhotoCaptureTime]); `added_at` is always the time of this call. Throws [DatabaseFailedException]
     * without writing to the database once the status is FAILED.
     *
     * Two phases:
     * 1. Prepare, without the storage lock: copy, check and read every page into staging/<uuid>/, so a slow or
     *    stalled source never blocks deletes or other saves. A failure or cancellation here, or while waiting for
     *    the lock, deletes staging/<uuid>/ and commits nothing.
     * 2. Commit, under the storage lock and not cancellable: the FAILED check, the move into receipts/, the
     *    re-check and the insert.
     *
     * @return the new receipt's uuid.
     */
    suspend fun createReceipt(sources: List<Uri>, source: String): String = withContext(ioDispatcher) {
        require(sources.isNotEmpty()) { "A receipt needs at least one page" }
        require(source in ReceiptSource.ALL) { "Unknown source: $source" }
        // Database already FAILED: touch nothing. The scanner's output stays in cacheDir.
        checkDatabaseUsable()

        // One clock reading: the time the receipt is added to the app, which for a scan is also its capture time.
        // The phone's time zone now is also the zone for photo times without an offset.
        val now = clock.instant()
        val zone = clock.zone
        // A new identity, so concurrent saves never share a staging directory.
        val uuid = files.newReceiptUuid()
        try {
            val staged = stager.prepare(uuid, sources, source, now, zone)
            beforeStorageLockForTest(files.stagingDir(uuid))
            storageMutex.withLock {
                // Once files start moving, finish the save even if the caller is cancelled.
                withContext(NonCancellable) { commitLocked(staged, sources) }
            }
            uuid
        } catch (e: Throwable) {
            // Nothing in staging is ever committed data, so it is always safe to delete; after a successful move
            // into receipts/ it is already gone. Also reached when cancelled while waiting for the lock.
            try {
                if (!files.deleteStagingDir(uuid)) Log.w(TAG, "Could not fully delete staging for $uuid")
            } catch (cleanup: Exception) {
                e.addSuppressed(cleanup)
            }
            throw e
        }
    }

    /** Phase 2, under the storage lock and not cancellable: move into receipts/, re-check, insert. */
    private suspend fun commitLocked(staged: StagedReceipt, sources: List<Uri>) {
        val uuid = staged.entity.uuid
        // FAILED meanwhile: nothing is committed (the caller deletes staging).
        checkDatabaseUsable()
        moveRecheckAndInsert(staged.entity, staged.pageFileNames) { _, file -> file.isFile && file.length() > 0L }

        // Saved: its pages are read later; nothing here can undo or fail the save.
        try {
            onPagesAdded()
        } catch (e: Exception) {
            Log.w(TAG, "Could not start text recognition for receipt $uuid; its pages are read later", e)
        }

        // Only after the commit, and only for scans: best-effort delete of the scanner's temporary files.
        if (staged.entity.source == ReceiptSource.SCAN) {
            sources.forEach { uri ->
                try {
                    files.deleteScannerTempFile(uri)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not delete scanner temp file $uri", e)
                }
            }
        }
    }

    /**
     * The steps a save and a restore share, under the storage lock and not cancellable:
     * 1. Move staging/<uuid> into receipts/ atomically (the caller deletes staging if this fails).
     * 2. Re-check every committed page file with [isComplete], then the status (it may have become FAILED meanwhile:
     *    then no row may be written), then insert all rows in one transaction.
     * 3. Leak rather than lose: after a failure in 2, with the database FAILED the files are kept (no query may run);
     *    otherwise the directory is removed only after a query shows no row with that uuid.
     */
    private suspend fun moveRecheckAndInsert(
        entity: ReceiptEntity,
        pageFileNames: List<String>,
        isComplete: (pageIndex: Int, file: File) -> Boolean,
    ) {
        val uuid = entity.uuid
        files.commitStaging(uuid)
        try {
            afterCommitForTest(files.receiptDir(uuid))
            pageFileNames.forEachIndexed { index, name ->
                if (!isComplete(index, files.pageFile(uuid, name))) throw IOException("Committed page file missing: $name")
            }
            checkDatabaseUsable()
            dao.insertReceiptWithPages(entity, pageFileNames)
        } catch (e: Throwable) {
            if (isDatabaseFailed()) {
                // No query may reach a FAILED database, so nothing proves there is no row: keep the files.
                Log.w(TAG, "Database FAILED during the commit of receipt $uuid; keeping its files")
            } else {
                removeUnreferencedReceiptDir(uuid)
            }
            throw e
        }
    }

    /**
     * One page of an imported receipt, staged by the import's phase A as [fileName] (`<page id>.<ext>`) and proved to be
     * the file's original by its size and SHA-256.
     */
    class RestoredPage(val fileName: String, val bytes: Long, val sha256: String)

    /** What [commitRestoredReceipt] did. */
    sealed interface RestoreCommitResult {
        /** Added, to the list or (with a `deleted_at`) to the trash. */
        data object Added : RestoreCommitResult

        /** A receipt with this uuid is on the phone: nothing was written; it stays exactly as it is. */
        data object AlreadyPresent : RestoreCommitResult

        /** In the trash in the file and its 30 days are over now: not added. */
        data object Expired : RestoreCommitResult

        /** Not added: a leftover directory that did not match. */
        data class NotRestored(val reason: String) : RestoreCommitResult
    }

    /**
     * Commits one receipt of an import, under the storage lock and not cancellable: [entity] holds the file's values for
     * every column (id 0; the note as stored), [pages] all its pages in page order, staged in staging/<uuid>/. Import
     * only adds: a receipt that exists is never written to and none of its files is touched. It never writes or removes
     * delete markers and never takes the permanent-delete gate. The caller deletes what is left in staging/<uuid>/
     * afterwards.
     *
     * 1. Database FAILED: throws [DatabaseFailedException] (the import stops; nothing is written).
     * 2. A row with this uuid exists: nothing is written.
     * 3. In the trash with its 30 days over now: not added.
     * 4. receipts/<uuid>/ exists without a row: the leftover rule. It is deleted only when it is a real directory whose
     *    entries are all regular files, each byte-identical to a page committed now; otherwise nothing is touched.
     * 5. Move, re-check (each page a regular file of exactly its declared size), insert with the file's values; leak
     *    rather than lose ([moveRecheckAndInsert]).
     *
     * Other failures throw; the receipt is then not added.
     */
    suspend fun commitRestoredReceipt(entity: ReceiptEntity, pages: List<RestoredPage>): RestoreCommitResult =
        withContext(ioDispatcher) {
            storageMutex.withLock {
                withContext(NonCancellable) { commitRestoredLocked(entity, pages) }
            }
        }

    private suspend fun commitRestoredLocked(entity: ReceiptEntity, pages: List<RestoredPage>): RestoreCommitResult {
        val uuid = entity.uuid
        // 1.
        checkDatabaseUsable()
        // 2.
        if (dao.countByUuid(uuid) != 0) return RestoreCommitResult.AlreadyPresent
        // 3.
        val deletedAt = entity.deletedAt
        if (deletedAt != null && TrashRetention.isExpired(deletedAt, clock.instant().toEpochMilli())) {
            return RestoreCommitResult.Expired
        }
        // 4.
        val dir = files.receiptDir(uuid)
        if (Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            val mismatch = leftoverMismatch(dir, pages)
            if (mismatch != null) {
                Log.w(TAG, "Receipt $uuid has a directory without a row that does not match the file ($mismatch); not adding it")
                return RestoreCommitResult.NotRestored(mismatch)
            }
            if (!FileTrees.deleteTree(dir)) throw IOException("Could not delete the leftover directory of $uuid")
            FileTrees.syncDirectory(files.receiptsRoot)
            Log.i(TAG, "Replaced the leftover directory of receipt $uuid by the file's identical pages")
        }
        // A receipt without pages gets an empty directory, like any other.
        val staging = files.stagingDir(uuid)
        if (!staging.isDirectory && !staging.mkdirs()) throw IOException("Could not create $staging")
        // 5.
        moveRecheckAndInsert(entity, pages.map { it.fileName }) { index, file ->
            Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && file.length() == pages[index].bytes
        }
        return RestoreCommitResult.Added
    }

    /**
     * The leftover rule's check: null when [dir] is a real directory whose entries are all regular files, each
     * byte-identical (SHA-256) to one of the pages committed now; otherwise why not.
     */
    private fun leftoverMismatch(dir: File, pages: List<RestoredPage>): String? {
        val path = dir.toPath()
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return "not a real directory"
        val committed = pages.mapTo(HashSet()) { it.sha256 }
        // DirectoryStream, not Files.list(...).toList(): Stream.toList() does not exist before Android 14.
        val entries = Files.newDirectoryStream(path).use { stream -> stream.toList() }
        for (entry in entries) {
            if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) return "${entry.fileName} is not a regular file"
            if (FileTrees.sha256Hex(entry.toFile()) !in committed) {
                return "${entry.fileName} differs from every page in the file"
            }
        }
        return null
    }

    /**
     * After a failed re-check or insert: deletes receipts/<uuid> only if a query succeeds and shows no row with
     * that uuid. If the query itself fails, the directory is kept, because losing images is worse than leaking them.
     */
    private suspend fun removeUnreferencedReceiptDir(uuid: String) {
        val rows = try {
            dao.countByUuid(uuid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not check for receipt $uuid; keeping its files", e)
            return
        }
        if (rows == 0) {
            if (!deleteReceiptDir(uuid)) Log.w(TAG, "Could not fully delete the unsaved receipt $uuid")
        } else {
            Log.w(TAG, "Receipt $uuid has a row after a failed save; keeping its files")
        }
    }

    /**
     * The editor's Save: stores [edit] (the user's own values and the note, only those that were changed or checked) and
     * sets `updated_at` to now, in one statement. Every value is brought into its stored form first; one that has none
     * throws [IllegalArgumentException] and nothing is written. The note is trimmed, and a blank one is stored as NULL.
     * Nothing can change in the trash.
     *
     * Does not take the storage mutex: it writes one row and no files, and Room serializes database writes, so it never
     * waits behind a long save. Throws [DatabaseFailedException] without writing once the database is failed.
     *
     * @return the number of updated rows: 1, or 0 when the receipt no longer exists or is in the trash.
     */
    suspend fun saveEdit(id: Long, edit: ReceiptEdit): Int = withContext(ioDispatcher) {
        require(edit.date.isNullOrEmpty() || StoredValues.date(edit.date) != null) { "Not a stored date" }
        require(edit.total == null || edit.total.amount.isEmpty() || StoredValues.isAmount(edit.total.amount)) { "Not a stored amount" }
        val currency = edit.total?.currency ?: edit.currency
        require(
            when (currency) {
                is ShownCurrency.Printed -> StoredValues.isSign(currency.sign)
                is ShownCurrency.Code -> StoredValues.isCurrency(currency.code)
                null -> true
            },
        ) { "Not a stored currency" }
        checkDatabaseUsable()
        val stored = edit.copy(
            merchant = edit.merchant?.let(StoredValues::merchant),
            note = edit.note?.let { StoredValues.note(it).orEmpty() },
        )
        dao.saveEdit(id, stored, clock.instant().toEpochMilli())
    }

    private val _pagesReadAgain = MutableStateFlow<Set<Long>>(emptySet())

    /** The pages "Read again" was used on in this process; it is not offered on them a second time. */
    val pagesReadAgain: StateFlow<Set<Long>> = _pagesReadAgain.asStateFlow()

    /**
     * "Read again": puts the failed pages [pageIds] back in the queue, each with one attempt, and starts a run. The
     * user's values stay; what was found on the paper may change. Throws [DatabaseFailedException] without writing once
     * the database is failed.
     */
    suspend fun readAgain(pageIds: List<Long>): Unit = withContext(ioDispatcher) {
        checkDatabaseUsable()
        pageIds.forEach { id -> if (dao.readAgain(id) > 0) _pagesReadAgain.update { it + id } }
        onPagesAdded()
    }

    /**
     * Moves receipt [id] to the trash: one conditional update of `deleted_at` to the clock's current time. Its rows and
     * files stay exactly where they are. Without the storage mutex, like a note write. Throws [DatabaseFailedException]
     * without writing once the database is failed.
     *
     * @return true when the receipt moved; false when it was already in the trash or is gone (not an error).
     */
    suspend fun moveToTrash(id: Long): Boolean = withContext(ioDispatcher) {
        checkDatabaseUsable()
        dao.moveToTrash(id, clock.instant().toEpochMilli()) == 1
    }

    /** The outcome of [restoreFromTrash]. */
    enum class RestoreResult {
        /** The receipt left the trash. */
        RESTORED,

        /** It was already out of the trash (restored meanwhile); shown like a success. */
        ALREADY_RESTORED,

        /** It no longer exists: it was deleted permanently meanwhile. */
        GONE,
    }

    /**
     * Takes receipt [id] out of the trash: one conditional update that clears `deleted_at`; `updated_at` does not
     * change. Without the storage mutex: its safety against a permanent delete comes from that delete's
     * compare-and-delete. Throws [DatabaseFailedException] without writing once the database is failed; a failing
     * query throws.
     */
    suspend fun restoreFromTrash(id: Long): RestoreResult = withContext(ioDispatcher) {
        checkDatabaseUsable()
        if (dao.restoreFromTrash(id) == 1) return@withContext RestoreResult.RESTORED
        val row = dao.findById(id) ?: return@withContext RestoreResult.GONE
        // Restored, then moved to the trash again, between the update and the query: report a failure, so the user
        // sees it is still in the trash and can try again.
        check(row.deletedAt == null) { "Receipt $id changed while it was restored" }
        RestoreResult.ALREADY_RESTORED
    }

    /** The outcome of [deletePermanently]: how many targets were deleted, skipped (changed or gone) or failed. */
    data class PermanentDeleteResult(val deleted: Int, val skipped: Int, val failed: Int)

    private enum class Outcome { DELETED, SKIPPED }

    /**
     * Deletes [targets] permanently: rows, page rows and every image file (docs/CONSTRAINTS.md, rule 4), each target on
     * its own under the storage mutex (so a long batch blocks a save's commit for at most one receipt). Each target
     * first waits while a backup export has permanent deletes paused ([withPermanentDeletesPaused]). A target is
     * deleted only if it is still in the trash with exactly the `deleted_at` the caller saw; a receipt restored
     * meanwhile (or restored and moved to the trash again) is skipped with its files untouched, and so is one already
     * gone.
     *
     * Per target: status check, lookup and comparison, path validation, marker, status re-check, compare-and-delete of
     * the row, status re-check, directory, marker. Throws [DatabaseFailedException] (stopping the batch) once the
     * database is failed. Any other failure of one target is counted, and the next target is still tried; such a
     * receipt stays in the trash, or its marker lets the next start finish it ([finishPendingDeletes]).
     */
    suspend fun deletePermanently(targets: List<TrashedRef>): PermanentDeleteResult = withContext(ioDispatcher) {
        var deleted = 0
        var skipped = 0
        var failed = 0
        for (target in targets) {
            val outcome = try {
                permanentDeleteGate.withLock { storageMutex.withLock { deletePermanentlyLocked(target) } }
            } catch (e: DatabaseFailedException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete receipt ${target.id} permanently", e)
                null
            }
            when (outcome) {
                Outcome.DELETED -> deleted++
                Outcome.SKIPPED -> skipped++
                null -> failed++
            }
        }
        PermanentDeleteResult(deleted, skipped, failed)
    }

    private suspend fun deletePermanentlyLocked(target: TrashedRef): Outcome {
        // 1. Database failed: touch nothing.
        checkDatabaseUsable()
        // 2. Gone (already deleted), or no longer in the trash exactly as the caller saw it: skip. A failing query
        // throws; nothing is touched.
        val receipt = dao.findById(target.id) ?: return Outcome.SKIPPED
        if (receipt.deletedAt != target.deletedAt) return Outcome.SKIPPED
        val uuid = receipt.uuid
        // 3. Validate the directory path before deleting anything; an invalid uuid or path throws here.
        files.receiptDir(uuid)

        // From the marker on, finish even if the caller is cancelled.
        return withContext(NonCancellable) {
            // 4. The marker: this delete was decided.
            files.writeDeleteMarker(uuid)

            // 5. Failed now: nothing is deleted. The marker stays; the next start that reaches READY sees the row
            // and removes it.
            beforeRowDeleteForTest()
            checkDatabaseUsable()

            // 6. The row, only if it is still in the trash with the same deleted_at (page rows go with it). If this
            // throws, the outcome is unknown: the marker stays and finishPendingDeletes decides by querying.
            if (dao.deleteIfTrashedAt(target.id, target.deletedAt) != 1) {
                // Only a successful query proves the row is gone. Otherwise the receipt changed after step 2
                // (restored, or restored and moved to the trash again): its files stay untouched.
                if (dao.countByUuid(uuid) != 0) {
                    Log.i(TAG, "Receipt ${target.id} changed before its permanent delete; skipping it")
                    if (!files.removeDeleteMarker(uuid)) {
                        Log.w(TAG, "The delete marker of receipt $uuid stays until the next start")
                    }
                    return@withContext Outcome.SKIPPED
                }
            }
            afterRowDeleteForTest()

            // 7. Failed now: the row is gone, but the files and the marker are kept; the next start that reaches
            // READY deletes both.
            if (isDatabaseFailed()) {
                Log.w(TAG, "Database failed after deleting the row of receipt $uuid; its files are deleted later")
                return@withContext Outcome.DELETED
            }

            // 8.-9. The directory (missing counts as gone), then the marker.
            finishFilesOfDeletedReceipt(uuid)
            Outcome.DELETED
        }
    }

    /**
     * The 30-day rule (owner decision): deletes permanently every receipt that has been in the trash for at least
     * [TrashRetention.PERIOD], read once from the clock. Each candidate goes through [deletePermanently], so one
     * restored after the candidates were read is never deleted. Called once per start, after READY and after
     * [finishPendingDeletes], and never in a start that needed a safety copy. A receipt outside the trash is never a
     * candidate. A failing query or a failed database stops it; the next start tries again.
     */
    suspend fun purgeExpiredTrash(): PermanentDeleteResult = withContext(ioDispatcher) {
        checkDatabaseUsable()
        val cutoff = TrashRetention.cutoff(clock.instant().toEpochMilli())
        val candidates = dao.findTrashedUpTo(cutoff)
        afterPurgeCandidatesForTest(candidates)
        val result = deletePermanently(candidates)
        Log.i(TAG, "Trash purge: ${result.deleted} deleted, ${result.skipped} skipped, ${result.failed} failed")
        result
    }

    /**
     * Finishes deletes that were interrupted (crash, failure or FAILED status), one delete marker at a time. Called
     * once the database status is READY, never while it is OPENING or failed, and never in a start that needed a
     * safety copy. Not a sweep: it only touches receipts the user confirmed for deletion, and deletes files only right
     * after a successful query proved the row is gone. A receipt directory without a marker is never touched.
     *
     * - Row exists (the delete never reached the row, or the receipt was restored before it did): only the marker is
     *   removed; the receipt stays intact where it is (in the list or in the trash).
     * - No row: the directory is deleted, then the marker.
     * - Status FAILED, or the query fails: stop and keep every remaining marker and directory.
     * - A marker name that is not a canonical uuid: logged and left alone.
     */
    suspend fun finishPendingDeletes(): Unit = withContext(ioDispatcher) {
        storageMutex.withLock {
            withContext(NonCancellable) { finishPendingDeletesLocked() }
        }
    }

    private suspend fun finishPendingDeletesLocked() {
        for (name in files.deleteMarkerNames()) {
            if (!ReceiptFiles.isCanonicalUuid(name)) {
                Log.w(TAG, "Ignoring an unexpected entry in pending-deletes: '$name'")
                continue
            }
            if (isDatabaseFailed()) {
                Log.w(TAG, "Database FAILED; keeping the remaining delete markers")
                return
            }
            val rows = try {
                dao.countByUuid(name)
            } catch (e: Exception) {
                Log.w(TAG, "Could not check for receipt $name; keeping the remaining delete markers", e)
                return
            }
            try {
                if (rows != 0) {
                    // The delete never reached the row: the receipt is intact and the user can delete it again.
                    Log.i(TAG, "Receipt $name still exists; removing its stale delete marker")
                    files.removeDeleteMarker(name)
                    continue
                }
                // The query proved the row is gone. Re-check the status right before deleting files.
                if (isDatabaseFailed()) {
                    Log.w(TAG, "Database FAILED; keeping the remaining delete markers")
                    return
                }
                finishFilesOfDeletedReceipt(name)
            } catch (e: Exception) {
                // For example an invalid path (a symbolic link): logged, the marker stays.
                Log.w(TAG, "Could not finish the delete of receipt $name", e)
            }
        }
    }

    /**
     * Steps 8 and 9 of a delete, for a receipt whose row is known to be gone: deletes its directory (missing
     * counts as gone), then its marker. If the directory is not gone, the marker stays for the next start.
     */
    private fun finishFilesOfDeletedReceipt(uuid: String) {
        val gone = try {
            deleteReceiptDir(uuid)
        } catch (e: Exception) {
            Log.w(TAG, "Could not delete the files of receipt $uuid", e)
            false
        }
        if (!gone) {
            Log.w(TAG, "Files of receipt $uuid are not fully deleted; retrying at the next start")
            return
        }
        val markerRemoved = try {
            files.removeDeleteMarker(uuid)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove the delete marker of receipt $uuid", e)
            false
        }
        // A marker left behind is harmless: the next start finds no row and no directory and removes it.
        if (!markerRemoved) Log.w(TAG, "The delete marker of receipt $uuid stays until the next start")
    }

    private companion object {
        const val TAG = "ReceiptRepository"
    }
}

/**
 * A write was refused because the database status is [DatabaseStatus.FAILED] or [DatabaseStatus.BACKUP_FAILED];
 * nothing was written to it.
 */
class DatabaseFailedException : IllegalStateException("The database is unusable (FAILED); nothing was written")
