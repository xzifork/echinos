package io.github.xzifork.echinos.testutil

import io.github.xzifork.echinos.AppContainer
import io.github.xzifork.echinos.EchinosApp

/**
 * The real app, except that backup documents (what Android's save and open screens would hand over) are files in a
 * temporary directory: [docs] maps `content://` URIs onto them. Use with `@Config(application = BackupTestApp::class)`.
 */
class BackupTestApp : EchinosApp() {
    val docs = TempDocuments()

    override fun createContainer(): AppContainer =
        AppContainer(this, archiveDocuments = docs.documents, askGitHub = noGitHub)
}
