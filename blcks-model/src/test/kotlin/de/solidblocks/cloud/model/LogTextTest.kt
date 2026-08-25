package de.solidblocks.cloud.model

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ArtifactResourceId
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.HealthId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.NamedEntity
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.SecretId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.base.entities.TakeoutResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.base.entities.UserId
import de.solidblocks.base.entities.UserName
import de.solidblocks.base.entities.UserResourceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.log.ActivityLogEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.DomainEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.secrets.SecretEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.TenantServerEntity
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.status.StatusEntityRaw
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AssignableTypeFilter
import java.time.Instant
import java.util.UUID

/**
 * Every `logText()` implementation, as one overview: which interface hands the subject the handle
 * it uses, which class is being rendered, and what comes out. Readable without running the
 * application, and asserted, so a change to the format - or a new entity that reads unlike its
 * siblings - shows up here as a diff rather than in production logs.
 *
 * `logText()` is declared on [Entity] and implemented only by leaves, because the kind in front is
 * a word only the leaf knows. What follows the kind is the best handle the subject has, and that
 * is the order of the interfaces: its **name** ([NamedEntity], [NamedResourceEntity]), otherwise
 * its **resource id** ([ResourceEntity]), and only when nothing is left its **uuid**.
 *
 * The three generic reference classes name no kind - they stand in where the type does not fix
 * one - so they render the bare handle. A reference class that knows its kind says the same word
 * its entity does: a [ServiceEntityReference] and a [ServiceEntity] are both `service 'website'`.
 *
 * Every subject shares one uuid and one timestamp so the overview reads as a format, not as data.
 */
class LogTextTest {
    @Test
    fun `logText renders every entity and every reference`() {
        val overview = SUBJECTS.map { "%-20s %-29s %s".format(handleOf(it), it::class.java.simpleName, it.logText()) }

        println(overview.joinToString("\n"))

        overview shouldBe
            listOf(
                "Entity               StatusEntity                  status ($ENTITY_UUID)",
                "Entity               StatusEntityRaw               status ($ENTITY_UUID)",
                "Entity               HealthEntity                  health ($ENTITY_UUID)",
                "Entity               ActivityLogEntity             activity log ($ENTITY_UUID)",
                "Entity               SecretEntity                  secret ($ENTITY_UUID)",
                // the generic references have no kind to name, so the handle stands alone
                "NamedEntity          ProviderEntity                provider 'hetzner'",
                "NamedEntity          ServerTypeEntity              server type 'cx21'",
                "NamedEntity          ServerTypeEntityReference     server type 'cx21'",
                "NamedResourceEntity  ArtifactEntity                artifact 'application-jar'",
                "NamedResourceEntity  TakeoutEntity                 takeout 'website'",
                "NamedResourceEntity  User                          user 'alice'",
                "NamedResourceEntity  TenantEntity                  tenant 'acme'",
                "NamedResourceEntity  ResourceGroupEntity           resource group 'apps'",
                "NamedResourceEntity  EnvironmentEntity             environment 'production'",
                "NamedResourceEntity  ServiceEntity                 service 'website'",
                // a deployment has no name: the entity says what it is, the reference addresses it
                "ResourceEntity       DeploymentEntity              deployment of website/production",
                "NamedResourceEntity  DomainEntity                  domain 'site.example.com'",
                // the three assignment states of a server are all servers, and say so separately
                "NamedResourceEntity  ServerEntity                  server 'web-1'",
                "NamedResourceEntity  TenantServerEntity            server 'web-1'",
                "NamedResourceEntity  EnvironmentServerEntity       server 'web-1'",
                // a reference that knows its kind is indistinguishable from its entity
                "NamedResourceEntity  TenantEntityReference         tenant 'acme'",
                "NamedResourceEntity  ResourceGroupEntityReference  resource group 'apps'",
                "NamedResourceEntity  EnvironmentEntityReference    environment 'production'",
                "NamedResourceEntity  ServiceEntityReference        service 'website'",
                "NamedResourceEntity  ServerEntityReference         server 'web-1'",
                "NamedResourceEntity  DomainEntityReference         domain 'site.example.com'",
                "ResourceEntity       DeploymentEntityReference     deployment (deployment-rid)",
            )
    }

    @Test
    fun `the overview covers every entity and reference declared`() {
        scan(Entity::class.java, "de.solidblocks.cloud.model", "de.solidblocks.base.entities") shouldBe
            SUBJECTS.map { it::class.java.simpleName }.toSet()
    }

    /** Which interface hands a subject its handle - the precedence, read back off the instance. */
    private fun handleOf(subject: Entity<*>) =
        when (subject) {
            is NamedResourceEntity<*, *, *> -> "NamedResourceEntity"
            is NamedEntity<*, *> -> "NamedEntity"
            is ResourceEntity<*, *> -> "ResourceEntity"
            else -> "Entity"
        }

    /** The concrete classes on the classpath assignable to [type] - interfaces and abstracts are skipped. */
    private fun scan(
        type: Class<*>,
        vararg packages: String,
    ): Set<String> {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AssignableTypeFilter(type))
        return packages
            .flatMap { scanner.findCandidateComponents(it) }
            .mapNotNull { it.beanClassName }
            .map { it.substringAfterLast('.') }
            .toSet()
    }

    companion object {
        private const val ENTITY_UUID = "0e6f7c2a-1b3d-4c5e-8f90-a1b2c3d4e5f6"

        private val ID = UUID.fromString(ENTITY_UUID)
        private val TIMESTAMP = Instant.parse("2026-01-01T00:00:00Z")

        private val HEALTH = HealthEntity(HealthId(ID), ID, HealthStatus.healthy, TIMESTAMP)

        private val TENANT = TenantEntityReference(TenantId(ID), TenantResourceId("tenant-rid"), TenantName("acme"), LogsAccountId(1))

        private val RESOURCE_GROUP =
            ResourceGroupEntityReference(
                ResourceGroupId(ID),
                ResourceGroupResourceId("resource-group-rid"),
                ResourceGroupName("apps"),
                TENANT,
            )

        private val ENVIRONMENT =
            EnvironmentEntityReference(
                EnvironmentId(ID),
                EnvironmentResourceId("environment-rid"),
                EnvironmentName("production"),
                TENANT,
                LogsProjectId(1),
            )

        private val SERVICE =
            ServiceEntityReference(
                ServiceId(ID),
                ServiceResourceId("service-rid"),
                ServiceName("website"),
                "pages",
                RESOURCE_GROUP,
            )

        private val SERVER = ServerEntityReference(ServerId(ID), ServerResourceId("server-rid"), ServerName("web-1"))

        private val DOMAIN =
            DomainEntityReference(DomainId(ID), DomainResourceId("domain-rid"), DomainName("site.example.com"))

        /** A deployment has no reference class of its own; the generic ones are used verbatim. */
        private val DEPLOYMENT =
            DeploymentEntityReference(DeploymentId(ID), DeploymentResourceId("deployment-rid"))

        /** What a takeout carries for its deployment: addressable, but with no name to show. */
        private val SERVER_TYPE = ServerTypeEntityReference(ServerTypeId(ID), ServerTypeName("cx21"))

        private val PROVIDER = ProviderEntity(ProviderId(ID), ProviderName("hetzner"), "hetzner-cloud")

        private val SUBJECTS: List<Entity<*>> =
            listOf(
                StatusEntity(StatusId(ID), ID, TenantStatus.ok, TIMESTAMP),
                StatusEntityRaw(StatusId(ID), ID, "ok", TIMESTAMP),
                HEALTH,
                ActivityLogEntity(
                    id = ActivityLogId(ID),
                    line = "tenant 'acme' created",
                    severity = ActivityLogSeverity.info,
                    timestamp = TIMESTAMP,
                    parent = null,
                    tenant = TENANT,
                    resourceGroup = null,
                    environment = null,
                    service = null,
                    deployment = null,
                    server = null,
                    domain = null,
                    actor = null,
                ),
                SecretEntity(
                    id = SecretId(ID),
                    type = SecretType.ServerApiSecret,
                    scope = ServerId(ID),
                    generation = 1,
                    secret = EncryptedSecret("ciphertext", "salt", 1),
                    retired = null,
                    created = TIMESTAMP,
                    updated = null,
                ),
                PROVIDER,
                ServerTypeEntity(ServerTypeId(ID), ServerTypeName("cx21"), PROVIDER, 2, 4096, 40, DiskType.SSD),
                SERVER_TYPE,
                ArtifactEntity(
                    id = ArtifactId(ID),
                    resourceId = ArtifactResourceId("artifact-rid"),
                    type = ArtifactType.JavaSpringJar,
                    scope = ServiceId(ID),
                    service = SERVICE,
                    generation = 1,
                    filename = "app.jar",
                    contentType = "application/java-archive",
                    sizeBytes = 1024,
                    sha256 = "0".repeat(64),
                    created = TIMESTAMP,
                ),
                TakeoutEntity(
                    id = TakeoutId(ID),
                    resourceId = TakeoutResourceId("takeout-rid"),
                    deployment = DEPLOYMENT,
                    service = SERVICE,
                    status = StatusEntity(StatusId(ID), ID, TakeoutStatus.created, TIMESTAMP),
                    sizeBytes = null,
                    sha256 = null,
                    error = null,
                    created = TIMESTAMP,
                    started = null,
                    finished = null,
                    updated = null,
                ),
                User(UserId(ID), UserName("alice"), UserResourceId("user-rid"), "sub-alice", TenantId(ID), TIMESTAMP),
                TenantEntity(
                    id = TenantId(ID),
                    name = TenantName("acme"),
                    resourceId = TenantResourceId("tenant-rid"),
                    logsAccountId = LogsAccountId(1),
                    health = HEALTH,
                    status = StatusEntity(StatusId(ID), ID, TenantStatus.ok, TIMESTAMP),
                    resourceGroups = emptyList(),
                    environments = emptyList(),
                ),
                ResourceGroupEntity(
                    ResourceGroupId(ID),
                    ResourceGroupName("apps"),
                    ResourceGroupResourceId("resource-group-rid"),
                    TENANT,
                ),
                EnvironmentEntity(
                    id = EnvironmentId(ID),
                    name = EnvironmentName("production"),
                    resourceId = EnvironmentResourceId("environment-rid"),
                    logsProjectId = LogsProjectId(1),
                    health = HEALTH,
                    status = StatusEntity(StatusId(ID), ID, EnvironmentStatus.ok, TIMESTAMP),
                    tenant = TENANT,
                    publicDefault = true,
                    created = TIMESTAMP,
                ),
                ServiceEntity(
                    id = ServiceId(ID),
                    name = ServiceName("website"),
                    resourceId = ServiceResourceId("service-rid"),
                    health = HEALTH,
                    status = StatusEntity(StatusId(ID), ID, ServiceStatus.ok, TIMESTAMP),
                    type = "pages",
                    version = 1,
                    created = TIMESTAMP,
                    updated = null,
                    resourceGroup = RESOURCE_GROUP,
                ),
                DeploymentEntity(
                    id = DeploymentId(ID),
                    resourceId = DeploymentResourceId("deployment-rid"),
                    service = SERVICE,
                    server = SERVER,
                    version = 1,
                    supersededBy = null,
                    environment = ENVIRONMENT,
                    created = TIMESTAMP,
                    health = HEALTH,
                    status = StatusEntity(StatusId(ID), ID, DeploymentStatus.ok, TIMESTAMP),
                ),
                DomainEntity(
                    id = DomainId(ID),
                    name = DomainName("site.example.com"),
                    resourceId = DomainResourceId("domain-rid"),
                    tenant = TENANT,
                    service = null,
                    health = HEALTH,
                    status = StatusEntity(StatusId(ID), ID, DomainStatus.ok, TIMESTAMP),
                    created = TIMESTAMP,
                    updated = null,
                ),
                ServerEntity(ServerId(ID), ServerResourceId("server-rid"), ServerName("web-1"), SERVER_TYPE, null, null),
                TenantServerEntity(
                    ServerId(ID),
                    ServerResourceId("server-rid"),
                    ServerName("web-1"),
                    SERVER_TYPE,
                    null,
                    null,
                    TENANT,
                ),
                EnvironmentServerEntity(
                    ServerId(ID),
                    ServerResourceId("server-rid"),
                    ServerName("web-1"),
                    SERVER_TYPE,
                    null,
                    null,
                    ENVIRONMENT,
                ),
                TENANT,
                RESOURCE_GROUP,
                ENVIRONMENT,
                SERVICE,
                SERVER,
                DOMAIN,
                DEPLOYMENT,
            )
    }
}
