package de.solidblocks.cloud.model.providers

import de.solidblocks.base.entities.NamedEntity
import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS

data class ProviderEntity(
    override val id: ProviderId,
    override val name: ProviderName,
    val type: String,
    /**
     * What the console shows next to the name, in the words a tenant understands. Null when the
     * operator registered the provider without one, which is allowed: the name labels the
     * provider on its own. Never blank - the write path stores a blank one as null.
     */
    val description: String? = null,
) : NamedEntity<ProviderId, ProviderName> {
    override fun logText() = "provider '${name.name}'"
}

fun org.jooq.Record.toProviderEntity(): ProviderEntity =
    ProviderEntity(
        id = ProviderId(get(PROVIDERS.ID)!!),
        name = ProviderName(get(PROVIDERS.NAME)!!),
        type = get(PROVIDERS.TYPE)!!,
        description = get(PROVIDERS.DESCRIPTION),
    )
