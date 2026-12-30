package io.github.xzifork.echinos.data.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The names release.yml gives the APKs are the ones the app looks for: an APK under another name would cut the installed
 * apps off from every update.
 */
class UpdateFileNamesTest {

    @Test
    fun releaseYml_namesTheApksOfBothBuilds() {
        val workflow = File("../.github/workflows/release.yml").readText().replace("\$VERSION", "0.5.0")
        val names = Regex("""Echinos-[A-Za-z0-9.-]+\.apk""").findAll(workflow).map { it.value }.toSet()
        fun namesOf(isNoGooglePlay: Boolean) = names.filter { GitHubReleases(isNoGooglePlay).versionOf(it) == "0.5.0" }
        assertEquals("$names", listOf("Echinos-0.5.0.apk"), namesOf(isNoGooglePlay = false))
        assertEquals("$names", listOf("Echinos-0.5.0-no-google-play.apk"), namesOf(isNoGooglePlay = true))
    }
}
