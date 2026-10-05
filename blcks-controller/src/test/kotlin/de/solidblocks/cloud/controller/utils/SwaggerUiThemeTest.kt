package de.solidblocks.cloud.controller.utils

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.io.File

class SwaggerUiThemeTest {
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
        (themed.indexOf("<style>") > themed.indexOf("swagger-ui.css")) shouldBe true
        (themed.indexOf("<style>") < themed.indexOf("</head>")) shouldBe true
    }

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

    @Test
    fun `every color of the theme is a token of blcks-theme`() {
        val tokens = hexColors(tokensFile().readText())
        tokens.shouldNotBeEmpty()

        val theme = withoutComments(stylesheet())
        (hexColors(theme) - tokens) shouldBe emptySet()
        (rgbaColors(theme) - tokens) shouldBe emptySet()
    }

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
