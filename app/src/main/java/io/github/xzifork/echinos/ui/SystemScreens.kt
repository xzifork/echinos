package io.github.xzifork.echinos.ui

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * Opens one of Android's own screens ([contract]: the photo picker, the save screen, the open screen) and hands its
 * result to [onResult]. When it cannot be opened, for example because no app can show it, [onUnavailable] is called
 * instead of crashing.
 *
 * Called from the first frame: the result launcher re-registers under a saveable key, so a result is still delivered
 * when the activity was recreated while the screen was open.
 */
@Composable
internal fun <I, O> rememberSystemScreen(
    contract: ActivityResultContract<I, O>,
    onResult: (O) -> Unit,
    onUnavailable: () -> Unit,
): (I) -> Unit {
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val launcher = rememberLauncherForActivityResult(contract) { result -> currentOnResult(result) }
    return remember(launcher) {
        { input ->
            try {
                launcher.launch(input)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not open the screen of ${contract.javaClass.simpleName}", e)
                currentOnUnavailable()
            }
        }
    }
}

private const val TAG = "SystemScreens"
