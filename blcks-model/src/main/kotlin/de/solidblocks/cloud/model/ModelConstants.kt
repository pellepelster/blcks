package de.solidblocks.cloud.model

import com.github.f4b6a3.uuid.UuidCreator
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.TenantServerEntity
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.random.Random

object ModelConstants {
    private val resourceIdCharPool: List<Char> = ('a'..'z') + ('0'..'9')

    // Truncated to microseconds - Postgres timestamptz precision - so in-memory
    // entities compare equal to their re-read counterparts.
    fun modelNow(): OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)

    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()

    fun newResourceId(): String = (1..12).map { resourceIdCharPool[Random.nextInt(0, resourceIdCharPool.size)] }.joinToString("")

    const val DEFAULT_ENVIRONMENT_NAME = "default"

    const val DEFAULT_RESOURCE_GROUP_NAME = "default"

    fun tenantResourceId(entity: TenantEntity) = tenantResourceId(entity.toReference())

    fun tenantResourceId(entity: TenantEntityReference) = entity.resourceId

    fun environmentResourceId(entity: EnvironmentEntity) = environmentResourceId(entity.toReference())

    fun environmentResourceId(entity: EnvironmentEntityReference) = "${tenantResourceId(entity.tenant)}-${entity.resourceId}"

    fun deploymentResourceId(entity: DeploymentEntity) = "deployment-${environmentResourceId(entity.environment)}-${entity.resourceId}"

    /**
     * What a server is called at the provider it runs on. Every tenant's machines share one
     * provider account, so a name has to be unique across all of them - display names are only
     * unique inside their own environment - and it has to stay put for the machine's whole life,
     * which is what resource ids give.
     *
     * The single definition of that name: a deployment carries its server only as a reference, so
     * the environment comes from whoever holds it, but both sides name the same server the same.
     */
    fun serverName(
        environment: EnvironmentEntityReference,
        server: ServerResourceId,
    ) = "${environmentResourceId(environment)}-$server"

    fun serverName(entity: EnvironmentServerEntity) = serverName(entity.environment, entity.resourceId)

    /**
     * What the server a deployment runs on is called in the console: where it belongs spelled out
     * - tenant, environment, service - with its own resource id making it unique. The user never
     * picks this name, so it is composed here and nowhere else; a prefix assembled at a call site
     * and completed somewhere else is a name no single place can be read off.
     */
    fun serverName(
        environment: EnvironmentEntity,
        service: ServiceEntity,
        server: String,
    ) = "${environment.tenant.name.name}-${environment.name.name}-${service.name.name}-$server"

    fun serverName(deployment: DeploymentEntity) = deployment.server?.let { serverName(deployment.environment, it.resourceId) }

    fun serverResourceId(entity: BaseServerEntity) =
        when (entity) {
            is ServerEntity -> entity.resourceId.id
            is TenantServerEntity -> "${tenantResourceId(entity.tenant)}-${entity.resourceId}"
            is EnvironmentServerEntity -> serverName(entity)
        }

    /**
     * What a resource group is called, for every entity that provisions one. The name is what the
     * provisioner reconciles against, so it has to name the same group on every run - which is why
     * it is derived here, once per entity kind, and never assembled at the call site.
     *
     * A deployment's group is named after its service: the deployments of a service in an
     * environment supersede one another, and the machine and roles they own are the same group
     * throughout.
     */
    fun resourceGroupName(entity: DeploymentEntity) = entity.service.resourceId.id

    fun resourceGroupName(entity: EnvironmentServerEntity) = "server-${serverResourceId(entity)}"

    /** All of a tenant's data below the storage root - one recursive delete wipes the tenant. */
    fun tenantDataDir(tenantResourceId: String) = "tenants/$tenantResourceId"

    /** The directory a service's S3 storage lives in, below the service's own directory. */
    const val SERVICE_S3_DATA_DIRECTORY = "s3"

    /**
     * The directory an entity's uploaded artifacts live in, below its own directory - a
     * sibling of [SERVICE_S3_DATA_DIRECTORY] and deliberately outside it: caddy is rooted
     * at `<s3>/data` (see CaddyProxyManager), so nothing here is ever served without
     * going through the authenticated API.
     */
    const val ARTIFACTS_DIRECTORY = "artifacts"

    /**
     * A tenant's takeout archives, a sibling of `services/` and likewise outside the tree
     * caddy serves, so an archive is only ever reachable through the authenticated API.
     */
    const val TAKEOUTS_DIRECTORY = "takeouts"

    /**
     * A service's S3 storage below the storage root. Keyed by resource ids, not names:
     * ids are immutable and filesystem-safe, so the layout survives anything a name
     * could do to it. Must stay in sync with what PageBucketPathResolver hands the
     * storage - the web server serves the same files by path.
     */
    fun serviceS3DataDir(
        tenantResourceId: String,
        serviceResourceId: String,
    ) = "${tenantDataDir(tenantResourceId)}/services/$serviceResourceId/$SERVICE_S3_DATA_DIRECTORY"
}
