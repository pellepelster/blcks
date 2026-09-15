package de.solidblocks.provisioner.hetzner.cloud
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeProvisioner
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeRuntime
import de.solidblocks.provisioner.hetzner.utils.ByteSize
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeTypeOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.*

@ExtendWith(SolidblocksTest::class)
@Tag("integration")
class HetznerVolumeProvisionerTest {
    @Test
    fun testFlow(context: SolidblocksTestContext) {
        val hetzner = context.hetzner(System.getenv("HCLOUD_TOKEN"))

        val name = UUID.randomUUID().toString()
        val resource =
            HetznerVolume(name, HetznerLocation.nbg1, ByteSize.fromGigabytes(16), hetzner.defaultLabels)
        val provisioner = HetznerVolumeProvisioner(System.getenv("HCLOUD_TOKEN"))

        runBlocking {
            provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT)?.name shouldBe null
            assertSoftly(provisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.missing
                it.changes.shouldBeEmpty()
            }

            provisioner
                .apply(resource, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerVolumeRuntime>>()
                .data
                .name shouldBe name
            assertSoftly(provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT)!!) {
                it.deleteProtected shouldBe true
            }
            assertSoftly(provisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            val resourceWithNewLabel =
                HetznerVolume(
                    name,
                    HetznerLocation.nbg1,
                    ByteSize.fromGigabytes(16),
                    hetzner.defaultLabels + mapOf("foo" to "bar"),
                )
            assertSoftly(provisioner.diff(resourceWithNewLabel, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.has_changes
                it.changes shouldHaveSize 1
                it.changes[0].missing shouldBe true
                it.changes[0].name shouldBe "label 'foo'"
            }
            provisioner
                .apply(resourceWithNewLabel, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerVolumeRuntime>>()
                .data
                .name shouldBe name
            assertSoftly(provisioner.diff(resourceWithNewLabel, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            val resourceWithNewDeleteProtection =
                HetznerVolume(
                    name,
                    HetznerLocation.nbg1,
                    ByteSize.fromGigabytes(16),
                    hetzner.defaultLabels + mapOf("foo" to "bar"),
                    false,
                )
            assertSoftly(provisioner.diff(resourceWithNewDeleteProtection, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.has_changes
                it.changes shouldHaveSize 1
                it.changes[0].name shouldBe "delete protection"
                it.changes[0].expectedValue shouldBe "false"
                it.changes[0].actualValue shouldBe "true"
            }
            provisioner
                .apply(resourceWithNewDeleteProtection, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerVolumeRuntime>>()
                .data
                .name shouldBe name
            assertSoftly(provisioner.diff(resourceWithNewDeleteProtection, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            val resourceWithUpdatedLabel =
                HetznerVolume(
                    name,
                    HetznerLocation.nbg1,
                    ByteSize.fromGigabytes(16),
                    hetzner.defaultLabels + mapOf("foo" to "bar2"),
                    false,
                )
            assertSoftly(provisioner.diff(resourceWithUpdatedLabel, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.has_changes
                it.changes shouldHaveSize 1
                it.changes[0].name shouldBe "label 'foo'"
                it.changes[0].expectedValue shouldBe "bar2"
                it.changes[0].actualValue shouldBe "bar"
            }
            provisioner
                .apply(resourceWithUpdatedLabel, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerVolumeRuntime>>()
                .data
                .name shouldBe name
            assertSoftly(provisioner.diff(resourceWithUpdatedLabel, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            provisioner.destroy(resourceWithUpdatedLabel.asLookup(), TEST_PROVISIONER_CONTEXT)
            provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe null
        }
    }

    /**
     * The flow above destroys a volume it had already taken the protection off, which is not how a
     * machine volume ends: that one is made protected and is never applied unprotected, so the
     * destroy is what has to lift the protection. Hetzner answers `PROTECTED` otherwise, and the
     * destroy of the server then never completes.
     */
    @Test
    fun destroysAProtectedVolume(context: SolidblocksTestContext) {
        val hetzner = context.hetzner(System.getenv("HCLOUD_TOKEN"))

        val name = UUID.randomUUID().toString()
        // protected, like the volume every machine carries
        val resource = HetznerVolume(name, HetznerLocation.nbg1, ByteSize.fromGigabytes(16), hetzner.defaultLabels)
        val provisioner = HetznerVolumeProvisioner(System.getenv("HCLOUD_TOKEN"))

        runBlocking {
            provisioner
                .apply(resource, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerVolumeRuntime>>()
            provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT)!!.deleteProtected shouldBe true

            provisioner.destroy(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe true

            provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe null
        }
    }
}
