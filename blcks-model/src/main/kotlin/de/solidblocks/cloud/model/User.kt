package de.solidblocks.cloud.model

import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.UserId
import de.solidblocks.base.entities.UserName
import de.solidblocks.base.entities.UserResourceId
import java.time.Instant

data class User(
    override val id: UserId,
    override val name: UserName,
    override val resourceId: UserResourceId,
    val keycloakSub: String,
    val tenant: TenantId,
    val created: Instant,
) : NamedResourceEntity<UserId, UserResourceId, UserName> {
    override fun logText() = "user '${name.name}'"
}
