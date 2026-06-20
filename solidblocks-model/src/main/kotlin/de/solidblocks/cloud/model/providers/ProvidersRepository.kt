package de.solidblocks.cloud.model.providers

import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.ProviderId
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Providers are a global catalog (not tenant-scoped), so lookups ignore the
 * [ResourcePermissions] tenant conditions the other named repositories apply and
 * every caller sees the same set. The permissions parameter is kept to satisfy
 * the [BaseNamedRepository] contract.
 */
@Repository
class ProvidersRepository(
    dsl: DSLContext,
) : BaseNamedRepository<ProviderEntity, ProviderId, ProviderName>(dsl) {
    @Transactional
    fun create(
        name: String,
        type: String,
        permissions: ResourcePermissions,
    ): ProviderEntity {
        EntityName.requireValid(name)

        val id = ProviderId(newId())

        dsl
            .insertInto(PROVIDERS)
            .columns(
                PROVIDERS.ID,
                PROVIDERS.NAME,
                PROVIDERS.TYPE,
                PROVIDERS.CREATED,
            ).values(id.uuid, name, type, modelNow())
            .execute()

        return get(id, permissions)!!
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
    ) = dsl
        .selectFrom(PROVIDERS)
        .where(
            if (showDeleted) {
                DSL.noCondition()
            } else {
                PROVIDERS.DELETED.isNull
            }.and(filter),
        ).orderBy(PROVIDERS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            ProviderEntity(
                id = ProviderId(it.get(PROVIDERS.ID)!!),
                name = ProviderName(it.get(PROVIDERS.NAME)!!),
                type = it.get(PROVIDERS.TYPE)!!,
            )
        }

    // Provider names are globally unique (idx_providers_name), so singleOrNull never
    // sees ambiguity.
    override fun get(
        name: ProviderName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ) = list(permissions, PROVIDERS.NAME.eq(name.name), showDeleted = showDeleted).singleOrNull()

    override fun get(
        id: ProviderId,
        permissions: ResourcePermissions,
    ) = list(permissions, PROVIDERS.ID.eq(id.uuid)).singleOrNull()
}
