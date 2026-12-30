package io.github.xzifork.echinos.data

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.UUID

/**
 * The only place that builds and validates receipt file paths; nothing else concatenates paths.
 * Every violation throws before a file is read, written or deleted.
 *
 * Layout:
 * ```
 * filesDir/receipts/<receipt-uuid>/<page-file-uuid>.<ext>   committed images (the only place images live)
 * filesDir/staging/<receipt-uuid>/<page-file-uuid>.part     a page being copied (staging only, never committed)
 * filesDir/staging/<receipt-uuid>/<page-file-uuid>.<ext>    a copied page, renamed once its format is known
 * filesDir/pending-deletes/<receipt-uuid>                   empty delete markers: the user confirmed deleting it
 * cacheDir/report/<random uuid>/receipt-<time>.txt          the text file of the last report, for the mail app
 * ```
 * staging/ is wiped at app start. `<ext>` is one of [KNOWN_EXTENSIONS]; `.part` is never a valid page name. An import
 * stages the receipts it adds the same way, named by the file's receipt uuid and page ids. Images are only ever written
 * below filesDir (docs/CONSTRAINTS.md, rule 2). Nothing here sweeps receipts/: an unreferenced receipt directory is
 * left alone, because a sweep would delete every image if the database were ever empty or unreadable ("leak rather than
 * lose"). A receipt directory is only ever deleted by a running delete, by the cleanup of a failed save, when finishing
 * a delete the user confirmed (a marker exists), or by an import's leftover rule for the one uuid it commits, when
 * every file in it is byte-identical to a page it commits ([ReceiptRepository.commitImportedReceipt]).
 *
 * Every recursive delete goes through one walk that never follows symbolic links ([FileTrees.deleteTree]): a link
 * is deleted as a link, never its target.
 */
open class ReceiptFiles(filesDir: File, cacheDir: File) {

    private val filesRoot: File = filesDir.canonicalFile
    private val cacheRoot: File = cacheDir.canonicalFile

    /** filesDir/receipts: committed receipt directories. */
    val receiptsRoot: File = File(filesRoot, RECEIPTS_DIR)

    /** filesDir/staging: in-progress saves; never holds committed data. */
    val stagingRoot: File = File(filesRoot, STAGING_DIR)

    /**
     * filesDir/pending-deletes: one empty marker file per receipt whose delete the user confirmed and that may not
     * have finished yet. App-internal state; never exported.
     */
    val pendingDeletesRoot: File = File(filesRoot, PENDING_DELETES_DIR)

    /** cacheDir/report: the text file of the last report ([newReportFile]). */
    private val reportRoot: File = File(cacheRoot, REPORT_DIR)

    /** A new receipt identity: random UUID v4, canonical lowercase. */
    fun newReceiptUuid(): String = UUID.randomUUID().toString()

    /** A new page identity (random UUID v4, canonical lowercase): the base of its staged and final file names. */
    fun newPageUuid(): String = UUID.randomUUID().toString()

    /** `<pageUuid>.<extension>`, validated. */
    fun pageFileName(pageUuid: String, extension: String): String {
        require(extension in KNOWN_EXTENSIONS) { "Unknown image extension: $extension" }
        return requirePageFileName("${requireUuid(pageUuid, "page")}.$extension")
    }

    fun receiptDir(uuid: String): File =
        requireInside(receiptsRoot, File(receiptsRoot, requireReceiptUuid(uuid)))

    open fun pageFile(uuid: String, fileName: String): File {
        val dir = receiptDir(uuid)
        return requireInside(dir, File(dir, requirePageFileName(fileName)))
    }

    /**
     * [pageFile], or null (logged) when its stored name is invalid or its path cannot be resolved (canonicalFile can fail
     * on a broken filesystem): a page that cannot be shown, not a failed database.
     */
    fun pageFileOrNull(uuid: String, fileName: String): File? = try {
        pageFile(uuid, fileName)
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Invalid page file name in receipt $uuid", e)
        null
    } catch (e: IOException) {
        Log.w(TAG, "Could not resolve a page file of receipt $uuid", e)
        null
    }

    fun stagingDir(uuid: String): File =
        requireInside(stagingRoot, File(stagingRoot, requireReceiptUuid(uuid)))

    fun stagingPageFile(uuid: String, fileName: String): File {
        val dir = stagingDir(uuid)
        return requireInside(dir, File(dir, requirePageFileName(fileName)))
    }

    /**
     * filesDir/staging/<uuid>/<pageUuid>.part: a page while it is copied, before its format is known. The only
     * builder that accepts the `.part` name; it is never a valid page name, so it can never reach receipts/.
     */
    fun stagingPartFile(uuid: String, pageUuid: String): File {
        val dir = stagingDir(uuid)
        return requireInside(dir, File(dir, "${requireUuid(pageUuid, "page")}.$PART_EXTENSION"))
    }

    /**
     * Renames the staged `<pageUuid>.part` to its final name `<pageUuid>.<extension>` (in staging/<uuid>/, before
     * the commit) and returns the final name. Throws if the rename fails.
     */
    fun renameStagedPart(uuid: String, pageUuid: String, extension: String): String {
        val fileName = pageFileName(pageUuid, extension)
        Files.move(
            stagingPartFile(uuid, pageUuid).toPath(),
            stagingPageFile(uuid, fileName).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        return fileName
    }

    /** filesDir/pending-deletes/<uuid>: the delete marker of one receipt. */
    fun deleteMarker(uuid: String): File =
        requireInside(pendingDeletesRoot, File(pendingDeletesRoot, requireReceiptUuid(uuid)))

    /** cacheDir/report/<reportUuid>/<fileName>: the text file of a report. */
    fun reportFile(reportUuid: String, fileName: String): File {
        require(isValidReportFileName(fileName)) { "Not a valid report file name: '$fileName'" }
        val dir = File(reportRoot, requireUuid(reportUuid, "report"))
        return requireInside(reportRoot, File(dir, fileName), root = cacheRoot)
    }

    /**
     * The place for the text file of a new report, called [fileName]; the last one is deleted. Its directory has a new
     * name, so a mail that still points to the last one can never send this one.
     */
    fun newReportFile(fileName: String): File {
        val file = reportFile(UUID.randomUUID().toString(), fileName)
        if (!deleteReport()) throw IOException("Could not delete the last report")
        Files.createDirectories(file.parentFile!!.toPath())
        return file
    }

    /** Deletes the text file of the last report. Returns true when there is none afterwards. */
    fun deleteReport(): Boolean = FileTrees.deleteTree(reportRoot)

    /** [deleteReport], once the report is a day old. */
    fun deleteOldReport(nowMillis: Long) {
        val writtenAt = reportRoot.lastModified()
        if (writtenAt > 0 && nowMillis - writtenAt >= REPORT_MAX_AGE.toMillis()) deleteReport()
    }

    /**
     * Deletes everything in filesDir/staging/. Called synchronously at app start, before any save can begin.
     * Staging never holds committed data, so this can never delete a saved receipt. Nothing else is wiped.
     */
    fun wipeStaging() {
        if (!FileTrees.deleteTree(stagingRoot)) Log.w(TAG, "Could not fully wipe $stagingRoot")
    }

    /**
     * Deletes filesDir/receipts/<uuid> and everything in it, then syncs filesDir/receipts so the delete survives a
     * power loss. Returns true when the directory is gone afterwards; a directory that does not exist counts as
     * already gone. Throws (before anything is deleted) if [uuid] or the path is invalid.
     */
    open fun deleteReceiptDir(uuid: String): Boolean {
        val dir = receiptDir(uuid)
        if (!Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) return true
        val gone = FileTrees.deleteTree(dir)
        FileTrees.syncDirectory(receiptsRoot)
        return gone
    }

    /** Deletes filesDir/staging/<uuid> (a failed save). Returns true when it is gone afterwards. */
    fun deleteStagingDir(uuid: String): Boolean = FileTrees.deleteTree(stagingDir(uuid))

    /**
     * Writes the delete marker of [uuid] (keeps it if it already exists), then syncs filesDir/pending-deletes so it
     * survives a power loss. Throws if the marker cannot be written; nothing has been deleted then.
     */
    open fun writeDeleteMarker(uuid: String) {
        val marker = deleteMarker(uuid)
        if (!pendingDeletesRoot.isDirectory) {
            Files.createDirectories(pendingDeletesRoot.toPath())
            FileTrees.syncDirectory(filesRoot)
        }
        if (!marker.createNewFile() && !marker.isFile) throw IOException("Could not write the delete marker of $uuid")
        FileTrees.syncDirectory(pendingDeletesRoot)
    }

    /**
     * Removes the delete marker of [uuid] (a link is removed as a link), then syncs filesDir/pending-deletes.
     * Returns true when no marker is left.
     */
    fun removeDeleteMarker(uuid: String): Boolean {
        val marker = deleteMarker(uuid).toPath()
        return try {
            Files.deleteIfExists(marker)
            FileTrees.syncDirectory(pendingDeletesRoot)
            true
        } catch (e: IOException) {
            Log.w(TAG, "Could not remove the delete marker of $uuid", e)
            false
        }
    }

    /**
     * The names of all entries in filesDir/pending-deletes, sorted. Names are not validated here: callers check
     * [isCanonicalUuid] and leave anything else alone.
     */
    fun deleteMarkerNames(): List<String> = pendingDeletesRoot.list().orEmpty().sorted()

    /**
     * Atomically moves filesDir/staging/<uuid> to filesDir/receipts/<uuid> (a rename within filesDir), then
     * syncs filesDir/receipts so the rename survives a power loss.
     */
    open fun commitStaging(uuid: String) {
        val from = stagingDir(uuid)
        val to = receiptDir(uuid)
        if (!from.isDirectory) throw IOException("Nothing staged for $uuid")
        if (to.exists()) throw IOException("Receipt directory already exists: $uuid")
        Files.createDirectories(receiptsRoot.toPath())
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        FileTrees.syncDirectory(receiptsRoot)
    }

    /**
     * Best-effort delete of one of the document scanner's temporary output files, after its copy is committed.
     * Only `file://` URIs whose canonical path is inside this app's own cacheDir are deleted. Content URIs
     * (gallery import) are never touched and return false. A `file://` URI outside cacheDir throws.
     */
    fun deleteScannerTempFile(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_FILE) return false
        val path = uri.path ?: return false
        val file = File(path).canonicalFile
        require(isStrictlyInside(cacheRoot, file)) { "Refusing to delete a file outside cacheDir: $file" }
        return file.isFile && file.delete()
    }

    /**
     * [candidate], once it resolves inside [parent] (one of the roots above, or a receipt directory checked against its
     * root) and [parent] inside [root]. Compares canonical paths, so neither a symlink nor ".." can escape.
     */
    private fun requireInside(parent: File, candidate: File, root: File = filesRoot): File {
        val canonicalParent = parent.canonicalFile
        require(isStrictlyInside(root, canonicalParent)) { "$parent resolves outside $root" }
        require(isStrictlyInside(canonicalParent, candidate.canonicalFile)) { "$candidate resolves outside $parent" }
        return candidate
    }

    companion object {
        private const val TAG = "ReceiptFiles"
        const val RECEIPTS_DIR = "receipts"
        const val STAGING_DIR = "staging"
        const val PENDING_DELETES_DIR = "pending-deletes"
        const val REPORT_DIR = "report"

        /** The mail app may read the text file of a report only when the mail is sent. */
        private val REPORT_MAX_AGE: Duration = Duration.ofDays(1)

        private val REPORT_FILE_NAME = Regex("""receipt-\d{4}-\d{2}-\d{2}-\d{4}\.txt""")

        /** A page being copied into staging; never a valid page name. */
        private const val PART_EXTENSION = "part"

        /** Extensions a page file may have (lowercase): those of [ImageFormat]. */
        val KNOWN_EXTENSIONS: Set<String> = ImageFormat.entries.mapTo(LinkedHashSet()) { it.extension }

        /** True if [value] is a canonical lowercase UUID string. */
        fun isCanonicalUuid(value: String): Boolean =
            try {
                UUID.fromString(value).toString() == value
            } catch (e: IllegalArgumentException) {
                false
            }

        /** True if [name] is `<canonical lowercase uuid>.<known extension>`. */
        fun isValidPageFileName(name: String): Boolean {
            val dot = name.lastIndexOf('.')
            if (dot <= 0) return false
            return isCanonicalUuid(name.substring(0, dot)) && name.substring(dot + 1) in KNOWN_EXTENSIONS
        }

        /** True if [name] is `receipt-<date and time>.txt`. */
        fun isValidReportFileName(name: String): Boolean = REPORT_FILE_NAME.matches(name)

        fun requireReceiptUuid(uuid: String): String = requireUuid(uuid, "receipt")

        private fun requireUuid(uuid: String, what: String): String {
            require(isCanonicalUuid(uuid)) { "Not a canonical lowercase $what UUID: '$uuid'" }
            return uuid
        }

        fun requirePageFileName(name: String): String {
            require(isValidPageFileName(name)) { "Not a valid page file name: '$name'" }
            return name
        }

        /** Both arguments must already be canonical. */
        private fun isStrictlyInside(parent: File, child: File): Boolean =
            child.path.startsWith(parent.path + File.separator)
    }
}
