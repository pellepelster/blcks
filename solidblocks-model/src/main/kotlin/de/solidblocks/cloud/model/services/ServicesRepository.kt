package de.solidblocks.cloud.model.services

import com.fasterxml.jackson.core.type.TypeReference
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.configuration.ConfigurationRepository
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINK_VARIABLES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.utils.blcksObjectMapper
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
                SERVICES.VERSION,
                SERVICES.SUPERSEDED_BY,
            ).values(id.uuid, newResourceId(), name, type, modelNow(), resourceGroup.uuid, 1, null)
            .execute()

        if (configuration != null) {
            configurationRepository.setValue(id, CONFIGURATION, blcksObjectMapper().writeValueAsString(configuration))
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
    ) = listInternal(permissions, filter, limit, showDeleted, showSuperseded = false)

    private fun listInternal(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
        showSuperseded: Boolean,
    ) = dsl
        .selectFrom(
            SERVICES
                .leftJoin(RESOURCE_GROUPS)
                .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                .leftJoin(TENANTS)
                .on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID)),
        ).where(
            (if (showDeleted) DSL.noCondition() else SERVICES.DELETED.isNull)
                .and(if (showSuperseded) DSL.noCondition() else SERVICES.SUPERSEDED_BY.isNull)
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
            it.toServiceEntity(resourceGroupsRepository, entityHealthRepository, permissions)
        }.toList()
        .let(::attachLinks)

    /** Attaches each service's linked-service references and their imported variables in batched queries (no N+1). */
    private fun attachLinks(services: List<ServiceEntity>): List<ServiceEntity> {
        if (services.isEmpty()) {
            return services
        }

        val linkRows =
            dsl
                .select(SERVICE_LINKS.ID, SERVICE_LINKS.SERVICE, SERVICES.ID, SERVICES.NAME, SERVICES.RESOURCE_ID, SERVICES.TYPE)
                .from(SERVICE_LINKS)
                .join(SERVICES)
                .on(SERVICE_LINKS.LINKED_SERVICE.eq(SERVICES.ID))
                .where(SERVICE_LINKS.SERVICE.`in`(services.map { it.id.uuid }))
                .orderBy(SERVICES.NAME.asc())
                .fetch()

        val variablesByLink = linkVariables(linkRows.map { it.get(SERVICE_LINKS.ID)!! })

        val referencesBySource =
            linkRows.groupBy({ ServiceId(it.get(SERVICE_LINKS.SERVICE)!!) }) {
                it.toServiceEntityReference().copy(variables = variablesByLink[it.get(SERVICE_LINKS.ID)!!] ?: emptyList())
            }

        return services.map { it.copy(links = referencesBySource[it.id] ?: emptyList()) }
    }

    private fun linkVariables(linkIds: List<java.util.UUID>): Map<java.util.UUID, List<ServiceLinkVariable>> {
        if (linkIds.isEmpty()) {
            return emptyMap()
        }
        return dsl
            .select(SERVICE_LINK_VARIABLES.LINK, SERVICE_LINK_VARIABLES.NAME, SERVICE_LINK_VARIABLES.ALIAS)
            .from(SERVICE_LINK_VARIABLES)
            .where(SERVICE_LINK_VARIABLES.LINK.`in`(linkIds))
            .orderBy(SERVICE_LINK_VARIABLES.NAME.asc())
            .fetch()
            .groupBy({ it.get(SERVICE_LINK_VARIABLES.LINK)!! }) {
                ServiceLinkVariable(it.get(SERVICE_LINK_VARIABLES.NAME)!!, it.get(SERVICE_LINK_VARIABLES.ALIAS))
            }
    }

    /** Non-deleted, permission-visible services that link to [id] (the reverse of [linkedServiceIds]). */
    fun servicesLinkingTo(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> =
        list(
            permissions,
            SERVICES.ID.`in`(
                DSL
                    .select(SERVICE_LINKS.SERVICE)
                    .from(SERVICE_LINKS)
                    .where(SERVICE_LINKS.LINKED_SERVICE.eq(id.uuid)),
            ),
        )

    /** Ids of the services [id] links to; cheap id-only lookup used for cycle detection. */
    fun linkedServiceIds(id: ServiceId): List<ServiceId> =
        dsl
            .select(SERVICE_LINKS.LINKED_SERVICE)
            .from(SERVICE_LINKS)
            .where(SERVICE_LINKS.SERVICE.eq(id.uuid))
            .fetch()
            .map { ServiceId(it.get(SERVICE_LINKS.LINKED_SERVICE)!!) }

    /** The links [id] declares, each with its imported variables. */
    fun links(id: ServiceId): List<ServiceLink> {
        val linkRows =
            dsl
                .select(SERVICE_LINKS.ID, SERVICE_LINKS.LINKED_SERVICE)
                .from(SERVICE_LINKS)
                .where(SERVICE_LINKS.SERVICE.eq(id.uuid))
                .fetch()
        val variablesByLink = linkVariables(linkRows.map { it.get(SERVICE_LINKS.ID)!! })
        return linkRows.map {
            ServiceLink(
                ServiceId(it.get(SERVICE_LINKS.LINKED_SERVICE)!!),
                variablesByLink[it.get(SERVICE_LINKS.ID)!!] ?: emptyList(),
            )
        }
    }

    /** Replaces the set of links [id] declares, including each link's imported variables. Callers validate first. */
    @Transactional
    fun setLinks(
        id: ServiceId,
        links: List<ServiceLink>,
    ) {
        dsl
            .deleteFrom(SERVICE_LINK_VARIABLES)
            .where(
                SERVICE_LINK_VARIABLES.LINK.`in`(
                    DSL.select(SERVICE_LINKS.ID).from(SERVICE_LINKS).where(SERVICE_LINKS.SERVICE.eq(id.uuid)),
                ),
            ).execute()
        dsl.deleteFrom(SERVICE_LINKS).where(SERVICE_LINKS.SERVICE.eq(id.uuid)).execute()
        links.distinctBy { it.target }.forEach { link ->
            val linkId = newId()
            dsl
                .insertInto(SERVICE_LINKS)
                .columns(SERVICE_LINKS.ID, SERVICE_LINKS.SERVICE, SERVICE_LINKS.LINKED_SERVICE)
                .values(linkId, id.uuid, link.target.uuid)
                .execute()
            link.variables.distinctBy { it.name }.forEach { variable ->
                dsl
                    .insertInto(SERVICE_LINK_VARIABLES)
                    .columns(
                        SERVICE_LINK_VARIABLES.ID,
                        SERVICE_LINK_VARIABLES.LINK,
                        SERVICE_LINK_VARIABLES.NAME,
                        SERVICE_LINK_VARIABLES.ALIAS,
                    ).values(newId(), linkId, variable.name, variable.alias)
                    .execute()
            }
        }
    }

    override fun get(
        name: ServiceName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ) = list(permissions, SERVICES.NAME.eq(name.name), showDeleted = showDeleted).singleByName(name)

    override fun get(
        id: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.ID.eq(id.uuid)).singleOrNull()

    /**
     * Loads a service by id regardless of whether it has been superseded by a newer version. Used to
     * resolve the exact service version a deployment was pinned to, which [get] hides once a newer
     * version exists.
     */
    fun getIncludingSuperseded(
        id: ServiceId,
        permissions: ResourcePermissions,
    ) = listInternal(
        permissions,
        SERVICES.ID.eq(id.uuid),
        null,
        showDeleted = false,
        showSuperseded = true,
    ).singleOrNull()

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

        val value = configurationRepository.latestValue(CONFIGURATION, id) ?: return emptyMap()
        return blcksObjectMapper().readValue(value, object : TypeReference<Map<String, Any>>() {})
    }

    @Transactional
    fun update(
        id: ServiceId,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity? = update(id, name, null, permissions)

    /**
     * Updating a service is append-only: a new version row is inserted (version + 1), the new row's
     * links and wizard configuration are snapshotted from the current row, and the current row is
     * superseded by the new one. [get]/[list] then only see the new version. The previous row keeps
     * its own links/config snapshot intact so deployments pinned to it still resolve. Returns the new
     * version, or null when [id] is not a current service.
     */
    @Transactional
    fun update(
        id: ServiceId,
        name: String,
        configuration: Map<String, Any>?,
        permissions: ResourcePermissions,
    ): ServiceEntity? {
        EntityName.requireValid(name)

        val existing = get(id, permissions) ?: return null
        val newId = ServiceId(newId())

        // The new row is parked as "superseded by the old row" so it is not counted as current while
        // the old row still is, otherwise the partial unique index on (resource_group, name) would
        // see two current rows with the same name. The current pointer is moved over at the end.
        dsl
            .insertInto(SERVICES)
            .columns(
                SERVICES.ID,
                SERVICES.RESOURCE_ID,
                SERVICES.NAME,
                SERVICES.TYPE,
                SERVICES.CREATED,
                SERVICES.RESOURCE_GROUP,
                SERVICES.VERSION,
                SERVICES.SUPERSEDED_BY,
            ).values(
                newId.uuid,
                newResourceId(),
                name,
                existing.type,
                modelNow(),
                existing.resourceGroup.id.uuid,
                existing.version + 1,
                id.uuid,
            ).execute()

        setLinks(newId, links(id))

        val configurationJson =
            configuration?.let { blcksObjectMapper().writeValueAsString(it) }
                ?: configurationRepository.latestValue(CONFIGURATION, id)
        if (configurationJson != null) {
            configurationRepository.setValue(newId, CONFIGURATION, configurationJson)
        } else {
            configurationRepository.setValue(newId)
        }

        dsl
            .update(SERVICES)
            .set(SERVICES.SUPERSEDED_BY, newId.uuid)
            .where(SERVICES.ID.eq(id.uuid))
            .execute()
        dsl
            .update(SERVICES)
            .set(SERVICES.SUPERSEDED_BY, null as java.util.UUID?)
            .where(SERVICES.ID.eq(newId.uuid))
            .execute()

        return get(newId, permissions)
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
        const val CONFIGURATION = "configuration"
    }
}
