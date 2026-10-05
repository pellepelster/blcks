package de.solidblocks.base.entities

open class EntityResourceId(
    val id: String,
) {
    override fun toString() = id

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as EntityResourceId

        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}

class TenantResourceId(
    id: String,
) : EntityResourceId(id)

class UserResourceId(
    id: String,
) : EntityResourceId(id)

class ResourceGroupResourceId(
    id: String,
) : EntityResourceId(id)

class EnvironmentResourceId(
    id: String,
) : EntityResourceId(id)

class ServiceResourceId(
    id: String,
) : EntityResourceId(id)

class ServiceEnvironmentResourceId(
    id: String,
) : EntityResourceId(id)

class DeploymentResourceId(
    id: String,
) : EntityResourceId(id)

class DeploymentInstanceResourceId(
    id: String,
) : EntityResourceId(id)

class ServerResourceId(
    id: String,
) : EntityResourceId(id)

class ProvisionerRunResourceId(
    id: String,
) : EntityResourceId(id)

class DomainResourceId(
    id: String,
) : EntityResourceId(id)

class TakeoutResourceId(
    id: String,
) : EntityResourceId(id)

class ArtifactResourceId(
    id: String,
) : EntityResourceId(id)

class ConnectDeviceResourceId(
    id: String,
) : EntityResourceId(id)
