package io.github.xzifork.echinos.testutil

import io.github.xzifork.echinos.AppContainer
import io.github.xzifork.echinos.EchinosApp
import io.github.xzifork.echinos.data.GallerySaver

/**
 * The real app, except that Save to gallery writes to [FakeMediaStore] (install it in the test, before saving) and the
 * free space is unknown. Use with `@Config(application = GalleryTestApp::class)`.
 */
class GalleryTestApp : EchinosApp() {
    override fun createContainer(): AppContainer = AppContainer(
        this,
        gallerySaver = GallerySaver(contentResolver, { FakeMediaStore.COLLECTION }, { null }, GallerySaver.relativePathFor(this)),
        askGitHub = noGitHub,
    )
}
