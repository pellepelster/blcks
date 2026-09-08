package de.solidblocks.base.entities

import java.util.UUID

class UserId(
    uuid: UUID,
) : EntityId(uuid)

class TenantId(
    uuid: UUID,
) : EntityId(uuid)

class ResourceGroupId(
    uuid: UUID,
) : EntityId(uuid)

class EnvironmentId(
    uuid: UUID,
) : EntityId(uuid)

class ServiceId(
    uuid: UUID,
) : EntityId(uuid)

class ServiceEnvironmentId(
    uuid: UUID,
) : EntityId(uuid)

/**
 * One placement slot of a service/environment pair: a machine the pair runs on, and the part that
 * machine plays. A slot outlives a rollout, so it is what the machine and its wireguard identity
 * belong to.
 */
class ServiceEnvironmentServerId(
    uuid: UUID,
) : EntityId(uuid)

class ServerTypeId(
    uuid: UUID,
) : EntityId(uuid)

class ServerId(
    uuid: UUID,
) : EntityId(uuid)

class ProviderId(
    uuid: UUID,
) : EntityId(uuid)

class DomainId(
    uuid: UUID,
) : EntityId(uuid)

class DeploymentId(
    uuid: UUID,
) : EntityId(uuid)

/**
 * One rollout of a deployment on one machine. A deployment says what is rolled out and an instance
 * says where it ran, one row per machine.
 */
class DeploymentInstanceId(
    uuid: UUID,
) : EntityId(uuid)

class HealthId(
    uuid: UUID,
) : EntityId(uuid)

class StatusId(
    uuid: UUID,
) : EntityId(uuid)

class ActivityLogId(
    uuid: UUID,
) : EntityId(uuid)

class SecretId(
    uuid: UUID,
) : EntityId(uuid)

class TakeoutId(
    uuid: UUID,
) : EntityId(uuid)

class ArtifactId(
    uuid: UUID,
) : EntityId(uuid)

class ConnectDeviceId(
    uuid: UUID,
) : EntityId(uuid)

/**
 * An entity's id where the kind is not known: what a request path carries, and what the activity
 * log is queried by - it holds entries of every kind, addressed by the id alone.
 */
class AnyEntityId(
    uuid: UUID,
) : EntityId(uuid)
