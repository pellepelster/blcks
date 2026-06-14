package de.solidblocks.model.entities

import java.util.UUID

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

class DeploymentId(
    uuid: UUID,
) : EntityId(uuid)

class HealthId(
    uuid: UUID,
) : EntityId(uuid)

class StatusId(
    uuid: UUID,
) : EntityId(uuid)
