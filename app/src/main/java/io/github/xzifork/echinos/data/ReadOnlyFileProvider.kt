package io.github.xzifork.echinos.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Lends files to the app the user picks: read only, only the files of one kind, nothing written.
 *
 * - Declared in the manifest with authority `<packageName>.<name>`, not exported and with `grantUriPermissions`, so
 *   another app reaches only the files handed to it. Its paths file has exactly one root, called [root]: nothing else in
 *   the app's storage has a URI, and [FileProvider] refuses any path whose canonical form leaves the root.
 * - Defence in depth, even if a grant were wrong: [openFile] opens only in mode `"r"` (any other mode throws
 *   [SecurityException]); [delete] deletes nothing; [insert] and [update] throw. [openFile], [query] and [getType]
 *   accept only `<root>/<uuid>/<file name>` exactly ([ReceiptFiles.isCanonicalUuid], [isValidFileName]) and refuse
 *   anything else ([openFile] with [FileNotFoundException], [query] with [IllegalArgumentException], [getType] with
 *   null); [openFile] serves only a regular file (never a link or a directory).
 * - [getType] decides from the name alone and never looks at the file (it can be called without a grant).
 *
 * It never touches the database or the app's container, so a process that another app starts in the background to read a
 * file only serves the file.
 */
abstract class ReadOnlyFileProvider(private val root: String, private val authority: (Context) -> String) : FileProvider() {

    protected abstract fun isValidFileName(fileName: String): Boolean

    /** Where the file is, checked by [ReceiptFiles]; throws when it would leave the root. */
    protected abstract fun fileOf(files: ReceiptFiles, uuid: String, fileName: String): File

    protected abstract fun typeOf(fileName: String): String?

    /** The name other apps see when it is not the stored [fileName]. */
    protected open fun displayName(uri: Uri, fileName: String): String? = null

    final override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != READ_MODE) throw SecurityException("Files are lent read-only")
        val ref = refOf(uri) ?: throw FileNotFoundException("Not a lent file")
        val file = resolve(ref) ?: throw FileNotFoundException("Not a lent file")
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) throw FileNotFoundException("No such file")
        return super.openFile(ref.canonicalUri, READ_MODE) ?: throw FileNotFoundException("No such file")
    }

    final override fun openFile(uri: Uri, mode: String, signal: CancellationSignal?): ParcelFileDescriptor = openFile(uri, mode)

    final override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val ref = refOf(uri) ?: throw IllegalArgumentException("Not a lent file")
        resolve(ref) ?: throw IllegalArgumentException("Not a lent file")
        val target = displayName(uri, ref.fileName)
            ?.let { ref.canonicalUri.buildUpon().appendQueryParameter(DISPLAY_NAME_PARAMETER, it).build() }
            // FileProvider then reports the stored file name.
            ?: ref.canonicalUri
        return super.query(target, projection, null, null, null)
    }

    final override fun getType(uri: Uri): String? = refOf(uri)?.let { typeOf(it.fileName) }

    /** Deletes nothing: [FileProvider.delete] would delete the file. */
    final override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    final override fun insert(uri: Uri, values: ContentValues?): Uri =
        throw UnsupportedOperationException("Files are lent read-only")

    final override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Files are lent read-only")

    /** A file this provider may serve, with the URI rebuilt from its validated parts (no query, no fragment). */
    private class FileRef(val uuid: String, val fileName: String, val canonicalUri: Uri)

    /** The file [uri] names, or null unless it is exactly `content://<authority>/<root>/<uuid>/<file name>`. */
    private fun refOf(uri: Uri): FileRef? {
        val authority = authority(requireContext())
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority != authority) return null
        val segments = uri.pathSegments
        if (segments.size != 3 || segments[0] != root) return null
        val uuid = segments[1]
        val fileName = segments[2]
        if (!ReceiptFiles.isCanonicalUuid(uuid) || !isValidFileName(fileName)) return null
        // Only the plain form: no encoded characters, no empty or extra segments.
        val path = "/$root/$uuid/$fileName"
        if (uri.encodedPath != path) return null
        val canonicalUri = Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(authority).path(path).build()
        return FileRef(uuid, fileName, canonicalUri)
    }

    /** The file, through [ReceiptFiles]' canonical containment check; null when it would leave the root. */
    private fun resolve(ref: FileRef): File? {
        val context = requireContext()
        return try {
            fileOf(ReceiptFiles(context.filesDir, context.cacheDir), ref.uuid, ref.fileName)
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    protected companion object {
        /** The query parameter [FileProvider.getUriForFile] uses for a display name. */
        const val DISPLAY_NAME_PARAMETER = "displayName"

        private const val READ_MODE = "r"
    }
}
