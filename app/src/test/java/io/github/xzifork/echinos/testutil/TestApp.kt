package io.github.xzifork.echinos.testutil

import io.github.xzifork.echinos.AppContainer
import io.github.xzifork.echinos.EchinosApp
import io.github.xzifork.echinos.data.update.ReleaseAnswer

/**
 * The app as every test runs it unless it names another (`robolectric.properties`): GitHub is never asked, so no test
 * depends on the network or on what is published. An app of its own passes [noGitHub] to its container, too.
 */
open class TestApp : EchinosApp() {
    override fun createContainer(): AppContainer = AppContainer(this, askGitHub = noGitHub)
}

val noGitHub: () -> ReleaseAnswer = { ReleaseAnswer.Unreachable }
