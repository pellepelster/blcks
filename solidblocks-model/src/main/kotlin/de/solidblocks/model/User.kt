package de.solidblocks.model

import de.solidblocks.model.entities.NamedEntity
import de.solidblocks.model.entities.TenantId
import de.solidblocks.model.entities.UserId
import de.solidblocks.model.entities.UserName

data class User(
    override val id: UserId,
    override val name: UserName,
    val keycloakSub: String,
    val tenant: TenantId,
) : NamedEntity<UserId, UserName>
