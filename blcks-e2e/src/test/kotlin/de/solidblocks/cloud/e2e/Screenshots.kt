package de.solidblocks.cloud.e2e

import com.microsoft.playwright.Page
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.listDirectoryEntries

class Screenshots(
    private val directory: Path,
) {
    private var step = 0

    init {
        Files.createDirectories(directory)
        directory.listDirectoryEntries().filter { it.extension == "png" }.forEach(Files::delete)
    }

    fun capture(
        page: Page,
        name: String,
    ) {
        step++
        val file = directory.resolve("%02d-%s.png".format(step, name))
        page.screenshot(Page.ScreenshotOptions().setPath(file).setFullPage(true))
    }

    companion object {
        fun forTest(test: String) = Screenshots(ROOT.resolve(test.lowercase().replace(NON_FILE_NAME, "-").trim('-')))

        private val ROOT: Path = Path.of("build", "screenshots")

        private val NON_FILE_NAME = Regex("[^a-z0-9]+")
    }
}
