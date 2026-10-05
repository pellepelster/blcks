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

class AnyEntityId(
    uuid: UUID,
) : EntityId(uuid)
