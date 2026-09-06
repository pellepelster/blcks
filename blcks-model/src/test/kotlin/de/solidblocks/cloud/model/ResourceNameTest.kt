package de.solidblocks.cloud.model

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.HealthId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.api.resources.ResourceLabelKeys
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * What blcks calls the things it makes outside its own database - see doc/naming.md.
 *
 * Two families, and the suffix of the function says which one it is in. A name at a provider is
 * made of resource ids and carries no name a tenant chose; what a person reads travels beside it
 * as a label. A rule that changes here renames live resources, so it is pinned rather than left to
 * the call sites.
 */
class ResourceNameTest {
    @Test
    fun `an environment is named at a provider by its tenant and itself`() {
        ModelConstants.environmentResourceName(ENVIRONMENT) shouldBe "tenant-rid-environment-rid"
        ModelConstants.environmentResourceName(ENVIRONMENT_ENTITY) shouldBe "tenant-rid-environment-rid"
    }

    @Test
    fun `a machine is named at a provider below its environment`() {
        ModelConstants.serverResourceName(SERVER) shouldBe "tenant-rid-environment-rid-server-rid"

        // the same name from what a deployment carries, so a deployment finds the machine its
        // own environment made
        ModelConstants.serverResourceName(ENVIRONMENT, SERVER_REFERENCE) shouldBe "tenant-rid-environment-rid-server-rid"
    }

    @Test
    fun `a machine keeps a readable name of its own`() {
        // the console shows this one, and no provider is ever told it
        ModelConstants.serverName(
            TenantName("acme"),
            EnvironmentName("default"),
            ServiceName("shop"),
        ) shouldBe "acme-default-shop-default-0"
    }

    @Test
    fun `a service on a machine is named below its environment, not below its tenant`() {
        // two segments, so the name stays inside the 32 characters a linux account name may have
        ModelConstants.serviceResourceName(DEPLOYMENT) shouldBe "environment-rid-service-rid"
    }

    @Test
    fun `a postgresql instance is the same name with underscores`() {
        // systemd reads a dash in a template unit's instance as a path separator
        ModelConstants.postgresInstanceResourceName(DEPLOYMENT) shouldBe "environment_rid_service_rid"
    }

    @Test
    fun `a real name and resource id render a name a provider takes`() {
        // 12 characters each, joined by a hyphen: 25 for an environment and 38 for a machine, so
        // a bucket name (63) and a host name (64) both have room
        val environment = environment(TenantResourceId("k3m9qz1a7fv2"), EnvironmentResourceId("p8x4tw6c2nd5"))

        ModelConstants.environmentResourceName(environment) shouldBe "k3m9qz1a7fv2-p8x4tw6c2nd5"
        ModelConstants.environmentResourceName(environment).length shouldBe 25
        ModelConstants.serverResourceName(environment, SERVER_REFERENCE).length shouldBe 25 + 1 + "server-rid".length
    }

    @Test
    fun `an environment resource carries its tenant and environment as labels`() {
        ResourceLabels.environment(ENVIRONMENT) shouldBe
            mapOf(
                ResourceLabelKeys.TENANT_NAME to "acme",
                ResourceLabelKeys.TENANT_RESOURCE_ID to "tenant-rid",
                ResourceLabelKeys.ENVIRONMENT_NAME to "default",
                ResourceLabelKeys.ENVIRONMENT_RESOURCE_ID to "environment-rid",
            )

        ResourceLabels.environment(ENVIRONMENT_ENTITY) shouldBe ResourceLabels.environment(ENVIRONMENT)
    }

    @Test
    fun `a resource of a service carries the service beside its environment`() {
        ResourceLabels.service(ENVIRONMENT, SERVICE) shouldBe
            ResourceLabels.environment(ENVIRONMENT) +
            mapOf(
                ResourceLabelKeys.SERVICE_NAME to "shop",
                ResourceLabelKeys.SERVICE_RESOURCE_ID to "service-rid",
            )
    }

    @Test
    fun `a machine that fills no slot carries the labels of its environment alone`() {
        ResourceLabels.service(ENVIRONMENT, null) shouldBe ResourceLabels.environment(ENVIRONMENT)
    }

    @Test
    fun `only what one rollout makes carries the deployment`() {
        ResourceLabels.deployment(DEPLOYMENT) shouldBe
            ResourceLabels.service(ENVIRONMENT, SERVICE) +
            mapOf(ResourceLabelKeys.DEPLOYMENT_RESOURCE_ID to "deployment-rid")

        // a machine outlives the rollout that placed it, so it carries no deployment
        ResourceLabels.service(ENVIRONMENT, SERVICE) shouldNotContainKey ResourceLabelKeys.DEPLOYMENT_RESOURCE_ID
    }

    @Test
    fun `a label value is cut to what a provider takes`() {
        // a name in the model may have 255 characters and may end in a separator; a hetzner label
        // value may have 63 and may not
        ResourceLabelKeys.labelValue("a".repeat(100)).length shouldBe 63
        ResourceLabelKeys.labelValue("a".repeat(62) + "-b") shouldBe "a".repeat(62)
        ResourceLabelKeys.labelValue("shop-") shouldBe "shop"
        ResourceLabelKeys.labelValue("shop") shouldBe "shop"
    }

    companion object {
        private val ID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TIMESTAMP = Instant.parse("2026-01-01T00:00:00Z")

        private fun tenant(resourceId: TenantResourceId) =
            TenantEntityReference(TenantId(ID), resourceId, TenantName("acme"), LogsAccountId(1))

        private fun environment(
            tenantResourceId: TenantResourceId,
            resourceId: EnvironmentResourceId,
        ) = EnvironmentEntityReference(
            EnvironmentId(ID),
            resourceId,
            EnvironmentName("default"),
            tenant(tenantResourceId),
            LogsProjectId(1),
        )

        private val TENANT = tenant(TenantResourceId("tenant-rid"))

        private val ENVIRONMENT = environment(TenantResourceId("tenant-rid"), EnvironmentResourceId("environment-rid"))

        /** The same environment as an entity, which is what a resource group is built from. */
        private val ENVIRONMENT_ENTITY =
            EnvironmentEntity(
                id = EnvironmentId(ID),
                name = EnvironmentName("default"),
                resourceId = EnvironmentResourceId("environment-rid"),
                logsProjectId = LogsProjectId(1),
                health = HealthEntity(HealthId(ID), ID, HealthStatus.healthy, TIMESTAMP),
                status = StatusEntity(StatusId(ID), ID, EnvironmentStatus.unknown, TIMESTAMP),
                tenant = TENANT,
                publicDefault = true,
                created = TIMESTAMP,
            )

        private val RESOURCE_GROUP =
            ResourceGroupEntityReference(
                ResourceGroupId(ID),
                ResourceGroupResourceId("resource-group-rid"),
                ResourceGroupName("default"),
                TENANT,
            )

        private val SERVICE =
            ServiceEntityReference(
                ServiceId(ID),
                ServiceResourceId("service-rid"),
                ServiceName("shop"),
                "java-spring",
                0,
                RESOURCE_GROUP,
            )

        private val SERVER_REFERENCE =
            ServerEntityReference(
                ServerId(ID),
                ServerResourceId("server-rid"),
                ServerName("acme-default-shop-default-0"),
            )

        private val SERVER =
            EnvironmentServerEntity(
                id = ServerId(ID),
                resourceId = ServerResourceId("server-rid"),
                name = ServerName("acme-default-shop-default-0"),
                serverType = ServerTypeEntityReference(ServerTypeId(ID), ServerTypeName("cx23")),
                ipAddressV4 = null,
                ipAddressV6 = null,
                environment = ENVIRONMENT,
            )

        private val DEPLOYMENT =
            DeploymentEntity(
                id = DeploymentId(ID),
                resourceId = DeploymentResourceId("deployment-rid"),
                service = SERVICE,
                instances = emptyList(),
                version = 1,
                supersededBy = null,
                environment = ENVIRONMENT,
                created = TIMESTAMP,
                deletionRequested = null,
                deleted = null,
                health = HealthEntity(HealthId(ID), ID, HealthStatus.healthy, TIMESTAMP),
                status = StatusEntity(StatusId(ID), ID, DeploymentStatus.idle, TIMESTAMP),
            )
    }
}
