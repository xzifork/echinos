package io.github.xzifork.echinos.data.update

import android.net.Uri

/** How far the update is; [release] is the newer version, or null while none is known. */
sealed interface UpdateStatus {
    val release: AppRelease?

    data object None : UpdateStatus {
        override val release = null
    }

    data class Available(override val release: AppRelease) : UpdateStatus

    /** [bytes] is null until the first bytes arrive, and all of them while the finished file is checked. */
    data class Downloading(
        override val release: AppRelease,
        val bytes: Long? = null,
        val isWaitingForInternet: Boolean = false,
    ) : UpdateStatus

    data class Failed(override val release: AppRelease, val reason: UpdateFailure) : UpdateStatus

    /** The file is complete and is the one GitHub names. */
    data class Ready(override val release: AppRelease) : UpdateStatus

    /** The user came back from Android's installer, and the app is still the old version. */
    data class NotUpdated(override val release: AppRelease) : UpdateStatus
}

sealed interface UpdateFailure {
    data object NoInternet : UpdateFailure

    /** GitHub or Android's download service. */
    data object Service : UpdateFailure

    /** The file is not the one GitHub names. */
    data object WrongFile : UpdateFailure
    data class NoSpace(val bytesToFree: Long) : UpdateFailure
}

enum class UpdateDialog {
    CHECKING,
    NEWEST,
    CHECK_NO_INTERNET,
    CHECK_FAILED,

    /** Android's switch that lets the app install updates is off. */
    PERMISSION,
}

/** What the screens show of updates. */
data class UpdateState(
    val status: UpdateStatus = UpdateStatus.None,
    /** The card belongs above the list: since the app was opened, or since the user asked. */
    val showsCard: Boolean = false,
    /** The user asked, so "Update available" shows beside the Google Play services card, too. */
    val isCardAskedFor: Boolean = false,
    /** The menu was not opened since this version is known. */
    val isUnseen: Boolean = false,
    /** GitHub is being asked and a button waits for the answer. */
    val isChecking: Boolean = false,
    /** The last check found nothing newer. */
    val isNewest: Boolean = false,
    val dialog: UpdateDialog? = null,
    /** The file Android's installer is to open now. */
    val fileToInstall: Uri? = null,
    /** The app's own version, "0.4.0". */
    val installedVersion: String = "",
)
