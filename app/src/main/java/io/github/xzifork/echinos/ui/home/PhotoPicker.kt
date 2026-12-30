package io.github.xzifork.echinos.ui.home

import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.xzifork.echinos.ui.rememberSystemScreen

/**
 * Opens the photo picker for gallery import: images only, numbered in the order they are tapped, no permission. On
 * Android 11 and 12 without the system photo picker, androidx falls back to Google Play services' picker or the system
 * document picker (also without a permission).
 *
 * - [onImagesPicked] receives the picked images' URIs in tap order, or an empty list when the picker was
 *   cancelled. Their read access is temporary (it ends with MainActivity's task), so they are read right away
 *   and never stored; no persistable grant is taken and nothing is written to them.
 * - [onUnavailable] is called when no app can show a picker.
 */
@Composable
fun rememberPhotoPicker(onImagesPicked: (List<Uri>) -> Unit, onUnavailable: () -> Unit): () -> Unit {
    // The default maximum: MediaStore.getPickImagesMaxLimit() (usually 100); no app page limit.
    val open = rememberSystemScreen(ActivityResultContracts.PickMultipleVisualMedia(), onImagesPicked, onUnavailable)
    return remember(open) {
        {
            open(
                PickVisualMediaRequest(
                    mediaType = ActivityResultContracts.PickVisualMedia.ImageOnly,
                    isOrderedSelection = true,
                ),
            )
        }
    }
}
