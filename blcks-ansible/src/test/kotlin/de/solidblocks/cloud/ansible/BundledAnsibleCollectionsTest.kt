package de.solidblocks.cloud.ansible

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Files

class BundledAnsibleCollectionsTest {
    @Test
    fun `resolves a collections root containing the blcks cloud collection`() {
        val root = BundledAnsibleCollections.root

        Files.exists(root.resolve("ansible_collections/blcks/cloud/galaxy.yml")) shouldBe true
        Files.exists(root.resolve("ansible_collections/blcks/cloud/plugins/callback/http_notify.py")) shouldBe true
    }
}
