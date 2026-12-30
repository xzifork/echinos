package io.github.xzifork.echinos.ui.error

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.xzifork.echinos.data.DatabaseBackupFailure
import io.github.xzifork.echinos.testutil.captureNotBlank
import io.github.xzifork.echinos.testutil.updateActions
import io.github.xzifork.echinos.ui.theme.EchinosTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi screenshots of the database-error screen after a failed safety copy (its two lines on what to do, with
 * "Close app"), in light and dark mode; UpdateScreenshotTest has the states with an update.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class DatabaseErrorScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        composeRule.activity.enableEdgeToEdge()
    }

    private fun shoot(failure: DatabaseBackupFailure, name: String) {
        composeRule.setContent { EchinosTheme { DatabaseErrorScreen(updateActions(), failure = failure, onClose = {}) } }
        composeRule.waitForIdle()
        captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }
    }

    private val noSpace = DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000)
    private val other = DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO)

    @Test
    fun database_backup_failed_no_space_light() = shoot(noSpace, "database_backup_failed_no_space_light")

    @Test
    @Config(qualifiers = "+night")
    fun database_backup_failed_no_space_dark() = shoot(noSpace, "database_backup_failed_no_space_dark")

    @Test
    fun database_backup_failed_other_light() = shoot(other, "database_backup_failed_other_light")

    @Test
    @Config(qualifiers = "+night")
    fun database_backup_failed_other_dark() = shoot(other, "database_backup_failed_other_dark")
}
