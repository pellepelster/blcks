package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.attribute
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.ansible.AnsibleRolesLookup
import de.solidblocks.provisioner.ansible.AnsibleRolesProvisioner
import de.solidblocks.provisioner.ansible.AnsibleRolesRuntime
import de.solidblocks.provisioner.ansible.AnsibleRun
import de.solidblocks.provisioner.ansible.RoleMarkerReadResult
import de.solidblocks.provisioner.ansible.RoleMarkerReader
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServerProvisioner
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import de.solidblocks.provisioner.libvirt.LibvirtVm
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.util.UUID

class ProvisionerFactoryTest {
    private val factory = ProvisionerFactory(emptyList(), emptyList(), "http://localhost:8080/api/v1/ansible/events")

    @Test
    fun `without credentials no hetzner provisioner is registered`() {
        factory.provisioner().use {
            it.registry.resourceProvisioners.none { p -> p is HetznerServerProvisioner } shouldBe true
        }
    }

    @Test
    fun `hetzner credentials register a provisioner for every hetzner resource`() {
        factory.provisioner(listOf(ProviderCredentials.HetznerCloud("token"))).use {
            val supported = it.registry.resourceProvisioners.map { p -> p.supportedResourceType }

            (HetznerServer::class in supported) shouldBe true
            (HetznerVolume::class in supported) shouldBe true
        }
    }

    @Test
    fun `all hetzner provisioners of one run share one api`() {
        factory.provisioner(listOf(ProviderCredentials.HetznerCloud("token"))).use {
            val apis =
                it.registry.resourceProvisioners
                    .filterIsInstance<de.solidblocks.provisioner.hetzner.cloud.BaseHetznerProvisioner>()
                    .map { p -> p.api }
                    .toSet()

            apis.size shouldBe 1
        }
    }

    private val vm =
        LibvirtVm(
            "server1",
            SecretLookup(SecretType.ServerSshPrivateKey, ServerId(UUID.randomUUID())),
            SecretLookup(SecretType.ServerSshPublicKey, ServerId(UUID.randomUUID())),
            SecretLookup(SecretType.ServerSshHostPrivateKey, ServerId(UUID.randomUUID())),
            SecretLookup(SecretType.ServerSshHostPublicKey, ServerId(UUID.randomUUID())),
            cpu = 1,
            memory = 1,
            disk = 4,
        )

    /**
     * No machine to read role markers off: this diffs a lone roles resource, with no provider for
     * the machine it names, which is what a machine that cannot be asked looks like.
     */
    private val unreachableMachine =
        object : RoleMarkerReader {
            override fun read(
                machine: ServerResourceRuntime,
                user: String,
                privateKey: String,
                hostPublicKey: String,
                scope: String,
            ): RoleMarkerReadResult = RoleMarkerReadResult.Unreachable
        }

    /** What a diff of a lone roles resource reports, through the whole scoped provisioner. */
    private fun rolesDiffStatus(
        outcome: Boolean?,
        target: AnsibleTarget?,
        lastRunSuccessful: (DeploymentResourceId) -> Boolean? = { outcome },
    ): ResourceDiffStatus {
        val factory =
            ProvisionerFactory(
                emptyList(),
                listOf(AnsibleRolesProvisioner(Ansible(), unreachableMachine)),
                "http://localhost:8080/api/v1/ansible/events",
                lastRunSuccessful,
            )

        return factory.provisioner(ansibleTarget = target).use { provisioner ->
            val roles = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") { listOf(CommonRole()) }
            val result = provisioner.diff(listOf(ResourceGroup("group", listOf(roles))))
            result.shouldBeInstanceOf<Success<Map<ResourceGroup, List<ResourceDiff>>>>()
            result.data.values
                .flatten()
                .single()
                .status
        }
    }

    @Test
    fun `the previous run's outcome decides the roles diff`() {
        val target = AnsibleTarget(DeploymentResourceId("deploy-1"), "token")

        rolesDiffStatus(null, target) shouldBe ResourceDiffStatus.missing
        rolesDiffStatus(false, target) shouldBe ResourceDiffStatus.has_changes
        rolesDiffStatus(true, target) shouldBe ResourceDiffStatus.up_to_date
    }

    @Test
    fun `every run gets its own run id, under the deployment it was given`() {
        val target = AnsibleTarget(DeploymentResourceId("deploy-1"), "notify-token")

        // read the attribute the way a provisioner does: through the context of a run
        val runs =
            (1..3).map {
                val probe = RunProbe()
                val probingFactory =
                    ProvisionerFactory(emptyList(), listOf(probe), "http://localhost:8080/api/v1/ansible/events")
                probingFactory.provisioner(ansibleTarget = target).use { provisioner ->
                    val roles = AnsibleRoles(vm.asLookup(), vm.sshPrivateKey, vm.sshHostPublicKey, "machine") { listOf(CommonRole()) }
                    provisioner.diff(listOf(ResourceGroup("group", listOf(roles))))
                    probe.seen.shouldNotBeNull()
                }
            }

        runs.map { it.deploymentResourceId.id }.toSet() shouldBe setOf("deploy-1")
        runs.map { it.notifyToken }.toSet() shouldBe setOf("notify-token")
        // what makes it a run id: a second run of the same deployment is a different one
        runs.map { it.runResourceId.id }.toSet() shouldHaveSize 3

        runs.first().eventMetadata() shouldBe
            mapOf(
                AnsibleRun.DEPLOYMENT_RESOURCE_ID to "deploy-1",
                AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to runs.first().runResourceId.id,
            )
    }

    @Test
    fun `without a target the history is not even asked for`() {
        rolesDiffStatus(
            outcome = null,
            target = null,
            lastRunSuccessful = { error("no deployment, nothing to look up") },
        ) shouldBe ResourceDiffStatus.up_to_date
    }

    /** Registered instead of the real ansible provisioner; captures the run its context serves. */
    private class RunProbe : ResourceProvisioner<AnsibleRoles, AnsibleRolesRuntime, AnsibleRolesLookup> {
        var seen: AnsibleRun? = null

        override suspend fun diff(
            resource: AnsibleRoles,
            context: ProvisionerDiffContext,
        ): Result<ResourceDiff> {
            seen = context.attribute<AnsibleRun>()
            return Success(ResourceDiff(resource, ResourceDiffStatus.up_to_date))
        }

        override suspend fun apply(
            resource: AnsibleRoles,
            context: ProvisionerApplyContext,
        ): Result<AnsibleRolesRuntime> = Success(AnsibleRolesRuntime(emptyList()))

        override val supportedLookupType = AnsibleRolesLookup::class

        override val supportedResourceType = AnsibleRoles::class
    }

    @Test
    fun `close can be called and called again`() {
        val provisioner = factory.provisioner(listOf(ProviderCredentials.HetznerCloud("token")))
        provisioner.close()
        // ktor clients tolerate a second close; the drain path may close what a crash already did
        provisioner.close()
    }
}
