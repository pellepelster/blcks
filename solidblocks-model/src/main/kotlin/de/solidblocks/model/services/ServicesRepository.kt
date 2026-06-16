package de.solidblocks.model.services

import com.fasterxml.jackson.core.type.TypeReference
import de.solidblocks.model.BaseNamedRepository
import de.solidblocks.model.ModelConstants.modelNow
import de.solidblocks.model.ModelConstants.newId
import de.solidblocks.model.ModelConstants.newResourceId
import de.solidblocks.model.configuration.ConfigurationRepository
import de.solidblocks.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.model.db.tables.references.SERVICES
import de.solidblocks.model.db.tables.references.TENANTS
import de.solidblocks.model.entities.EntityName
import de.solidblocks.model.entities.ResourceGroupId
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.entities.ServiceName
import de.solidblocks.model.entities.TenantId
import de.solidblocks.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.status.EntityHealthRepository
import de.solidblocks.model.utils.blcksObjectMapper
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ServicesRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val configurationRepository: ConfigurationRepository,
    val resourceGroupsRepository: ResourceGroupsRepository,
) : BaseNamedRepository<ServiceEntity, ServiceId, ServiceName>(dsl) {
    @Transactional
    fun create(
        resourceGroup: ResourceGroupId,
        name: String,
        type: String,
        permissions: ResourcePermissions,
        configuration: Map<String, Any>? = null,
    ): ServiceEntity {
        EntityName.requireValid(name)

        val id = ServiceId(newId())

        dsl
            .insertInto(SERVICES)
            .columns(
                SERVICES.ID,
                SERVICES.RESOURCE_ID,
                SERVICES.NAME,
                SERVICES.TYPE,
                SERVICES.CREATED,
                SERVICES.RESOURCE_GROUP,
            ).values(id.uuid, newResourceId(), name, type, modelNow(), resourceGroup.uuid)
            .execute()

        if (configuration != null) {
            configurationRepository.setValue(id, WIZARD_CONFIGURATION, blcksObjectMapper().writeValueAsString(configuration))
        } else {
            configurationRepository.setValue(id)
        }

        return get(id, permissions)!!
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
    ) = dsl
        .selectFrom(
            SERVICES
                .leftJoin(RESOURCE_GROUPS)
                .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                .leftJoin(TENANTS)
                .on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID)),
        ).where(
            if (showDeleted) {
                DSL.noCondition()
            } else {
                SERVICES.DELETED.isNull
            }.and(filter).and(
                createPermissionConditions(
                    permissions.permissions,
                    tenants = TENANTS,
                    resourceGroups = RESOURCE_GROUPS,
                ),
            ),
        ).orderBy(SERVICES.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            it.toServiceEntity(resourceGroupsRepository, entityHealthRepository, permissions)
        }.toList()

    override fun get(
        name: ServiceName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ) = list(permissions, SERVICES.NAME.eq(name.name), showDeleted = showDeleted).singleByName(name)

    override fun get(
        id: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.ID.eq(id.uuid)).singleOrNull()

    fun list(
        id: ResourceGroupId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.RESOURCE_GROUP.eq(id.uuid))

    fun list(
        id: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, TENANTS.ID.eq(id.uuid))

    fun list(
        id: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.ID.eq(id.uuid))

    fun getConfiguration(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Map<String, Any>? {
        if (get(id, permissions) == null) {
            return null
        }

        val value = configurationRepository.latestValue(WIZARD_CONFIGURATION, id) ?: return emptyMap()
        return blcksObjectMapper().readValue(value, object : TypeReference<Map<String, Any>>() {})
    }

    @Transactional
    fun update(
        id: ServiceId,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity? = update(id, name, null, permissions)

    @Transactional
    fun update(
        id: ServiceId,
        name: String,
        configuration: Map<String, Any>?,
        permissions: ResourcePermissions,
    ): ServiceEntity? {
        EntityName.requireValid(name)

        if (get(id, permissions) == null) {
            return null
        }

        dsl
            .update(SERVICES)
            .set(SERVICES.NAME, name)
            .where(SERVICES.ID.eq(id.uuid))
            .execute()

        if (configuration != null) {
            configurationRepository.setValue(id, WIZARD_CONFIGURATION, blcksObjectMapper().writeValueAsString(configuration))
        }

        return get(id, permissions)
    }

    fun markDeleted(
        id: ServiceId,
        permissions: ResourcePermissions,
    ) = if (get(id, permissions) == null) {
        false
    } else {
        dsl
            .update(SERVICES)
            .set(SERVICES.DELETED, modelNow())
            .where(SERVICES.ID.eq(id.uuid))
            .execute() == 1
    }

    companion object {
        const val WIZARD_CONFIGURATION = "wizard"
    }
}
