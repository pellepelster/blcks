package de.solidblocks.provisioner.hetzner.utils

import io.kotest.assertions.assertSoftly
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class HetznerLabelsTest {
    @Test
    fun `addHashedLabel stores the value's hash and matches it back`() {
        val labels = HetznerLabels()

        labels.addHashedLabel("hash-test", "hallo welt")
        labels.labels()["hash-test"] shouldBe "028fb9cd289c106642177d7bd4b6c5e107265b90f17f6b52a1cb0d7584264455"

        assertSoftly(labels.hashLabelMatches("hash-test", "hallo welt")) { it.matches shouldBe true }
        assertSoftly(labels.hashLabelMatches("hash-test", "hallo welt1")) { it.matches shouldBe false }
    }

    @Test
    fun `raw labels round trip through a new instance`() {
        val labels = HetznerLabels()

        labels.addHashedLabel("hash-test", "hallo welt")
        labels.addHashedLabel("long-test", "A".repeat(124))

        val imported = HetznerLabels(labels.rawLabels())

        imported.labels()["hash-test"] shouldBe "028fb9cd289c106642177d7bd4b6c5e107265b90f17f6b52a1cb0d7584264455"
        imported.hashLabelMatches("long-test", "A".repeat(124)).matches shouldBe true
    }

    @Test
    fun `an overlong value is chunked across indexed keys and reassembled on read`() {
        val labels = HetznerLabels()
        labels.addLabel("label1", "A".repeat(124))

        labels.labels() shouldHaveSize 1
        labels.labels()["label1"] shouldBe "A".repeat(124)

        labels.rawLabels()["label1_0"] shouldBe "A".repeat(62)
        labels.rawLabels()["label1_1"] shouldBe "A".repeat(62)
    }

    @Test
    fun `a value beyond twice the chunk size is rejected`() {
        val labels = HetznerLabels()

        assertThrows<RuntimeException> { labels.addLabel("label1", "A".repeat(125)) }
    }

    @Test
    fun `a key containing the chunk delimiter is rejected`() {
        val labels = HetznerLabels()

        assertThrows<RuntimeException> { labels.addLabel("label_1", "value1") }
    }
}
