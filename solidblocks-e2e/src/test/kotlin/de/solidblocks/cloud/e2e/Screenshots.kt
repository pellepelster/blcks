package de.solidblocks.cloud.e2e

import com.microsoft.playwright.Page
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.listDirectoryEntries

/**
 * Numbered full-page screenshots of a test's journey, written to
 * `build/screenshots/<test>/`. The keycloak pages are the ones this suite drives
 * blind through css selectors — theirs is a themed login (see
 * `solidblocks-keycloak-theme`) that no assertion describes, so the screenshots are
 * what makes a run reviewable and a failure diagnosable after the browser is gone.
 *
 * The counter runs per instance, so the file names carry the order the steps
 * happened in. A run replaces the previous one: the directory is emptied when it is
 * created, otherwise renamed or dropped steps would linger as stale images.
 */
class Screenshots(
    private val directory: Path,
) {
    private var step = 0

    init {
        Files.createDirectories(directory)
        directory.listDirectoryEntries().filter { it.extension == "png" }.forEach(Files::delete)
    }

    /** Captures the current page as `<nn>-<name>.png`. */
    fun capture(
        page: Page,
        name: String,
    ) {
        step++
        val file = directory.resolve("%02d-%s.png".format(step, name))
        page.screenshot(Page.ScreenshotOptions().setPath(file).setFullPage(true))
    }

    companion object {
        /**
         * Directory for [test], named after it: the backtick-enclosed test name is
         * turned into a file-name-safe slug.
         */
        fun forTest(test: String) = Screenshots(ROOT.resolve(test.lowercase().replace(NON_FILE_NAME, "-").trim('-')))

        /** Under `build`, so it is cleaned with it and never lands in the repository. */
        private val ROOT: Path = Path.of("build", "screenshots")

        private val NON_FILE_NAME = Regex("[^a-z0-9]+")
    }
}
