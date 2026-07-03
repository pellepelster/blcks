package de.solidblocks.cloud.model.environments

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.TenantEntityReference
import java.time.Instant

data class EnvironmentEntity(
    override val id: EnvironmentId,
    override val name: EnvironmentName,
    override val resourceId: EnvironmentResourceId,
    val health: HealthEntity,
    val status: StatusEntity,
    val sshPrivateKey: EncryptedSecret,
    val sshPublicKey: String,
    val tenant: TenantEntityReference,
    val publicDefault: Boolean,
    val created: Instant,
) : NamedResourceEntity<EnvironmentId, EnvironmentResourceId, EnvironmentName>

class EnvironmentEntityReference(
    id: EnvironmentId,
    resourceId: EnvironmentResourceId,
    name: EnvironmentName,
    val tenant: TenantEntityReference,
) : NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>(id, resourceId, name)
