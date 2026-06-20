package de.solidblocks.cloud.model.providers

import de.solidblocks.cloud.model.entities.NamedEntity
import de.solidblocks.cloud.model.entities.ProviderId
import de.solidblocks.cloud.model.entities.ProviderName

data class ProviderEntity(
    override val id: ProviderId,
    override val name: ProviderName,
    val type: String,
) : NamedEntity<ProviderId, ProviderName>
