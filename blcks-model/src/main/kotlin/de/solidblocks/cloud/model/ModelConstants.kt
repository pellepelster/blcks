package de.solidblocks.cloud.model

import com.github.f4b6a3.uuid.UuidCreator
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.random.Random

object ModelConstants {
    private val resourceIdCharPool: List<Char> = ('a'..'z') + ('0'..'9')

    fun modelNow(): OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)

    fun newId(): UUID = UuidCreator.getTimeOrderedEpoch()

    fun newResourceId(): String = (1..12).map { resourceIdCharPool[Random.nextInt(0, resourceIdCharPool.size)] }.joinToString("")

    const val DEFAULT_ENVIRONMENT_NAME = "default"

    const val DEFAULT_RESOURCE_GROUP_NAME = "default"

    fun environmentResourceName(entity: EnvironmentEntity) = environmentResourceName(entity.toReference())

    fun environmentResourceName(entity: EnvironmentEntityReference) = "${entity.tenant.resourceId}-${entity.resourceId}"

    fun serverResourceName(server: EnvironmentServerEntity) = serverResourceName(server.environment, server.resourceId)

    fun serverResourceName(
        environment: EnvironmentEntityReference,
        server: ServerEntityReference,
    ) = serverResourceName(environment, server.resourceId)

    private fun serverResourceName(
        environment: EnvironmentEntityReference,
        server: ServerResourceId,
    ) = "${environmentResourceName(environment)}-$server"

    fun serviceResourceName(entity: DeploymentEntity) = "${entity.environment.resourceId}-${entity.service.resourceId}"

    fun postgresInstanceResourceName(entity: DeploymentEntity) = serviceResourceName(entity).replace('-', '_')

    fun serviceDomainName(entity: DeploymentEntity): String? =
        listOf(entity.service.name.name, entity.environment.name.name, entity.environment.tenant.name.name)
            .map { it.lowercase() }
            .takeIf { segments -> segments.all { it.matches(DNS_LABEL) } }
            ?.joinToString(".")

    fun serviceDomain(
        entity: DeploymentEntity,
        rootDomain: String,
    ): String? =
        serviceDomainName(entity)
            ?.let { "$it.${rootDomain.lowercase()}" }
            ?.takeIf { domain -> domain.split(".").let { it.size > 1 && it.all { label -> label.matches(DNS_LABEL) } } }

    private val DNS_LABEL = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")

    fun serverName(
        tenant: TenantName,
        environment: EnvironmentName,
        service: ServiceName,
        role: String = "default",
        index: Int = 0,
    ) = "${tenant.name}-${environment.name}-${service.name}-$role-$index"

    fun resourceGroupName(entity: DeploymentEntity) = "deployment-${entity.resourceId}"

    fun resourceGroupName(entity: EnvironmentEntity) = "environment-${entity.resourceId}"

    fun resourceGroupName(entity: BaseServerEntity) = "server-${entity.resourceId}"

    fun linkVariableName(
        target: ServiceName,
        segment: String?,
        variable: String,
    ) = listOfNotNull(LINK_VARIABLE_PREFIX, target.name, segment, variable).joinToString("_") { variableSegment(it) }

    const val LINK_VARIABLE_PREFIX = "BLCKS"

    private fun variableSegment(value: String) = value.uppercase().replace(Regex("[^A-Z0-9]"), "_")

    fun storageRoot(type: StorageType) = StorageConstants.storageRoot(type)

    fun dataRoot(type: StorageType) = "${storageRoot(type)}/${StorageConstants.DATA_DIRECTORY}"

    fun backupRoot(type: StorageType) = "${storageRoot(type)}/${StorageConstants.BACKUP_DIRECTORY}"

    fun platformDataDir(
        type: StorageType,
        dataType: String,
    ): String {
        StorageConstants.requireValidSegment(dataType)
        return "${dataRoot(type)}/$dataType"
    }

    fun deploymentDataDir(
        type: StorageType,
        deployment: DeploymentEntity,
        dataType: String,
    ) = absolutePath(dataRoot(type), deploymentPath(deployment, dataType))

    fun pgbackrestRepositoryPath(
        deployment: DeploymentEntity,
        version: Int,
    ) = "/" + deploymentPath(deployment, StorageConstants.PGBACKREST_DIRECTORY, "$version").joinToString("/")

    fun deploymentBackupDir(
        type: StorageType,
        deployment: DeploymentEntity,
        dataType: String,
    ) = absolutePath(backupRoot(type), deploymentPath(deployment, dataType))

    private fun deploymentPath(
        deployment: DeploymentEntity,
        dataType: String,
        vararg below: String,
    ): List<String> {
        StorageConstants.requireValidSegment(dataType)
        below.forEach { StorageConstants.requireValidSegment(it) }
        return StorageConstants.tenantPath(
            deployment.environment.tenant.resourceId,
            listOf(deployment.environment.resourceId, deployment.service.resourceId),
            listOf(dataType) + below,
        )
    }

    fun pageDataDir(
        root: String,
        tenantResourceId: TenantResourceId,
        environmentResourceId: EnvironmentResourceId,
        serviceResourceId: ServiceResourceId,
    ) = absolutePath(
        root,
        StorageConstants.tenantPath(
            tenantResourceId,
            listOf(environmentResourceId, serviceResourceId),
            listOf(StorageConstants.SERVICE_S3_DIRECTORY, StorageConstants.S3_DATA_DIRECTORY),
        ),
    )

    private fun absolutePath(
        root: String,
        segments: List<String>,
    ) = (listOf(root.trimEnd('/')) + segments).joinToString("/")
}
