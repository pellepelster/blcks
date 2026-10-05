package de.solidblocks.cloud.model.providers

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ProvidersRepository(
    dsl: DSLContext,
) : BaseNamedRepository<ProviderEntity, ProviderId, ProviderName>(dsl) {
    @Transactional
    fun create(
        name: String,
        type: String,
        permissions: ResourcePermissions,
        description: String? = null,
    ): ProviderEntity {
        EntityName.requireValid(name)

        val id = ProviderId(newId())

        dsl
            .insertInto(PROVIDERS)
            .columns(
                PROVIDERS.ID,
                PROVIDERS.NAME,
                PROVIDERS.TYPE,
                PROVIDERS.DESCRIPTION,
                PROVIDERS.CREATED,
            ).values(id.uuid, name, type, description?.takeIf { it.isNotBlank() }, modelNow())
            .execute()

        return checkNotNull(get(id, permissions)) {
            "created provider ${id.uuid} is not visible with the given permissions"
        }
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(PROVIDERS)
        .where(
            DSL.noCondition().and(filter),
        ).orderBy(PROVIDERS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map { it.toProviderEntity() }

    override fun get(
        name: ProviderName,
        permissions: ResourcePermissions,
    ) = list(permissions, PROVIDERS.NAME.eq(name.name)).singleOrNull()

    override fun get(
        id: ProviderId,
        permissions: ResourcePermissions,
    ) = list(permissions, PROVIDERS.ID.eq(id.uuid)).singleOrNull()
}
