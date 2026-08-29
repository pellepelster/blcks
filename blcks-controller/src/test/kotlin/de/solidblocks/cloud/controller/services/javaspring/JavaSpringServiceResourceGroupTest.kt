package de.solidblocks.cloud.controller.services.javaspring

import com.nimbusds.jwt.SignedJWT
import de.solidblocks.base.StorageType
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.api.TestRuntimeContext
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.executableJarBytes
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfigurationOption
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.core.artifact.ArtifactService
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.libvirt.LibvirtVm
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
import java.io.ByteArrayInputStream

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
        private val artifactService: ArtifactService,
        private val secretService: SecretService,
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

        /**
         * The key pair a server is minted when it is created. The fixture writes the server row
         * directly, so the deployment's group - which carries the machine now - has to be given one.
         */
        private fun keyPair(server: EnvironmentServerEntity) {
            secretService.create(SecretType.ServerSshPublicKey, server.id, "ssh-ed25519 AAAA public")
            secretService.create(SecretType.ServerSshPrivateKey, server.id, "the-private-key")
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
            keyPair(fixture.server)

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            val group = javaSpringService.createResourceGroup(deployment)

            // the machine is part of this group too, so its diff runs in the same pass and roles
            // that ran on a machine which is gone or being replaced see that and run again
            val machine = group.resources.filterIsInstance<LibvirtVm>().single()
            machine.name shouldBe fixture.server.name.name

            val roles = group.resources.filterIsInstance<AnsibleRoles>().single()
            // and it is applied before them, ordered by the lookup the roles hold
            val ordered = group.hierarchicalResourceList()
            ordered.indexOf(machine) shouldBeLessThan ordered.indexOf(roles)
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
            keyPair(fixture.server)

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
                    .filterIsInstance<AnsibleRoles>()
                    .single()

            shouldThrow<RuntimeException> {
                roles.roles(TestRuntimeContext(machineRuntime(null)))
            }.message shouldContain "has no storage volume to mount"
        }

        @Test
        fun `the logging switch reaches the shipper, which has to read what the application writes`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            keyPair(fixture.server)
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(JavaSpringServiceConfig.STRUCTURED_LOGGING to true),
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
                    .filterIsInstance<AnsibleRoles>()
                    .single()
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<VectorServiceRole>()
                    .single()

            // told whether or not an application was ever selected: the shipper is applied either
            // way, and one reading json as text is worse than one reading text
            vector.structuredLogging shouldBe true
        }

        /**
         * A linked postgres instance, deployed beside the application: the application's role is
         * handed the ticked groups as its environment, named after the instance, from the
         * version the deployment pinned.
         */
        @Test
        fun `a link to a deployed postgres instance reaches the application as its environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            keyPair(fixture.server)

            val database =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    "database-1",
                    PostgresqlStandaloneService.TYPE,
                    adminPermissions(),
                    mapOf(
                        PostgresqlStandaloneServiceConfig.VERSION to "17",
                        PostgresqlStandaloneServiceConfig.DATABASES to emptyList<Any>(),
                    ),
                )
            secretService.create(SecretType.ServicePostgresqlPassword, database.id, "super-secret")
            modelTestbed.serversRepository.updateIpAddresses(fixture.server.id, "10.0.0.5", null, adminPermissions())
            modelTestbed.deploymentsRepository.create(
                database.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
                server = fixture.server.id,
            )

            val artifact =
                artifactService.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    "application/java-archive",
                    adminPermissions(),
                ) {
                    ByteArrayInputStream(executableJarBytes())
                }
            val version =
                modelTestbed.servicesRepository
                    .update(
                        fixture.service.id,
                        mapOf(
                            JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString(),
                            JavaSpringServiceConfig.LINKS to
                                listOf(
                                    mapOf(
                                        ServiceLinkConfigurationOption.SERVICE to database.id.uuid.toString(),
                                        ServiceLinkConfigurationOption.GROUPS to
                                            listOf(PostgresqlStandaloneService.CONNECTION_GROUP, PostgresqlStandaloneService.ADMIN_GROUP),
                                    ),
                                ),
                        ),
                        adminPermissions(),
                    )!!
                    .configurationVersion!!
            // the application's own machine; the instance sits on the fixture's server
            val server =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "app-server",
                    fixture.environment.id,
                    adminPermissions(),
                )
            keyPair(server)
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = version,
                    server = server.id,
                )

            val java =
                javaSpringService
                    .createResourceGroup(deployment)
                    .resources
                    .filterIsInstance<AnsibleRoles>()
                    .single()
                    .roles(TestRuntimeContext(machineRuntime("/dev/vdb")))
                    .filterIsInstance<JavaServiceRole>()
                    .single()

            java.environment shouldBe
                mapOf(
                    "BLCKS_DATABASE_1_HOST" to "10.0.0.5",
                    "BLCKS_DATABASE_1_PORT" to "5432",
                    "BLCKS_DATABASE_1_ADMIN_USER" to PostgresqlStandaloneService.SUPERUSER,
                    "BLCKS_DATABASE_1_ADMIN_PASSWORD" to "super-secret",
                )
        }

        @Test
        fun `a deployment on a server ships the application's journal labelled with its ids`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            keyPair(fixture.server)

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
                    .filterIsInstance<AnsibleRoles>()
                    .single()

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
