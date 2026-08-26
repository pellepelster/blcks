package de.solidblocks.cloud.controller

import de.solidblocks.cloud.controller.testsupport.LocalProfile
import de.solidblocks.victorialogs.LogsTokenMinter
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The local stack carries the two halves of one key in two files: the controller's local profile
 * signs a machine's write token with the private half, and the vmauth in front of the local log
 * store verifies it with the public half. Halves that drift apart cost every locally deployed
 * service its logs without saying so - the shipper's rejected writes are its own business, and
 * the deployment log view has nothing to show but an empty page.
 */
class LocalLogsSigningKeyTest {
    @Test
    fun `the local stack's vmauth verifies with the public half of the local profile's key`() {
        val minter = LogsTokenMinter(LocalProfile["victorialogs.signing-key"])

        // both are pem, one of them indented into a yaml block; the lines are what has to match
        flattened(File(AUTH_CONFIG).readText()) shouldContain flattened(minter.publicKeyPem)
    }

    private fun flattened(pem: String) = pem.trim().lines().joinToString("\n") { it.trim() }

    companion object {
        /** Relative to this module's directory, which is where a test runs. */
        private const val AUTH_CONFIG = "../environments/local/victorialogs/auth.yml"
    }
}
