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

/**
 * Providers are a global catalog rather than tenant-scoped, so a lookup ignores the
 * [ResourcePermissions] tenant conditions and every caller sees the same set. The permissions
 * parameter satisfies the [BaseNamedRepository] contract.
 */
@Repository
class ProvidersRepository(
    dsl: DSLContext,
) : BaseNamedRepository<ProviderEntity, ProviderId, ProviderName>(dsl) {
    /**
     * [description] is optional and comes last so that a caller with nothing to say about the
     * provider needs no argument for it. A blank one is stored as null, so absent and blank are
     * one state for every reader.
     */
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

    // Provider names are globally unique (idx_providers_name), so singleOrNull never
    // sees ambiguity.
    override fun get(
        name: ProviderName,
        permissions: ResourcePermissions,
    ) = list(permissions, PROVIDERS.NAME.eq(name.name)).singleOrNull()

    override fun get(
        id: ProviderId,
        permissions: ResourcePermissions,
    ) = list(permissions, PROVIDERS.ID.eq(id.uuid)).singleOrNull()
}
