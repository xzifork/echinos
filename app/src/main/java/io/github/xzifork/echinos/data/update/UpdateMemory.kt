package io.github.xzifork.echinos.data.update

import android.content.Context
import androidx.core.content.edit

/** What the app keeps about updates between its starts, in app-private SharedPreferences. */
class UpdateMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("echinos_updates", Context.MODE_PRIVATE)

    /** When GitHub last answered, in milliseconds. */
    var checkedAt: Long
        get() = prefs.getLong("checked_at", 0)
        set(value) = prefs.edit { putLong("checked_at", value) }

    /** The newer version found last. */
    var release: AppRelease?
        get() = AppRelease(
            version = prefs.getString("version", null) ?: return null,
            url = prefs.getString("url", null) ?: return null,
            bytes = prefs.getLong("bytes", 0),
            sha256 = prefs.getString("sha256", null) ?: return null,
        )
        set(value) = prefs.edit {
            putString("version", value?.version)
            putString("url", value?.url)
            putLong("bytes", value?.bytes ?: 0)
            putString("sha256", value?.sha256)
        }

    /** The download service's id of [release]'s download. A new one is not checked yet. */
    var downloadId: Long?
        get() = prefs.getLong("download_id", -1).takeIf { it >= 0 }
        set(value) = prefs.edit {
            putLong("download_id", value ?: -1)
            putBoolean("is_file_checked", false)
        }

    /** The downloaded file has the SHA-256 GitHub states. */
    var isFileChecked: Boolean
        get() = prefs.getBoolean("is_file_checked", false)
        set(value) = prefs.edit { putBoolean("is_file_checked", value) }

    /** The version whose "Update available" was closed with ×. */
    var closedVersion: String?
        get() = prefs.getString("closed_version", null)
        set(value) = prefs.edit { putString("closed_version", value) }

    /** The version that was known when the ⋮ menu was last opened. */
    var menuSeenVersion: String?
        get() = prefs.getString("menu_seen_version", null)
        set(value) = prefs.edit { putString("menu_seen_version", value) }

    /**
     * What goes on once the user comes back from Android's settings with the switch on. Kept here, because Android 11
     * closes the app when the switch is turned on.
     */
    var afterSettings: AfterSettings?
        get() = prefs.getString("after_settings", null).let { name -> AfterSettings.entries.firstOrNull { it.storedName == name } }
        set(value) = prefs.edit { putString("after_settings", value?.storedName) }
}

enum class AfterSettings(val storedName: String) { DOWNLOAD("download"), INSTALL("install") }
