package io.github.xzifork.echinos.testutil

import android.content.Context
import io.github.xzifork.echinos.data.ReceiptFiles
import java.io.File

/**
 * The app's file layout, with hooks at the steps of a save and a permanent delete, for tests in which something fails,
 * waits or changes exactly there.
 */
class HookedReceiptFiles(
    context: Context,
    /** Right after a receipt's files moved into receipts/, before they are checked again and its row is inserted. */
    private val afterCommit: (receiptDir: File) -> Unit = {},
    /** Right after a permanent delete wrote its marker, before the receipt's row is deleted. */
    private val afterDeleteMarker: () -> Unit = {},
    /** Whether the directory of a receipt can be deleted: false leaves it, as a failed delete does. */
    private val canDeleteReceiptDir: (uuid: String) -> Boolean = { true },
) : ReceiptFiles(context.filesDir, context.cacheDir) {

    override fun commitStaging(uuid: String) {
        super.commitStaging(uuid)
        afterCommit(receiptDir(uuid))
    }

    override fun writeDeleteMarker(uuid: String) {
        super.writeDeleteMarker(uuid)
        afterDeleteMarker()
    }

    override fun deleteReceiptDir(uuid: String): Boolean = canDeleteReceiptDir(uuid) && super.deleteReceiptDir(uuid)
}
