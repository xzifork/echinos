package io.github.xzifork.echinos.data.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What the app reads from GitHub's answers, from a server on this machine that plays GitHub. */
@RunWith(AndroidJUnit4::class)
class GitHubReleasesTest {

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val sentHeaders = mutableMapOf<String, String>()

    @After
    fun stopServer() = server.stop(0)

    private fun ask(body: String, code: Int = 200, channel: UpdateChannel = UpdateChannel(isDebug = false, isNoGooglePlay = false)): ReleaseAnswer {
        server.createContext("/") { exchange ->
            exchange.requestHeaders.forEach { (name, values) -> sentHeaders[name] = values.joinToString() }
            exchange.sendResponseHeaders(code, body.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
        return GitHubReleases(channel, "http://127.0.0.1:${server.address.port}/").newest()
    }

    private fun asset(name: String, digest: String? = "sha256:$SHA", size: Long = 33_000_000) =
        """{"name":"$name","size":$size,"digest":${digest?.let { "\"$it\"" }},"browser_download_url":"https://github.com/x/$name"}"""

    private fun answer(vararg assets: String) = """{"tag_name":"v0.5.0","assets":[${assets.joinToString()}]}"""

    private fun published(version: String, name: String) =
        ReleaseAnswer.Published(AppRelease(version, "https://github.com/x/$name", 33_000_000, SHA))

    @Test
    fun theRealApp_getsItsApk_amongTheReleaseFiles() {
        val body = answer(asset("Echinos-0.5.0-no-google-play.apk"), asset("notes.txt"), asset("Echinos-0.5.0.apk"))
        assertEquals(published("0.5.0", "Echinos-0.5.0.apk"), ask(body))
        // Nothing but the app's name.
        assertEquals("Echinos", sentHeaders["User-agent"])
    }

    @Test
    fun theBuildWithoutGooglePlay_getsItsOwnApk() {
        val body = answer(asset("Echinos-0.5.0.apk"), asset("Echinos-0.5.0-no-google-play.apk"))
        val answer = ask(body, channel = UpdateChannel(isDebug = false, isNoGooglePlay = true))
        assertEquals(published("0.5.0", "Echinos-0.5.0-no-google-play.apk"), answer)
    }

    @Test
    fun theDebugApp_getsTheNewestCiBuild_ofTheTestRelease() {
        val body = answer(asset("Echinos-debug-run99-1a2b3c4.apk"), asset("Echinos-debug-run812-1a2b3c4.apk"), asset("Echinos-9.0.0.apk"))
        val answer = ask(body, channel = UpdateChannel(isDebug = true, isNoGooglePlay = false))
        assertEquals(published("run812", "Echinos-debug-run812-1a2b3c4.apk"), answer)
    }

    @Test
    fun aReleaseWithoutThisBuildsApk_isNone() =
        assertEquals(ReleaseAnswer.NothingPublished, ask(answer(asset("Echinos-0.5.0.zip"))))

    /** Without GitHub's SHA-256 the file could not be checked. */
    @Test
    fun anApkWithoutASha256_isNone() =
        assertEquals(ReleaseAnswer.NothingPublished, ask(answer(asset("Echinos-0.5.0.apk", digest = null))))

    @Test
    fun anApkWithAnotherDigest_isNone() =
        assertEquals(ReleaseAnswer.NothingPublished, ask(answer(asset("Echinos-0.5.0.apk", digest = "md5:abc"))))

    @Test
    fun brokenJson_isNoAnswer() = assertEquals(ReleaseAnswer.Refused, ask("<html>"))

    @Test
    fun tooManyRequests_isNoAnswer() = assertEquals(ReleaseAnswer.Refused, ask("{}", code = 403))

    @Test
    fun noRelease_isNone() = assertEquals(ReleaseAnswer.NothingPublished, ask("{}", code = 404))

    @Test
    fun aServerThatIsNotThere_isUnreachable() {
        val port = server.address.port
        server.stop(0)
        val channel = UpdateChannel(isDebug = false, isNoGooglePlay = false)
        assertEquals(ReleaseAnswer.Unreachable, GitHubReleases(channel, "http://127.0.0.1:$port/").newest())
    }

    @Test
    fun versions_areComparedAsNumbers() {
        assertTrue(isNewerVersion("0.10.0", "0.9.9"))
        assertTrue(isNewerVersion("1.0.0", "0.9.9"))
        assertTrue(isNewerVersion("run812", "run99-1a2b3c4"))
        assertFalse(isNewerVersion("0.5.0", "0.5.0"))
        assertFalse(isNewerVersion("0.4.9", "0.5.0"))
        assertFalse(isNewerVersion("run800", "run800-1a2b3c4"))
        // A local build.
        assertFalse(isNewerVersion("0.5.0", "dev"))
    }

    @Test
    fun aNumberTooLongForAVersion_isNoRelease() {
        val name = "Echinos-99999999999999999999.0.0.apk"
        assertNull((ask(answer(asset(name))) as? ReleaseAnswer.Published))
    }

    private companion object {
        val SHA = "ab".repeat(32)
    }
}
