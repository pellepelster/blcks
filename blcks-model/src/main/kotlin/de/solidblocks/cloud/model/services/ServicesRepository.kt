package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.configuration.ConfigurationRepository
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ServicesRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
    val configurationRepository: ConfigurationRepository,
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
            writeConfiguration(id, configuration)
        } else {
            configurationRepository.setValue(id)
        }

        return checkNotNull(get(id, permissions)) {
            "created service ${id.uuid} is not visible with the given permissions"
        }
    }

    private fun writeConfiguration(
        id: ServiceId,
        configuration: Map<String, Any>,
    ) = configurationRepository.setValue(CONFIGURATION, id, configuration)

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = list(permissions, filter, limit, showDeleted = false)

    fun list(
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
                .on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID))
                .leftJoin(entityHealthRepository.latestHealth)
                .on(SERVICES.ID.eq(entityHealthRepository.latestHealthEntity()))
                .leftJoin(entityStatusRepository.latestStatus)
                .on(SERVICES.ID.eq(entityStatusRepository.latestStatusEntity())),
        ).where(
            (if (showDeleted) DSL.noCondition() else SERVICES.DELETED.isNull)
                .and(filter)
                .and(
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
            it.toServiceEntity(entityHealthRepository, entityStatusRepository)
        }

    override fun get(
        name: ServiceName,
        permissions: ResourcePermissions,
    ) = get(name, permissions, showDeleted = false)

    fun get(
        name: ServiceName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ) = list(permissions, SERVICES.NAME.eq(name.name), null, showDeleted = showDeleted).singleByName(name)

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

    fun getConfiguration(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Map<String, Any>? {
        if (get(id, permissions) == null) {
            return null
        }

        val value = configurationRepository.latestMap(CONFIGURATION, id) ?: return emptyMap()

        @Suppress("UNCHECKED_CAST")
        return value as Map<String, Any>
    }

    /** The stored configuration versions of the service, oldest first, or null when [id] is not visible. */
    fun listConfigurationVersions(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): List<ConfigurationRepository.Version>? {
        get(id, permissions) ?: return null
        return configurationRepository.listVersions(CONFIGURATION, id)
    }

    data class UpdateResult(
        val service: ServiceEntity,
        /** Version of the configuration this update wrote; null when none was provided. */
        val configurationVersion: Int?,
    )

    /**
     * Updates a service in place: when [configuration] is provided, stores a new (config-versioned)
     * configuration for it. The name is immutable - it is set on create only. Returns the updated
     * service with the written configuration version, or null when [id] is not a current service.
     */
    @Transactional
    fun update(
        id: ServiceId,
        configuration: Map<String, Any>?,
        permissions: ResourcePermissions,
    ): UpdateResult? {
        get(id, permissions) ?: return null

        dsl
            .update(SERVICES)
            .set(SERVICES.UPDATED, modelNow())
            .where(SERVICES.ID.eq(id.uuid))
            .execute()

        val configurationVersion = configuration?.let { writeConfiguration(id, it) }

        return get(id, permissions)?.let { UpdateResult(it, configurationVersion) }
    }

    /**
     * Soft-deletes the service. Throws when it still has an active deployment - deployments
     * reference their service, so deleting it would orphan the active deployment. Callers
     * (see `ServiceService.delete`) validate first for a user-facing error; this is the
     * permission-independent safety net.
     */
    @Transactional
    fun markDeleted(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Boolean {
        get(id, permissions) ?: return false

        check(
            !dsl.fetchExists(
                DEPLOYMENTS,
                DEPLOYMENTS.SERVICE.eq(id.uuid).and(DEPLOYMENTS.SUPERSEDED_BY.isNull),
            ),
        ) {
            "service ${id.uuid} cannot be deleted because it still has an active deployment"
        }

        return dsl
            .update(SERVICES)
            .set(SERVICES.DELETED, modelNow())
            .where(SERVICES.ID.eq(id.uuid))
            .execute() == 1
    }

    companion object {
        const val CONFIGURATION = "configuration"
    }
}
