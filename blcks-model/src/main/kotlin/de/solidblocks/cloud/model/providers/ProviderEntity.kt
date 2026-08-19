package de.solidblocks.cloud.model.providers

import de.solidblocks.base.entities.NamedEntity
import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS

data class ProviderEntity(
    override val id: ProviderId,
    override val name: ProviderName,
    val type: String,
) : NamedEntity<ProviderId, ProviderName>

fun org.jooq.Record.toProviderEntity(): ProviderEntity =
    ProviderEntity(
        id = ProviderId(get(PROVIDERS.ID)!!),
        name = ProviderName(get(PROVIDERS.NAME)!!),
        type = get(PROVIDERS.TYPE)!!,
    )
