package de.solidblocks.cloud.model.references

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.NamedEntity
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ResourceEntity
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
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.tenants.TenantStatus

/**
 * What an entity carries instead of another whole entity: enough to name it and to look it up,
 * and nothing that could go stale.
 *
 * The three bases are sealed, so a reference is always one of the named ones below - there is no
 * anonymous `NamedResourceEntityReference(...)` that could stand for anything. That is what lets
 * each of them implement [logText] with its own kind, the same word its entity uses, and it is why
 * they all live in one package: a sealed class's subclasses have to.
 */
sealed class NamedResourceEntityReference<ID : EntityId, RESOURCE : EntityResourceId, NAME : EntityName>(
    override val id: ID,
    override val resourceId: RESOURCE,
    override val name: NAME,
) : NamedResourceEntity<ID, RESOURCE, NAME> {
    override fun toString(): String = "${id.uuid}/${resourceId.id} (${name.name})"
}

sealed class NamedEntityReference<ID : EntityId, NAME : EntityName>(
    override val id: ID,
    override val name: NAME,
) : NamedEntity<ID, NAME> {
    override fun toString(): String = "${id.uuid} (${name.name})"
}

sealed class ResourceEntityReference<ID : EntityId, RESOURCE : EntityResourceId>(
    override val id: ID,
    override val resourceId: RESOURCE,
) : ResourceEntity<ID, RESOURCE> {
    override fun toString(): String = "${id.uuid}/${resourceId.id}"
}

class TenantEntityReference(
    id: TenantId,
    resourceId: TenantResourceId,
    name: TenantName,
    /** The tenant's account at the log store; set on create like the resource id. */
    val logsAccountId: LogsAccountId,
) : NamedResourceEntityReference<TenantId, TenantResourceId, TenantName>(id, resourceId, name),
    HasEntityStatus<TenantStatus> {
    override val statusType get() = TenantStatus::class

    override fun logText() = "tenant '${name.name}'"
}

class ResourceGroupEntityReference(
    id: ResourceGroupId,
    resourceId: ResourceGroupResourceId,
    name: ResourceGroupName,
    val tenant: TenantEntityReference,
) : NamedResourceEntityReference<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>(id, resourceId, name) {
    override fun logText() = "resource group '${name.name}'"
}

class EnvironmentEntityReference(
    id: EnvironmentId,
    resourceId: EnvironmentResourceId,
    name: EnvironmentName,
    val tenant: TenantEntityReference,
    /** The environment's project at the log store, beside its tenant's account. */
    val logsProjectId: LogsProjectId,
) : NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>(id, resourceId, name),
    HasEntityStatus<EnvironmentStatus> {
    override val statusType get() = EnvironmentStatus::class

    override fun logText() = "environment '${name.name}'"
}

class ServiceEntityReference(
    id: ServiceId,
    resourceId: ServiceResourceId,
    name: ServiceName,
    val type: String,
    val version: Int,
    val resourceGroup: ResourceGroupEntityReference,
) : NamedResourceEntityReference<ServiceId, ServiceResourceId, ServiceName>(id, resourceId, name),
    HasEntityStatus<ServiceStatus> {
    override val statusType get() = ServiceStatus::class

    override fun logText() = "service '${name.name}' version $version"
}

class ServerEntityReference(
    id: ServerId,
    resourceId: ServerResourceId,
    name: ServerName,
) : NamedResourceEntityReference<ServerId, ServerResourceId, ServerName>(id, resourceId, name),
    HasEntityStatus<ServerStatus> {
    override val statusType get() = ServerStatus::class

    override fun logText() = "server '${name.name}'"
}

class DomainEntityReference(
    id: DomainId,
    resourceId: DomainResourceId,
    name: DomainName,
) : NamedResourceEntityReference<DomainId, DomainResourceId, DomainName>(id, resourceId, name),
    HasEntityStatus<DomainStatus> {
    override val statusType get() = DomainStatus::class

    override fun logText() = "domain '${name.name}'"
}

/** The deployments table has no name column, so a deployment is addressed by its resource id. */
class DeploymentEntityReference(
    id: DeploymentId,
    resourceId: DeploymentResourceId,
) : ResourceEntityReference<DeploymentId, DeploymentResourceId>(id, resourceId) {
    override fun logText() = "deployment (${resourceId.id})"
}

class ServerTypeEntityReference(
    id: ServerTypeId,
    name: ServerTypeName,
) : NamedEntityReference<ServerTypeId, ServerTypeName>(id, name) {
    override fun logText() = "server type '${name.name}'"
}
