package io.github.xzifork.echinos.data.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The names the workflows give the APKs are the ones the app looks for: an APK under another name would cut the installed
 * apps off from every update.
 */
class UpdateFileNamesTest {

    /** The APK names in a workflow, with its [placeholders] filled in. */
    private fun apkNames(workflow: String, vararg placeholders: Pair<String, String>): List<String> {
        var text = File("../.github/workflows/$workflow").readText()
        placeholders.forEach { (placeholder, value) -> text = text.replace(placeholder, value) }
        return Regex("""Echinos-[A-Za-z0-9.-]+\.apk""").findAll(text).map { it.value }.toSet().toList()
    }

    @Test
    fun releaseYml_namesTheApksOfBothBuilds() {
        val names = apkNames("release.yml", "\$VERSION" to "0.5.0")
        val standard = names.filter { UpdateChannel(isDebug = false, isNoGooglePlay = false).versionOf(it) == "0.5.0" }
        val noGooglePlay = names.filter { UpdateChannel(isDebug = false, isNoGooglePlay = true).versionOf(it) == "0.5.0" }
        assertEquals("$names", listOf("Echinos-0.5.0.apk"), standard)
        assertEquals("$names", listOf("Echinos-0.5.0-no-google-play.apk"), noGooglePlay)
    }

    @Test
    fun androidCiYml_namesTheDebugApk() {
        val names = apkNames("android-ci.yml", "\${{ github.run_number }}" to "812", "\${{ steps.sha.outputs.short }}" to "1a2b3c4")
        assertTrue("$names", names.any { UpdateChannel(isDebug = true, isNoGooglePlay = false).versionOf(it) == "run812" })
    }

    @Test
    fun eachAppLooksAtItsOwnRelease() {
        val real = UpdateChannel(isDebug = false, isNoGooglePlay = false)
        val debug = UpdateChannel(isDebug = true, isNoGooglePlay = false)
        assertEquals("https://api.github.com/repos/xzifork/echinos/releases/latest", real.address)
        assertEquals("https://api.github.com/repos/xzifork/echinos/releases/tags/update-test", debug.address)
        assertNull(real.versionOf("Echinos-debug-run812-1a2b3c4.apk"))
        assertNull(debug.versionOf("Echinos-0.5.0.apk"))
    }
}
