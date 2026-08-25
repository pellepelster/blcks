package de.solidblocks.cloud.backend.service

import com.nimbusds.jwt.SignedJWT
import de.solidblocks.base.StorageType
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.VectorServiceRole
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.victorialogs.LogsTokenMinter
import de.solidblocks.victorialogs.VictoriaLogsProperties
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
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
            roles.roles.first().shouldBeInstanceOf<CommonRole>()
            // the machine has no volume, so its storage root is the local one, and it is
            // prepared before the roles that write below it
            val storage = roles.roles.filterIsInstance<StorageRole>().single()
            storage.type shouldBe StorageType.LOCAL
            storage.device.shouldBeNull()
            roles.roles.indexOf(storage) shouldBeLessThan roles.roles.indexOfFirst { it is VectorServiceRole }
            roles.server
                .shouldBeInstanceOf<LibvirtVmLookup>()
                .name shouldBe fixture.server.name.name
            // resolved when the roles run, not read while the group is built
            roles.sshPrivateKey.type shouldBe SecretType.ServerSshPrivateKey
            roles.sshPrivateKey.scope shouldBe fixture.server.id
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
            val vector = roles.roles.filterIsInstance<VectorServiceRole>().single()
            // the unit the java_service role installs, named after the service's resource id:
            // the account it runs as is named the same, and linux caps that at 32 characters
            vector.units shouldBe listOf("${fixture.service.resourceId.id}.service")
            vector.tenantResourceId shouldBe fixture.tenant.resourceId
            vector.environmentResourceId shouldBe fixture.environment.resourceId
            vector.serviceResourceId shouldBe fixture.service.resourceId
            vector.deploymentResourceId shouldBe deployment.resourceId
            vector.serverResourceId shouldBe fixture.server.resourceId
            vector.victoriaLogsUrl shouldBe victoriaLogsProperties.url

            // the machine's own credential: signed by the controller, for this server, and for
            // the tenant and environment the deployment belongs to and no other
            logsTokenMinter.verifies(vector.victoriaLogsToken) shouldBe true
            val claims = SignedJWT.parse(vector.victoriaLogsToken).jwtClaimsSet
            claims.subject shouldBe fixture.server.resourceId.id
            claims.getJSONObjectClaim("vm_access")["logs_account_id"] shouldBe fixture.tenant.logsAccountId.value
            claims.getJSONObjectClaim("vm_access")["logs_project_id"] shouldBe fixture.environment.logsProjectId.value
        }
    }
