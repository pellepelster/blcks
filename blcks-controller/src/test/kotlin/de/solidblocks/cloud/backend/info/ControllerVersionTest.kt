package de.solidblocks.cloud.backend.info

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ControllerVersionTest {
    /**
     * A test runs against the compiled classes rather than against a jar, so there is no manifest to
     * read - which is the case the fallback exists for.
     */
    @Test
    fun `an unstamped build reports the development version`() {
        ControllerVersion.fromManifest().version shouldBe ControllerVersion.DEV
    }
}
