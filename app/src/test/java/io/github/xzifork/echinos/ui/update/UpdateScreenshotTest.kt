package io.github.xzifork.echinos.ui.update

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.xzifork.echinos.data.DatabaseBackupFailure
import io.github.xzifork.echinos.data.ReadingState
import io.github.xzifork.echinos.data.update.UpdateDialog
import io.github.xzifork.echinos.data.update.UpdateFailure
import io.github.xzifork.echinos.data.update.UpdateState
import io.github.xzifork.echinos.data.update.UpdateStatus
import io.github.xzifork.echinos.testutil.ScreenshotSamples
import io.github.xzifork.echinos.testutil.ThemeWithFakeImages
import io.github.xzifork.echinos.testutil.appRelease
import io.github.xzifork.echinos.testutil.captureScreen
import io.github.xzifork.echinos.testutil.fakeReceiptBitmap
import io.github.xzifork.echinos.testutil.homeActions
import io.github.xzifork.echinos.testutil.updateActions
import io.github.xzifork.echinos.ui.ReceiptRow
import io.github.xzifork.echinos.ui.backup.BackupSamples
import io.github.xzifork.echinos.ui.backup.BackupSurface
import io.github.xzifork.echinos.ui.error.DatabaseErrorScreen
import io.github.xzifork.echinos.ui.home.HomeScreen
import io.github.xzifork.echinos.ui.home.HomeScreenScreenshotTest
import io.github.xzifork.echinos.ui.home.HomeUiState
import io.github.xzifork.echinos.ui.home.receiptListItems
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi screenshots of the app's updates, light, dark and at the largest font size: every state of the card, the last
 * entry of the ⋮ menu with its dot, the dialogs, and the two screens that only an update helps.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class UpdateScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var defaultTimeZone: TimeZone
    private lateinit var defaultLocale: Locale

    @Before
    fun setUp() {
        defaultTimeZone = TimeZone.getDefault()
        defaultLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(HomeScreenScreenshotTest.SAMPLE_ZONE))
        Locale.setDefault(Locale.US)
        composeRule.activity.enableEdgeToEdge()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(defaultTimeZone)
        Locale.setDefault(defaultLocale)
    }

    private var shown by mutableStateOf<Pair<String, @Composable () -> Unit>?>(null)

    /** Captures each of [screens] under its name with [suffix], one after the other. */
    private fun shoot(suffix: String, screens: List<Pair<String, @Composable () -> Unit>>) {
        val receiptImage = fakeReceiptBitmap()
        // The line of a starting download moves forever, and only while the clock is paused.
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ThemeWithFakeImages(receiptImage) { shown?.let { (name, content) -> key(name) { content() } } }
        }
        screens.forEach { screen ->
            composeRule.runOnUiThread { shown = screen }
            // Twice: a menu's window is laid out first and drawn after that.
            repeat(2) {
                composeRule.waitForIdle()
                composeRule.mainClock.advanceTimeBy(1_000)
            }
            captureScreen("update_${screen.first}_$suffix")
        }
    }

    private val release = appRelease("0.5.0")
    private val available = UpdateState(UpdateStatus.Available(release), showsCard = true, installedVersion = "0.4.0")
    private val downloading = available.copy(status = UpdateStatus.Downloading(release, 12_000_000))
    private val waiting = available.copy(status = UpdateStatus.Downloading(release, 12_000_000, isWaitingForInternet = true))
    private val ready = available.copy(status = UpdateStatus.Ready(release))

    private fun failed(reason: UpdateFailure) = available.copy(status = UpdateStatus.Failed(release, reason))

    @Composable
    private fun Home(
        update: UpdateState,
        receipts: List<ReceiptRow> = ScreenshotSamples.homeRows,
        menuOpen: Boolean = false,
        canInstall: Boolean = true,
        readingNotice: ReadingState? = null,
    ) = HomeScreen(
        state = HomeUiState(
            listItems = receiptListItems(receipts, ScreenshotSamples.lastAdded, ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE)),
            readingNotice = readingNotice,
        ),
        actions = homeActions(),
        update = update,
        canInstall = canInstall,
        initialMenuOpen = menuOpen,
    )

    private fun cards(): List<Pair<String, @Composable () -> Unit>> = listOf(
        "card_available" to { Home(available) },
        "card_no_receipts" to { Home(available, receipts = emptyList()) },
        "card_beside_play_services" to {
            Home(available.copy(isCardAskedFor = true), readingNotice = ReadingState.PLAY_SERVICES_OUTDATED)
        },
        "card_closed" to { Home(available.copy(showsCard = false, isUnseen = true)) },
        "card_starting" to { Home(available.copy(status = UpdateStatus.Downloading(release))) },
        "card_downloading" to { Home(downloading) },
        "card_waiting" to { Home(waiting) },
        "card_ready" to { Home(ready) },
        "card_ready_checking" to { Home(ready.copy(isChecking = true)) },
        "card_ready_while_saving" to { Home(ready, canInstall = false) },
        "card_not_updated" to { Home(available.copy(status = UpdateStatus.NotUpdated(release))) },
        "card_failed_no_internet" to { Home(failed(UpdateFailure.NoInternet)) },
        "card_failed_later" to { Home(failed(UpdateFailure.Service)) },
        "card_failed_wrong_file" to { Home(failed(UpdateFailure.WrongFile)) },
        "card_no_space" to { Home(failed(UpdateFailure.NoSpace(40_000_000))) },
    )

    private fun menus(): List<Pair<String, @Composable () -> Unit>> = listOf(
        "menu_check" to { Home(UpdateState(), menuOpen = true) },
        "menu_update" to { Home(available.copy(showsCard = false), menuOpen = true) },
        "menu_downloading" to { Home(downloading, menuOpen = true) },
        "menu_waiting" to { Home(waiting, menuOpen = true) },
        "menu_ready" to { Home(ready, menuOpen = true) },
    )

    private fun dialogs(): List<Pair<String, @Composable () -> Unit>> = UpdateDialog.entries.map { dialog ->
        "dialog_${dialog.name.lowercase()}" to {
            Home(if (dialog == UpdateDialog.PERMISSION) available else UpdateState())
            UpdateDialogs(dialog, installedVersion = "0.4.0", onClose = {}, onOpenSettings = {})
        }
    }

    private fun screens(): List<Pair<String, @Composable () -> Unit>> {
        val states = listOf(
            "not_checked" to UpdateState(),
            "checking" to UpdateState(isChecking = true),
            "newest" to UpdateState(isNewest = true),
            "found" to available,
            "downloading" to downloading,
            "waiting" to waiting,
            "ready" to ready,
            "ready_checking" to ready.copy(isChecking = true),
            "not_updated" to available.copy(status = UpdateStatus.NotUpdated(release)),
            "failed" to failed(UpdateFailure.NoInternet),
            "failed_later" to failed(UpdateFailure.Service),
            "failed_wrong_file" to failed(UpdateFailure.WrongFile),
        )
        val copyFailed = DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO)
        return states.map { (name, update) ->
            "receipts_$name" to @Composable { DatabaseErrorScreen(updateActions(), update = update) }
        } + states.filter { it.first in setOf("found", "downloading", "ready", "ready_checking", "failed", "failed_later") }.map { (name, update) ->
            "close_and_reopen_$name" to @Composable { DatabaseErrorScreen(updateActions(), failure = copyFailed, update = update) }
        } + states.take(4).map { (name, update) ->
            "import_$name" to @Composable {
                BackupSurface(state = BackupSamples.errorNewer, onCancel = {}, onDone = {}, update = update)
            }
        }
    }

    @Test
    fun cards_light() = shoot("light", cards())

    @Test
    @Config(qualifiers = "+night")
    fun cards_dark() = shoot("dark", cards())

    @Test
    @Config(fontScale = 2f)
    fun cards_font200() = shoot("font200", cards())

    @Test
    @Config(qualifiers = "+night", fontScale = 2f)
    fun cards_font200_dark() = shoot("font200_dark", cards())

    @Test
    fun menus_light() = shoot("light", menus())

    @Test
    @Config(qualifiers = "+night")
    fun menus_dark() = shoot("dark", menus())

    @Test
    @Config(fontScale = 2f)
    fun menus_font200() = shoot("font200", menus())

    @Test
    @Config(qualifiers = "+night", fontScale = 2f)
    fun menus_font200_dark() = shoot("font200_dark", menus())

    @Test
    fun dialogs_light() = shoot("light", dialogs())

    @Test
    @Config(qualifiers = "+night")
    fun dialogs_dark() = shoot("dark", dialogs())

    @Test
    @Config(fontScale = 2f)
    fun dialogs_font200() = shoot("font200", dialogs())

    @Test
    @Config(qualifiers = "+night", fontScale = 2f)
    fun dialogs_font200_dark() = shoot("font200_dark", dialogs())

    @Test
    fun screens_light() = shoot("light", screens())

    @Test
    @Config(qualifiers = "+night")
    fun screens_dark() = shoot("dark", screens())

    @Test
    @Config(fontScale = 2f)
    fun screens_font200() = shoot("font200", screens())

    @Test
    @Config(qualifiers = "+night", fontScale = 2f)
    fun screens_font200_dark() = shoot("font200_dark", screens())
}
