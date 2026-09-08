package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentResourceId
import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * The service/environment pairs, and the scope of everything a pair owns.
 *
 * [create] is called by the first deployment of the pair, so a pair exists exactly when the service
 * was deployed into that environment once. A missing row means it never was.
 */
@Repository
class ServiceEnvironmentsRepository(
    dsl: DSLContext,
    private val placement: ServiceEnvironmentServersRepository,
) : BaseRepository<ServiceEnvironmentEntity, ServiceEnvironmentId>(dsl) {
    /**
     * Creates the pair, or returns the one that is there. The tenant is the environment's, and
     * `fk_service_environments_service_tenant` holds the service to the same one, so a pair cannot
     * straddle two tenants.
     */
    @Transactional
    fun create(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
        server: ServerId? = null,
    ): ServiceEnvironmentEntity {
        get(service, environment, permissions)?.let { return it }

        val tenant =
            checkNotNull(
                dsl
                    .select(ENVIRONMENTS.TENANT)
                    .from(ENVIRONMENTS)
                    .where(ENVIRONMENTS.ID.eq(environment.uuid))
                    .fetchOne(ENVIRONMENTS.TENANT),
            ) { "environment ${environment.uuid} does not exist" }

        val id = ServiceEnvironmentId(newId())

        dsl
            .insertInto(SERVICE_ENVIRONMENTS)
            .columns(
                SERVICE_ENVIRONMENTS.ID,
                SERVICE_ENVIRONMENTS.RESOURCE_ID,
                SERVICE_ENVIRONMENTS.SERVICE,
                SERVICE_ENVIRONMENTS.ENVIRONMENT,
                SERVICE_ENVIRONMENTS.TENANT,
                SERVICE_ENVIRONMENTS.CREATED,
            ).values(
                id.uuid,
                newResourceId(),
                service.uuid,
                environment.uuid,
                tenant,
                modelNow(),
            ).execute()

        // The machine, when the caller already has one, fills the pair's first slot.
        server?.let { placement.create(id, it) }

        return checkNotNull(get(id, permissions)) {
            "created service environment ${id.uuid} is not visible with the given permissions"
        }
    }

    /**
     * Puts the server a deployment brought into the slot [role]/[index] of the pair, and answers
     * the slot.
     *
     * A slot a machine holds is filled once, because a service stays on the servers it has, so
     * filling one the pair already has is refused, and so is placing a server that belongs to
     * another pair. Both refusals come from the database, so two racing callers cannot both win.
     *
     * A slot whose machine was destroyed is vacant and is taken over rather than made again: the
     * slot keeps its id, and with it the wireguard identity the connect devices of the pair trust.
     */
    @Transactional
    fun addServer(
        id: ServiceEnvironmentId,
        server: ServerId,
        role: String = ServiceEnvironmentServersRepository.DEFAULT_ROLE,
        index: Int = 0,
    ): ServiceEnvironmentServerId {
        val existing = placement.list(id).singleOrNull { it.role == role && it.index == index }
        check(existing == null || existing.vacant) {
            "service environment ${id.uuid} already has a server in slot $role/$index"
        }

        val slot =
            if (existing == null) {
                placement.create(id, server, role, index)
            } else {
                check(placement.replaceServer(existing.id, existing.server.id, server)) {
                    "vacant slot $role/$index of service environment ${id.uuid} took another server first"
                }
                existing.id
            }

        dsl
            .update(SERVICE_ENVIRONMENTS)
            .set(SERVICE_ENVIRONMENTS.UPDATED, modelNow())
            .where(SERVICE_ENVIRONMENTS.ID.eq(id.uuid))
            .execute()

        return slot
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<ServiceEnvironmentEntity> {
        // One tenant for both sides, as in DeploymentsRepository: the composite foreign keys on
        // service_environments.tenant hold the service and the environment to it.
        val joins =
            SERVICE_ENVIRONMENTS
                .join(SERVICES)
                .on(SERVICE_ENVIRONMENTS.SERVICE.eq(SERVICES.ID))
                .join(RESOURCE_GROUPS)
                .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                .join(ENVIRONMENTS)
                .on(SERVICE_ENVIRONMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
                .join(TENANTS)
                .on(SERVICE_ENVIRONMENTS.TENANT.eq(TENANTS.ID))

        val where =
            DSL
                .noCondition()
                .and(filter)
                .and(
                    createPermissionConditions(
                        permissions.permissions,
                        tenants = TENANTS,
                        resourceGroups = RESOURCE_GROUPS,
                        environments = ENVIRONMENTS,
                    ),
                )

        val rows =
            dsl
                .selectFrom(joins)
                .where(where)
                .orderBy(SERVICE_ENVIRONMENTS.CREATED.asc())
                .apply { limit?.let { this.limit(it) } }
                .fetch()

        // The placement of every pair on the page, in one query rather than one for each. Joined
        // in would multiply the row of a pair by its machines, and a pair with two of them would
        // then come back twice.
        val servers =
            placement
                .list(rows.map { ServiceEnvironmentId(it.get(SERVICE_ENVIRONMENTS.ID)!!) })
                .groupBy { it.serviceEnvironment.uuid }

        return rows
            .map {
                ServiceEnvironmentEntity(
                    id = ServiceEnvironmentId(it.get(SERVICE_ENVIRONMENTS.ID)!!),
                    resourceId = ServiceEnvironmentResourceId(it.get(SERVICE_ENVIRONMENTS.RESOURCE_ID)!!),
                    service =
                        ServiceEntityReference(
                            ServiceId(it.get(SERVICES.ID)!!),
                            ServiceResourceId(it.get(SERVICES.RESOURCE_ID)!!),
                            ServiceName(it.get(SERVICES.NAME)!!),
                            it.get(SERVICES.TYPE)!!,
                            it.get(SERVICES.VERSION)!!,
                            ResourceGroupEntityReference(
                                ResourceGroupId(it.get(RESOURCE_GROUPS.ID)!!),
                                ResourceGroupResourceId(it.get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                                ResourceGroupName(it.get(RESOURCE_GROUPS.NAME)!!),
                                it.toTenantEntityReference(),
                            ),
                        ),
                    environment = it.toEnvironmentEntityReference(),
                    servers = servers[it.get(SERVICE_ENVIRONMENTS.ID)!!].orEmpty(),
                    created = it.get(SERVICE_ENVIRONMENTS.CREATED)!!.toInstant(),
                    updated = it.get(SERVICE_ENVIRONMENTS.UPDATED)?.toInstant(),
                )
            }
    }

    override fun get(
        id: ServiceEnvironmentId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? = list(permissions, SERVICE_ENVIRONMENTS.ID.eq(id.uuid), null).singleOrNull()

    /** The pair, or null while the service has never been deployed into that environment. */
    fun get(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? =
        list(
            permissions,
            SERVICE_ENVIRONMENTS.SERVICE
                .eq(service.uuid)
                .and(SERVICE_ENVIRONMENTS.ENVIRONMENT.eq(environment.uuid)),
            null,
        ).singleOrNull()

    /**
     * The pair a server belongs to, or null when it belongs to none. A server fills one slot of one
     * pair (`idx_service_environment_servers_server`), so this is a single row.
     */
    fun getByServer(
        server: ServerId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? = placement.getByServer(server)?.let { get(it.serviceEnvironment, permissions) }

    /** Every environment the service has been deployed into. */
    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<ServiceEnvironmentEntity> = list(permissions, SERVICE_ENVIRONMENTS.SERVICE.eq(service.uuid), null)
}
