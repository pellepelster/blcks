package de.solidblocks.cloud.model

import com.github.f4b6a3.uuid.UuidCreator
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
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

    fun tenantResourceId(entity: TenantEntityReference) = entity.resourceId

    fun environmentResourceId(entity: EnvironmentEntityReference) = "${tenantResourceId(entity.tenant)}-${entity.resourceId}"

    fun deploymentResourceId(entity: DeploymentEntity) = "deployment-${environmentResourceId(entity.environment)}-${entity.resourceId}"

    fun serverName(
        tenant: TenantName,
        environment: EnvironmentName,
        service: ServiceName,
        role: String = "default",
        index: Int = 0,
    ) = "${tenant.name}-${environment.name}-${service.name}-$role-$index"

    /*
    fun serverName(entity: BaseServerEntity) =
        when (entity) {
            is EnvironmentServerEntity -> serverName(
                entity.environment.tenant.name,
                entity.environment.name,
                entity.name
            )

            else -> throw IllegalArgumentException("Server type ${entity::class.simpleName} is not supported")
        }
*/

    fun resourceGroupName(entity: DeploymentEntity) = "deployment-${entity.resourceId}"

    fun resourceGroupName(entity: EnvironmentEntity) = "environment-${entity.resourceId}"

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
