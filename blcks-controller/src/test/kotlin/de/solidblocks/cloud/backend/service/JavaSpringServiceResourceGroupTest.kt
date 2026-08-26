package de.solidblocks.cloud.backend.service

import com.nimbusds.jwt.SignedJWT
import de.solidblocks.base.StorageType
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.TestRuntimeContext
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.victorialogs.LogsTokenMinter
import de.solidblocks.victorialogs.VictoriaLogsProperties
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * What a deployment of a java-spring service provisions: the roles, applied over a lookup of the
 * machine. The machine itself is the server entity's own resource group, covered by
 * [ServerServiceResourceGroupTest][de.solidblocks.cloud.backend.server.ServerServiceResourceGroupTest].
 * The fixture's server type sits on the libvirt provider, so that is the lookup that comes out.
 */
@BackendServiceTest
@DisableJobs
class JavaSpringServiceResourceGroupTest
    @Autowired
    constructor(
        private val javaSpringService: JavaSpringService,
        private val victoriaLogsProperties: VictoriaLogsProperties,
        private val logsTokenMinter: LogsTokenMinter,
    ) {
        /** What the block sees when it resolves the machine it applies to. */
        private fun machineRuntime(device: String?) =
            object : ServerResourceRuntime {
                override val ipAddress = "10.0.0.1"
                override val sshUser = "debian"
                override val dataVolumeDevice = device
            }

        @Test
        fun `a deployment without a server provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            javaSpringService.createResourceGroup(deployment).resources.shouldBeEmpty()
        }

        @Test
        fun `a deployment on a server applies the common role over a lookup of its machine`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            val group = javaSpringService.createResourceGroup(deployment)

            // the machine belongs to the server's own group; the deployment only references it
            val roles = group.resources.single().shouldBeInstanceOf<AnsibleRoles>()
            val applied = roles.roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
            applied.first().shouldBeInstanceOf<CommonRole>()
            // the storage roots are prepared before the roles that write below them, and the
            // device comes off the machine the block resolves
            val storage = applied.filterIsInstance<StorageRole>().single()
            storage.volumeDevice shouldBe "/dev/vdb"
            // and the roots it prepares are the ones every path below them is derived under,
            // so the machine's storage cannot end up rooted anywhere else
            storage.volumeDir shouldBe ModelConstants.storageRoot(StorageType.VOLUME)
            storage.localDir shouldBe ModelConstants.storageRoot(StorageType.LOCAL)
            applied.indexOf(storage) shouldBeLessThan applied.indexOfFirst { it is VectorServiceRole }
            roles.server
                .shouldBeInstanceOf<LibvirtVmLookup>()
                .name shouldBe fixture.server.name.name
            // resolved when the roles run, not read while the group is built
            roles.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
            roles.sshPrivateKey.scope shouldBe fixture.server.id
        }

        @Test
        fun `a machine reporting no volume fails the roles rather than storing on its local disk`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            val roles =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()

            shouldThrow<RuntimeException> {
                roles.roles(TestRuntimeContext(machineRuntime(null)))
            }.message shouldContain "has no storage volume to mount"
        }

        @Test
        fun `the logging switch reaches the shipper, which has to read what the application writes`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(JavaSpringService.STRUCTURED_LOGGING to true),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                    server = fixture.server.id,
                )

            val vector =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<VectorServiceRole>()
                    .single()

            // told whether or not an application was ever selected: the shipper is applied either
            // way, and one reading json as text is worse than one reading text
            vector.structuredLogging shouldBe true
        }

        @Test
        fun `a deployment on a server ships the application's journal labelled with its ids`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            val roles =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .single()
                    .shouldBeInstanceOf<AnsibleRoles>()

            // shipped even before an application is selected, so the shipper is there when it arrives
            val vector =
                roles
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<VectorServiceRole>()
                    .single()
            // the unit the java_service role installs, named after the service's resource id:
            // the account it runs as is named the same, and linux caps that at 32 characters
            vector.units shouldBe listOf("${fixture.service.resourceId.id}.service")
            vector.tenantResourceId shouldBe fixture.tenant.resourceId
            vector.environmentResourceId shouldBe fixture.environment.resourceId
            vector.serviceResourceId shouldBe fixture.service.resourceId
            vector.deploymentResourceId shouldBe deployment.resourceId
            vector.serverResourceId shouldBe fixture.server.resourceId
            // where the store is from the machine, which is not where this controller reads
            vector.victoriaLogsUrl shouldBe victoriaLogsProperties.effectiveIngestUrl

            // the machine's own credential: signed by the controller, for this server, and for
            // the tenant and environment the deployment belongs to and no other
            logsTokenMinter.verifies(vector.victoriaLogsToken) shouldBe true
            val claims = SignedJWT.parse(vector.victoriaLogsToken).jwtClaimsSet
            claims.subject shouldBe fixture.server.resourceId.id
            claims.getJSONObjectClaim("vm_access")["logs_account_id"] shouldBe fixture.tenant.logsAccountId.value
            claims.getJSONObjectClaim("vm_access")["logs_project_id"] shouldBe fixture.environment.logsProjectId.value
        }
    }
