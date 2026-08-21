package de.solidblocks.provisioner.hetzner.cloud
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkProvisioner
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkRuntime
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnet
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetProvisioner
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetRuntime
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServerProvisioner
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKey
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKeyProvisioner
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKeyRuntime
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeProvisioner
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolumeRuntime
import de.solidblocks.provisioner.hetzner.utils.ByteSize
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeTypeOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.*

@ExtendWith(SolidblocksTest::class)
@Tag("integration")
class HetznerServerProvisionerTest {
    @Test
    fun testFlow(context: SolidblocksTestContext) {
        val hetzner = context.hetzner(System.getenv("HCLOUD_TOKEN"))

        runBlocking {
            val name = UUID.randomUUID().toString()

            val sshKeyProvisioner = HetznerSSHKeyProvisioner(System.getenv("HCLOUD_TOKEN"))
            val volumeProvisioner = HetznerVolumeProvisioner(System.getenv("HCLOUD_TOKEN"))
            val networkProvisioner = HetznerNetworkProvisioner(System.getenv("HCLOUD_TOKEN"))
            val subnetProvisioner = HetznerSubnetProvisioner(System.getenv("HCLOUD_TOKEN"))
            val serverProvisioner = HetznerServerProvisioner(System.getenv("HCLOUD_TOKEN"))

            val testContext =
                hetznerTestContext(
                    sshKeyProvisioner,
                    volumeProvisioner,
                    networkProvisioner,
                    subnetProvisioner,
                    serverProvisioner,
                )

            val sshKey1 =
                HetznerSSHKey(
                    "test-key1",
                    "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIE+u0dEVRZDzzp4E1teCqF49r8ig3YEk8eaPqNWfDcPb pelle@fry",
                    hetzner.defaultLabels,
                )
            val sshKey2 =
                HetznerSSHKey(
                    "test-key2",
                    "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIE+u0dEVRZDzzp4E1teCqF49r8ig3YEk8eaPqNWfDcPa pelle@fry",
                    hetzner.defaultLabels,
                )
            val volume =
                HetznerVolume(
                    name,
                    HetznerLocation.nbg1,
                    ByteSize.fromGigabytes(16),
                    protected = false,
                    labels = hetzner.defaultLabels,
                )

            val network = HetznerNetwork(name, "10.0.0.0/8")
            val subnet = HetznerSubnet("10.0.1.0/24", network.asLookup())

            sshKeyProvisioner.apply(sshKey1, testContext).shouldBeTypeOf<Success<HetznerSSHKeyRuntime>>()
            sshKeyProvisioner.apply(sshKey2, testContext).shouldBeTypeOf<Success<HetznerSSHKeyRuntime>>()
            volumeProvisioner.apply(volume, testContext).shouldBeTypeOf<Success<HetznerVolumeRuntime>>()
            networkProvisioner.apply(network, testContext).shouldBeTypeOf<Success<HetznerNetworkRuntime>>()
            subnetProvisioner.apply(subnet, testContext).shouldBeTypeOf<Success<HetznerSubnetRuntime>>()

            val server =
                HetznerServer(
                    name,
                    HetznerLocation.nbg1,
                    HetznerServerType.cx23,
                    sshKeys = setOf(sshKey1.asLookup()),
                    volumes = setOf(volume.asLookup()),
                    userData = "#cloud-config\n",
                    labels = hetzner.defaultLabels,
                )

            runBlocking {
                serverProvisioner.lookup(server.asLookup(), testContext) shouldBe null
                assertSoftly(serverProvisioner.diff(server, testContext).diffData()) {
                    it.status shouldBe ResourceDiffStatus.missing
                }

                serverProvisioner.apply(
                    server,
                    testContext,
                ) shouldNotBe null

                assertSoftly(serverProvisioner.diff(server, testContext).diffData()) {
                    it.status shouldBe ResourceDiffStatus.up_to_date
                }

                assertSoftly(
                    serverProvisioner
                        .diff(
                            HetznerServer(
                                name,
                                HetznerLocation.nbg1,
                                HetznerServerType.cx23,
                                sshKeys = setOf(sshKey1.asLookup()),
                                volumes = setOf(volume.asLookup()),
                                userData = "#cloud-config\n",
                                image = "debian-99",
                                labels = hetzner.defaultLabels,
                            ),
                            testContext,
                        ).diffData(),
                ) {
                    it.status shouldBe ResourceDiffStatus.has_changes
                    it.needsRecreate() shouldBe true
                    it.changes shouldHaveSize 1
                    it.changes[0].name shouldBe "image"
                    it.changes[0].expectedValue shouldBe "debian-99"
                    it.changes[0].actualValue shouldBe "debian-12"
                }

                assertSoftly(
                    serverProvisioner
                        .diff(
                            HetznerServer(
                                name,
                                HetznerLocation.nbg1,
                                HetznerServerType.cx23,
                                sshKeys = setOf(sshKey1.asLookup(), sshKey2.asLookup()),
                                volumes = setOf(volume.asLookup()),
                                userData = "#cloud-config\n",
                                labels = hetzner.defaultLabels,
                            ),
                            testContext,
                        ).diffData(),
                ) {
                    it.status shouldBe ResourceDiffStatus.has_changes
                    it.needsRecreate() shouldBe true
                    it.changes shouldHaveSize 1
                    it.changes[0].name shouldBe "ssh keys"
                    it.changes[0].expectedValue shouldBe
                        "c5383689b3a31bbd0fafbe5c62865ae53a9da27adb1f96b1d94e358f83c9bab6"
                    it.changes[0].actualValue shouldBe
                        "b500b5a03c1ddbd8b64d477d406ab9a11f985ad382d14fefa45541094599fcb9"
                }

                assertSoftly(serverProvisioner.lookup(server.asLookup(), testContext)) {
                    it!!.name shouldBe name
                }

                val serverWithPrivateNetwork =
                    HetznerServer(
                        name,
                        HetznerLocation.nbg1,
                        HetznerServerType.cx23,
                        sshKeys = setOf(sshKey1.asLookup()),
                        volumes = setOf(volume.asLookup()),
                        userData = "#cloud-config\n",
                        labels = hetzner.defaultLabels,
                        subnet = subnet.asLookup(),
                        privateIp = "10.0.1.1",
                    )

                assertSoftly(
                    serverProvisioner.diff(serverWithPrivateNetwork, testContext).diffData(),
                ) {
                    it.status shouldBe ResourceDiffStatus.has_changes
                    it.changes shouldHaveSize 1
                    it.changes[0].name shouldBe "private ip address"
                    it.changes[0].expectedValue shouldBe "10.0.1.1"
                    it.changes[0].actualValue shouldBe null
                }

                serverProvisioner.apply(
                    serverWithPrivateNetwork,
                    testContext,
                ) shouldNotBe null

                assertSoftly(
                    serverProvisioner.lookup(
                        serverWithPrivateNetwork.asLookup(),
                        testContext,
                    )!!,
                ) {
                    it.privateIpv4 shouldBe "10.0.1.1"
                }

                serverProvisioner.destroy(server.asLookup(), testContext)
            }
        }
    }
}
