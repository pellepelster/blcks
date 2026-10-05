package de.solidblocks.cloud.controller.providers

import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.cloud.controller.providers.hetzner.HetznerNetworkResourcesFactory
import de.solidblocks.cloud.controller.providers.hetzner.HetznerServerResourcesFactory
import de.solidblocks.cloud.controller.providers.libvirt.LibvirtServerResourcesFactory
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.network.PrivateNetwork
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.hetzner.cloud.resources.FirewallRuleDirection
import de.solidblocks.hetzner.cloud.resources.FirewallRuleProtocol
import de.solidblocks.provisioner.hetzner.cloud.dnsrecord.HetznerDnsRecord
import de.solidblocks.provisioner.hetzner.cloud.firewall.HetznerFirewall
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKey
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import de.solidblocks.provisioner.libvirt.LibvirtVm
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.inspectors.forAll
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

private const val HOST_PRIVATE_KEY = "-----BEGIN OPENSSH PRIVATE KEY-----\nhost\n-----END OPENSSH PRIVATE KEY-----"

private const val HOST_PUBLIC_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHostKey machine"

class ServerResourcesFactoryTest {
    private val serverId = ServerId(newId())

    private fun serverType(
        name: String,
        providerType: String,
    ) = ServerTypeEntity(
        ServerTypeId(newId()),
        ServerTypeName(name),
        ProviderEntity(ProviderId(newId()), ProviderName(providerType), providerType),
        cpus = 2,
        memory = 4096,
        diskSize = 40,
        diskType = DiskType.SSD,
    )

    private fun request(
        name: String,
        typeName: String,
        providerType: String,
        labels: Map<String, String> = LABELS,
        privateNetwork: PrivateNetworkPlacement? = null,
    ) = ServerRequest(
        name,
        labels,
        serverId,
        serverType(typeName, providerType),
        sshPublicKey = "ssh-ed25519 AAAA public",
        sshPublicKeyLookup = SecretLookup(SecretType.ServerSshPublicKey, serverId),
        sshPrivateKey = SecretLookup(SecretType.ServerSshPrivateKey, serverId),
        sshHostPrivateKey = HOST_PRIVATE_KEY,
        sshHostPublicKey = HOST_PUBLIC_KEY,
        sshHostPrivateKeyLookup = SecretLookup(SecretType.ServerSshHostPrivateKey, serverId),
        sshHostPublicKeyLookup = SecretLookup(SecretType.ServerSshHostPublicKey, serverId),
        privateNetwork = privateNetwork,
    )

    @Test
    fun `hetzner builds the server and the key it has to exist before`() {
        val resources = HetznerServerResourcesFactory(mock()).create(request("machine", "CX23", "hetzner-cloud"))

        val key = resources.resources.filterIsInstance<HetznerSSHKey>().single()
        key.name shouldBe "machine"
        key.publicKey shouldBe "ssh-ed25519 AAAA public"

        val server = resources.resources.filterIsInstance<HetznerServer>().single()
        server.name shouldBe "machine"
        server.userData shouldStartWith "#cloud-config\n"
        server.userData shouldContain "  ed25519_public: $HOST_PUBLIC_KEY"
        server.userData shouldContain "  ed25519_private: |\n    -----BEGIN OPENSSH PRIVATE KEY-----"
        server.dependsOn shouldContain key
        server.sshKeys.single().name shouldBe "machine"
        server.type shouldBe HetznerServerType.cx23

        resources.server.isLookupFor(server) shouldBe true
    }

    @Test
    fun `libvirt builds one domain sized from the server type`() {
        val resources = LibvirtServerResourcesFactory(mock()).create(request("machine", "small", "libvirt"))

        val vm = resources.resources.filterIsInstance<LibvirtVm>().single()
        vm.name shouldBe "machine"
        vm.cpu shouldBe 2
        vm.memory shouldBe 4
        vm.disk shouldBe 40
        vm.sshPublicKey.type shouldBe SecretType.ServerSshPublicKey
        vm.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
        vm.sshHostPublicKey.type shouldBe SecretType.ServerSshHostPublicKey
        vm.sshHostPrivateKey.type shouldBe SecretType.ServerSshHostPrivateKey

        resources.server.isLookupFor(vm) shouldBe true
    }

    @Test
    fun `hetzner resolves a machine through a server lookup by name`() {
        val resources = HetznerServerResourcesFactory(mock()).create(request("machine", "CX23", "hetzner-cloud"))

        val lookup = HetznerServerResourcesFactory(mock()).lookup("machine")

        lookup.isLookupFor(resources.resources.filterIsInstance<HetznerServer>().single()) shouldBe true
    }

    @Test
    fun `libvirt resolves a machine through a domain lookup by name`() {
        val resources = LibvirtServerResourcesFactory(mock()).create(request("machine", "small", "libvirt"))

        val lookup = LibvirtServerResourcesFactory(mock()).lookup("machine")

        lookup.isLookupFor(resources.resources.filterIsInstance<LibvirtVm>().single()) shouldBe true
    }

    @Test
    fun `hetzner puts the machine on the subnet of its environment`() {
        val subnet = HetznerNetworkResourcesFactory().subnetLookup("tenant-default")
        val request = request("machine", "CX23", "hetzner-cloud", privateNetwork = PrivateNetworkPlacement(subnet, "10.0.1.7"))

        val server =
            HetznerServerResourcesFactory(mock())
                .create(request)
                .resources
                .filterIsInstance<HetznerServer>()
                .single()

        server.privateIp shouldBe "10.0.1.7"
        server.subnet.shouldNotBeNull().name shouldBe PrivateNetwork.SUBNET
        server.subnet
            .shouldNotBeNull()
            .network.name shouldBe "tenant-default"
        server.dependsOn shouldContain subnet
    }

    @Test
    fun `hetzner builds a machine with no private address when it is given none`() {
        val server =
            HetznerServerResourcesFactory(mock())
                .create(request("machine", "CX23", "hetzner-cloud"))
                .resources
                .filterIsInstance<HetznerServer>()
                .single()

        server.privateIp.shouldBeNull()
        server.subnet.shouldBeNull()
    }

    @Test
    fun `libvirt ignores a private network`() {
        val subnet = HetznerNetworkResourcesFactory().subnetLookup("tenant-default")
        val request = request("machine", "small", "libvirt", privateNetwork = PrivateNetworkPlacement(subnet, "10.0.1.7"))

        val vm =
            LibvirtServerResourcesFactory(mock())
                .create(request)
                .resources
                .filterIsInstance<LibvirtVm>()
                .single()

        vm.name shouldBe "machine"
    }

    @Test
    fun `hetzner publishes a name for a machine in its own zone`() {
        val factory = HetznerServerResourcesFactory(mock())
        val record =
            factory
                .dnsRecordResources("blcks.de", "app.default.acme", "machine", LABELS)
                .filterIsInstance<HetznerDnsRecord>()
                .single()

        record.name shouldBe "app.default.acme"
        record.zone.name shouldBe "blcks.de"

        val machine = record.servers.single()
        machine.isLookupFor(
            factory
                .create(request("machine", "CX23", "hetzner-cloud"))
                .resources
                .filterIsInstance<HetznerServer>()
                .single(),
        ) shouldBe true
    }

    @Test
    fun `libvirt publishes no name for a machine that has no public address`() {
        LibvirtServerResourcesFactory(mock()).dnsRecordResources("blcks.de", "app.default.acme", "machine", LABELS).shouldBeEmpty()
    }

    @Test
    fun `hetzner lets the given ports in from anywhere on the machines the selector picks`() {
        val firewall =
            HetznerServerResourcesFactory(mock())
                .firewallResources("service", setOf(443, 80), mapOf("selector" to "value"), LABELS)
                .filterIsInstance<HetznerFirewall>()
                .single()

        firewall.name shouldBe "service"
        firewall.rules.map { it.port } shouldContainExactly listOf("80", "443")
        firewall.rules.forAll {
            it.direction shouldBe FirewallRuleDirection.IN
            it.protocol shouldBe FirewallRuleProtocol.TCP
            it.sourceIps shouldContainExactly listOf("0.0.0.0/0", "::/0")
        }
        firewall.appliedToLabels shouldBe mapOf("selector" to "value")
        firewall.labels shouldBe LABELS
    }

    @Test
    fun `libvirt has no firewall in front of a machine`() {
        LibvirtServerResourcesFactory(mock()).firewallResources("service", setOf(80), emptyMap(), LABELS).shouldBeEmpty()
    }

    @Test
    fun `a server type naming no hetzner size is refused rather than provisioned`() {
        shouldThrow<IllegalArgumentException> {
            HetznerServerResourcesFactory(mock()).create(request("machine", "not-a-size", "hetzner-cloud"))
        }
    }

    @Test
    fun `hetzner labels the machine and everything made beside it`() {
        val resources = HetznerServerResourcesFactory(mock()).create(request("machine", "CX23", "hetzner-cloud"))

        resources.resources
            .filterIsInstance<HetznerServer>()
            .single()
            .labels shouldBe LABELS
        resources.resources
            .filterIsInstance<HetznerSSHKey>()
            .single()
            .labels shouldBe LABELS
        resources.resources
            .filterIsInstance<HetznerVolume>()
            .single()
            .labels shouldBe LABELS
    }

    @Test
    fun `the registry resolves a factory by the provider's type`() {
        val registry = ServerResourcesFactoryRegistry(listOf(HetznerServerResourcesFactory(mock()), LibvirtServerResourcesFactory(mock())))

        registry.byType("hetzner-cloud").shouldNotBeNull()
        registry.byType("libvirt").shouldNotBeNull()

        shouldThrow<IllegalStateException> {
            registry.forProvider(ProviderEntity(ProviderId(newId()), ProviderName("dns"), "dns-only"))
        }
    }

    companion object {
        private val LABELS = mapOf("blcks.de/tenant-name" to "acme", "blcks.de/environment-name" to "default")
    }
}
