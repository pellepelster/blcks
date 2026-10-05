package de.solidblocks.cloud.backend.info

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ControllerVersionTest {
    @Test
    fun `an unstamped build reports the development version`() {
        ControllerVersion.fromManifest().version shouldBe ControllerVersion.DEV
    }
}
