package de.solidblocks.cloud.backend.info

import de.solidblocks.base.SolidblocksBaseConfiguration
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class InfoControllerTest {
    @Test
    fun `the info answers with the configured root domain`() {
        val controller = InfoController(SolidblocksBaseConfiguration(rootDomain = "example.com"))

        controller.getInfo().rootDomain shouldBe "example.com"
    }
}
