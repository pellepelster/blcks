package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.entities.NamedEntity
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.UserId
import de.solidblocks.cloud.model.entities.UserName
import de.solidblocks.cloud.model.entities.UserResourceId
import java.time.Instant

data class User(
    override val id: UserId,
    override val name: UserName,
    val resourceId: UserResourceId,
    val keycloakSub: String,
    val tenant: TenantId,
    val created: Instant,
) : NamedEntity<UserId, UserName>
