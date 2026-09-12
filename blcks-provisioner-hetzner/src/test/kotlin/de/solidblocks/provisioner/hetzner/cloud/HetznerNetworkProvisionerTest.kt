package de.solidblocks.provisioner.hetzner.cloud
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkProvisioner
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkRuntime
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnet
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetProvisioner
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
class HetznerNetworkProvisionerTest {
    @Test
    fun testFlow(context: SolidblocksTestContext) {
        val hetzner = context.hetzner(System.getenv("HCLOUD_TOKEN"))

        val name = UUID.randomUUID().toString()
        val resource = HetznerNetwork(name, "10.0.0.0/8", hetzner.defaultLabels)
        val networkProvisioner = HetznerNetworkProvisioner(System.getenv("HCLOUD_TOKEN"))
        val subnetProvisioner = HetznerSubnetProvisioner(System.getenv("HCLOUD_TOKEN"))

        val context = hetznerTestContext(networkProvisioner, subnetProvisioner)

        runBlocking {
            val subnet = HetznerSubnet("10.0.1.0/24", resource.asLookup())

            assertSoftly(subnetProvisioner.diff(subnet, context).diffData()) {
                it.status shouldBe ResourceDiffStatus.missing
            }

            // before create
            networkProvisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT)?.name shouldBe null
            assertSoftly(networkProvisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.missing
                it.changes.shouldBeEmpty()
            }

            // create
            networkProvisioner
                .apply(resource, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerNetworkRuntime>>()
                .data
                .name shouldBe name
            assertSoftly(networkProvisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT)!!) {
                it.deleteProtected shouldBe true
            }
            assertSoftly(networkProvisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            // create new label
            val resourceWithNewLabel =
                HetznerNetwork(name, "10.0.0.0/8", hetzner.defaultLabels + mapOf("foo" to "bar"))
            assertSoftly(networkProvisioner.diff(resourceWithNewLabel, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.has_changes
                it.changes shouldHaveSize 1
                it.changes[0].missing shouldBe true
                it.changes[0].name shouldBe "label 'foo'"
            }
            networkProvisioner
                .apply(resourceWithNewLabel, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerNetworkRuntime>>()
                .data
                .name shouldBe name
            assertSoftly(networkProvisioner.diff(resourceWithNewLabel, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            assertSoftly(networkProvisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.has_changes
                it.changes shouldHaveSize 1
                it.changes[0].changed shouldBe true
                it.changes[0].name shouldBe "label 'foo'"
            }
            networkProvisioner
                .apply(resource, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerNetworkRuntime>>()
                .data
                .name shouldBe name

            // update delete protection
            val resourceWithNewDeleteProtection =
                HetznerNetwork(name, "10.0.0.0/8", protected = false, labels = hetzner.defaultLabels)
            assertSoftly(
                networkProvisioner.diff(resourceWithNewDeleteProtection, TEST_PROVISIONER_CONTEXT).diffData(),
            ) {
                it.status shouldBe ResourceDiffStatus.has_changes
                it.changes shouldHaveSize 1
                it.changes[0].name shouldBe "delete protection"
                it.changes[0].expectedValue shouldBe "false"
                it.changes[0].actualValue shouldBe "true"
            }

            networkProvisioner
                .apply(resourceWithNewDeleteProtection, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<HetznerNetworkRuntime>>()
                .data
                .name shouldBe name
            assertSoftly(
                networkProvisioner.diff(resourceWithNewDeleteProtection, TEST_PROVISIONER_CONTEXT).diffData(),
            ) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            assertSoftly(subnetProvisioner.diff(subnet, context).diffData()) {
                it.status shouldBe ResourceDiffStatus.missing
            }

            subnetProvisioner.apply(subnet, context)

            assertSoftly(subnetProvisioner.diff(subnet, context).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
            }

            // The destroy of an environment takes the subnet before the network it belongs to. A
            // subnet no provisioner can destroy is reported as left behind in the activity log of
            // that environment, which the network delete would make untrue.
            subnetProvisioner.destroy(subnet.asLookup(), context) shouldBe true

            assertSoftly(subnetProvisioner.diff(subnet, context).diffData()) {
                it.status shouldBe ResourceDiffStatus.missing
            }

            // the network is not delete protected any more, thus the destroy of it goes through
            networkProvisioner.destroy(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe true

            // a subnet whose network is already gone reports as removed and not as a failure
            subnetProvisioner.destroy(subnet.asLookup(), context) shouldBe true
        }
    }
}
