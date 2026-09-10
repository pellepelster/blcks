package de.solidblocks.cloud.controller.utils

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The blcks theme of the swagger ui. The rendering itself is not checked here - what is checked is
 * that the theme reaches the page at all, and that its palette is still the one of blcks-theme,
 * which no compiler holds it to.
 */
class SwaggerUiThemeTest {
    /** The index page of the swagger-ui webjar, as of 5.21.0. */
    private val indexPage =
        """
        <!DOCTYPE html>
        <html lang="en">
          <head>
            <link rel="stylesheet" type="text/css" href="./swagger-ui.css" />
          </head>
          <body><div id="swagger-ui"></div></body>
        </html>
        """.trimIndent()

    @Test
    fun `the theme is added to the head, after the stylesheet of the webjar`() {
        val themed = SwaggerUiTheme.addTo(indexPage)

        themed shouldContain "--blcks-green: #30c070;"
        // after the webjar stylesheet its rules override, and inside the head they apply at all
        (themed.indexOf("<style>") > themed.indexOf("swagger-ui.css")) shouldBe true
        (themed.indexOf("<style>") < themed.indexOf("</head>")) shouldBe true
    }

    /** A `</style>` in the stylesheet would end the element early and spill css into the page. */
    @Test
    fun `the stylesheet cannot close the element it is put in`() {
        stylesheet() shouldNotContain "</style"
        SwaggerUiTheme.addTo(indexPage) shouldContain "</style>\n</head>"
    }

    @Test
    fun `a page without a head is served unchanged`() {
        val headless = "<html><body>no head</body></html>"

        SwaggerUiTheme.addTo(headless) shouldBe headless
    }

    /**
     * The stylesheet repeats the palette of blcks-theme as literals, because no sass runs for the
     * swagger ui. Every color it declares, written as a hex value or as the `rgba()` of a tint,
     * must therefore still be a token of `blcks-theme/scss/_tokens.scss`.
     */
    @Test
    fun `every color of the theme is a token of blcks-theme`() {
        val tokens = hexColors(tokensFile().readText())
        tokens.shouldNotBeEmpty()

        // the comments name the colors of swagger-ui that the theme overrides
        val theme = withoutComments(stylesheet())
        (hexColors(theme) - tokens) shouldBe emptySet()
        (rgbaColors(theme) - tokens) shouldBe emptySet()
    }

    /** Answers `blcks-theme/scss/_tokens.scss`, found upwards so the working directory is free. */
    private fun tokensFile() =
        generateSequence(File(".").absoluteFile) { it.parentFile }
            .map { File(it, "blcks-theme/scss/_tokens.scss") }
            .first { it.isFile }

    private fun stylesheet() =
        SwaggerUiThemeTest::class.java.classLoader
            .getResourceAsStream("swagger-ui/blcks-theme.css")!!
            .use { it.readBytes().decodeToString() }

    private fun withoutComments(css: String) = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(css, "")

    private fun hexColors(text: String) =
        Regex("#[0-9a-fA-F]{6}\\b")
            .findAll(text)
            .map { it.value.lowercase() }
            .toSet()

    private fun rgbaColors(text: String) =
        Regex("""rgba\((\d+), *(\d+), *(\d+),[^)]*\)""")
            .findAll(text)
            .map { match -> "#" + (1..3).joinToString("") { "%02x".format(match.groupValues[it].toInt()) } }
            .toSet()
}
