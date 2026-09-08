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

/**
 * One deployment on one server, and what an ansible run is identified by once a deployment reaches
 * more than one server. The marker scope, the events a run reports and the check for the run before
 * it are all per server, so a failure on one server is not a failure of the deployment.
 */
class DeploymentInstanceResourceId(
    id: String,
) : EntityResourceId(id)

class ServerResourceId(
    id: String,
) : EntityResourceId(id)

/**
 * One run of the provisioner. Unlike the others it names no stored entity: it is minted when a
 * provisioner is built and identifies everything that run reported.
 */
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

/** Names one device in the wireguard peer list of every server its tenant has. */
class ConnectDeviceResourceId(
    id: String,
) : EntityResourceId(id)
