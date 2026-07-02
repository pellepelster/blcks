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
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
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

        return get(id, permissions)!!
    }

    private fun writeConfiguration(
        id: ServiceId,
        configuration: Map<String, Any>,
    ) = configurationRepository.setValue(id, CONFIGURATION, blcksObjectMapper().writeValueAsString(configuration))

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
        }.let(::attachLinks)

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
                it.toServiceLink().copy(variables = variablesByLink[it.get(SERVICE_LINKS.ID)!!] ?: emptyList())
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

    /**
     * Replaces the set of links [id] declares, including each link's imported variables.
     * Callers validate first (cycle detection, user-facing errors); self-links and links to
     * missing or soft-deleted services are rejected here as the safety net, mirroring the
     * linked-to check in [markDeleted]. The guards run before the existing links are
     * dropped, so a rejected call leaves them untouched.
     */
    @Transactional
    fun setLinks(
        id: ServiceId,
        links: List<ServiceLink>,
    ) {
        val targets = links.map { it.target }.distinct()
        require(id !in targets) { "service ${id.uuid} cannot link to itself" }
        if (targets.isNotEmpty()) {
            val live =
                dsl.fetchCount(
                    SERVICES,
                    SERVICES.ID.`in`(targets.map { it.uuid }).and(SERVICES.DELETED.isNull),
                )
            check(live == targets.size) {
                "links of service ${id.uuid} may only target existing non-deleted services"
            }
        }

        deleteLinks(id)
        links.distinctBy { it.target }.forEach { insertLink(id, it) }
    }

    private fun deleteLinks(service: ServiceId) {
        dsl
            .deleteFrom(SERVICE_LINK_VARIABLES)
            .where(
                SERVICE_LINK_VARIABLES.LINK.`in`(
                    DSL.select(SERVICE_LINKS.ID).from(SERVICE_LINKS).where(SERVICE_LINKS.SERVICE.eq(service.uuid)),
                ),
            ).execute()
        dsl.deleteFrom(SERVICE_LINKS).where(SERVICE_LINKS.SERVICE.eq(service.uuid)).execute()
    }

    private fun insertLink(
        service: ServiceId,
        link: ServiceLink,
    ) {
        val linkId = newId()
        dsl
            .insertInto(SERVICE_LINKS)
            .columns(SERVICE_LINKS.ID, SERVICE_LINKS.SERVICE, SERVICE_LINKS.LINKED_SERVICE)
            .values(linkId, service.uuid, link.target.uuid)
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

    fun listConfigurationVersions(id: ServiceId): List<ConfigurationRepository.Version> =
        configurationRepository.listVersions(CONFIGURATION, id)

    @Transactional
    fun update(
        id: ServiceId,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity? = update(id, name, null, permissions)

    /**
     * Updates a service in place: renames it and, when [configuration] is provided, stores a new
     * (config-versioned) configuration for it. Links are managed separately via [setLinks]. Returns
     * the updated service, or null when [id] is not a current service.
     */
    @Transactional
    fun update(
        id: ServiceId,
        name: String,
        configuration: Map<String, Any>?,
        permissions: ResourcePermissions,
    ): ServiceEntity? {
        EntityName.requireValid(name)

        get(id, permissions) ?: return null

        dsl
            .update(SERVICES)
            .set(SERVICES.NAME, name)
            .set(SERVICES.UPDATED, modelNow())
            .where(SERVICES.ID.eq(id.uuid))
            .execute()

        if (configuration != null) {
            writeConfiguration(id, configuration)
        }

        return get(id, permissions)
    }

    /**
     * Soft-deletes the service. Throws when another service still links to it — callers
     * (see `ServicesService.delete`) validate first for a user-facing error; this is the
     * permission-independent safety net. The service's own declared links are current
     * wiring, not history, and are removed with it.
     */
    @Transactional
    fun markDeleted(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Boolean {
        get(id, permissions) ?: return false

        check(!dsl.fetchExists(SERVICE_LINKS, SERVICE_LINKS.LINKED_SERVICE.eq(id.uuid))) {
            "service ${id.uuid} cannot be deleted because other services still link to it"
        }

        deleteLinks(id)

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
