package de.solidblocks.cloud.backend.info

import de.solidblocks.base.SolidblocksBaseConfiguration
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class InfoControllerTest {
    @Test
    fun `the info answers with the configured root domain`() {
        val controller = InfoController(SolidblocksBaseConfiguration(rootDomain = "example.com"), ControllerVersion("abc1234"))

        controller.getInfo().rootDomain shouldBe "example.com"
    }

    @Test
    fun `the info answers with the revision the controller was built from`() {
        val controller = InfoController(SolidblocksBaseConfiguration(rootDomain = "example.com"), ControllerVersion("abc1234"))

        controller.getInfo().version shouldBe "abc1234"
    }
}
