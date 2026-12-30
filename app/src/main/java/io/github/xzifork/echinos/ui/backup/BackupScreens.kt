package io.github.xzifork.echinos.ui.backup

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.xzifork.echinos.ui.rememberSystemScreen

/**
 * What the list's ⋮ menu needs for export and import: the activity-scoped view model and Android's save screen
 * ([rememberSaveScreen]) and open screen ([rememberOpenScreen]).
 */
class BackupUi(
    val viewModel: BackupViewModel,
    val showSaveScreen: (suggestedName: String) -> Unit,
    val showOpenScreen: () -> Unit,
)

/** What the open screen offers: ZIP files, also when a provider reports them as generic binary data. */
val IMPORT_MIME_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/x-zip", "application/octet-stream")

/**
 * Android's "save as" screen for a backup (the Storage Access Framework): the owner chooses where it goes; the app never
 * chooses. [onDocumentCreated] receives the new document, or null after Back. No persistable grant is taken.
 */
@Composable
fun rememberSaveScreen(onDocumentCreated: (Uri?) -> Unit, onUnavailable: () -> Unit): (suggestedName: String) -> Unit =
    rememberSystemScreen(ActivityResultContracts.CreateDocument("application/zip"), onDocumentCreated, onUnavailable)

/**
 * Android's "open" screen for a backup ([IMPORT_MIME_TYPES]). [onDocumentPicked] receives the picked document, or null
 * after Back. The read grant lasts while MainActivity's task exists; no persistable grant is taken.
 */
@Composable
fun rememberOpenScreen(onDocumentPicked: (Uri?) -> Unit, onUnavailable: () -> Unit): () -> Unit {
    val open = rememberSystemScreen(ActivityResultContracts.OpenDocument(), onDocumentPicked, onUnavailable)
    return remember(open) { { open(IMPORT_MIME_TYPES) } }
}
