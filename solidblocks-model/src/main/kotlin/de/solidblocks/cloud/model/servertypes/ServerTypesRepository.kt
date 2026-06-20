package de.solidblocks.cloud.model.servertypes

import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Server types are a global catalog (not tenant-scoped), so lookups ignore the
 * [ResourcePermissions] tenant conditions the other named repositories apply and
 * every caller sees the same set. The permissions parameter is kept to satisfy
 * the [BaseNamedRepository] contract.
 */
@Repository
class ServerTypesRepository(
    dsl: DSLContext,
) : BaseNamedRepository<ServerTypeEntity, ServerTypeId, ServerTypeName>(dsl) {
    @Transactional
    fun create(
        name: String,
        cpus: Int,
        memory: Long,
        diskSize: Long,
        diskType: DiskType,
        permissions: ResourcePermissions,
    ): ServerTypeEntity {
        EntityName.requireValid(name)

        val id = ServerTypeId(newId())

        dsl
            .insertInto(SERVER_TYPES)
            .columns(
                SERVER_TYPES.ID,
                SERVER_TYPES.NAME,
                SERVER_TYPES.CPUS,
                SERVER_TYPES.MEMORY,
                SERVER_TYPES.DISK_SIZE,
                SERVER_TYPES.DISK_TYPE,
                SERVER_TYPES.CREATED,
            ).values(id.uuid, name, cpus, memory, diskSize, diskType.literal, modelNow())
            .execute()

        return get(id, permissions)!!
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
    ) = dsl
        .selectFrom(SERVER_TYPES)
        .where(
            if (showDeleted) {
                DSL.noCondition()
            } else {
                SERVER_TYPES.DELETED.isNull
            }.and(filter),
        ).orderBy(SERVER_TYPES.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            ServerTypeEntity(
                id = ServerTypeId(it.get(SERVER_TYPES.ID)!!),
                name = ServerTypeName(it.get(SERVER_TYPES.NAME)!!),
                cpus = it.get(SERVER_TYPES.CPUS)!!,
                memory = it.get(SERVER_TYPES.MEMORY)!!,
                diskSize = it.get(SERVER_TYPES.DISK_SIZE)!!,
                diskType = DiskType.fromLiteral(it.get(SERVER_TYPES.DISK_TYPE)!!),
            )
        }

    // Server type names are globally unique (idx_server_types_name), so singleOrNull never
    // sees ambiguity.
    override fun get(
        name: ServerTypeName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ) = list(permissions, SERVER_TYPES.NAME.eq(name.name), showDeleted = showDeleted).singleOrNull()

    override fun get(
        id: ServerTypeId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVER_TYPES.ID.eq(id.uuid)).singleOrNull()
}
