package de.solidblocks.cloud.controller

import de.solidblocks.cloud.controller.testsupport.LocalProfile
import de.solidblocks.victorialogs.LogsTokenMinter
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.io.File

class LocalLogsSigningKeyTest {
    @Test
    fun `the local stack's vmauth verifies with the public half of the local profile's key`() {
        val minter = LogsTokenMinter(LocalProfile["victorialogs.signing-key"])

        flattened(File(AUTH_CONFIG).readText()) shouldContain flattened(minter.publicKeyPem)
    }

    private fun flattened(pem: String) = pem.trim().lines().joinToString("\n") { it.trim() }

    companion object {
        private const val AUTH_CONFIG = "../environments/local/victorialogs/auth.yml"
    }
}
