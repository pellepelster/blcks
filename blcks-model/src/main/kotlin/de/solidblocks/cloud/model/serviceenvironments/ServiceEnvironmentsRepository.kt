package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * The service/environment pairs, and with them the scope of everything a pair owns.
 *
 * A pair is not created on demand by whoever needs it: [create] is called by the first deployment
 * of the pair, so a pair exists exactly when the service has been rolled out into that environment
 * at least once. Reads use [get], and a missing row means the pair was never deployed.
 */
@Repository
class ServiceEnvironmentsRepository(
    dsl: DSLContext,
) : BaseRepository<ServiceEnvironmentEntity, ServiceEnvironmentId>(dsl) {
    /**
     * Creates the pair, or returns the one that is already there. The tenant is the environment's;
     * `fk_service_environments_service_tenant` then holds the service to the same one, so a pair
     * can never straddle two tenants - the same rule deployments follow.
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
                SERVICE_ENVIRONMENTS.SERVER,
                SERVICE_ENVIRONMENTS.CREATED,
            ).values(
                id.uuid,
                newResourceId(),
                service.uuid,
                environment.uuid,
                tenant,
                server?.uuid,
                modelNow(),
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created service environment ${id.uuid} is not visible with the given permissions"
        }
    }

    /**
     * Pins the pair to the machine its first deployment chose. Only ever set once - a service stays
     * on its server in an environment - so a call that would move a pinned pair is refused.
     */
    @Transactional
    fun updateServer(
        id: ServiceEnvironmentId,
        server: ServerId,
    ) {
        val updated =
            dsl
                .update(SERVICE_ENVIRONMENTS)
                .set(SERVICE_ENVIRONMENTS.SERVER, server.uuid)
                .set(SERVICE_ENVIRONMENTS.UPDATED, modelNow())
                .where(SERVICE_ENVIRONMENTS.ID.eq(id.uuid))
                .and(SERVICE_ENVIRONMENTS.SERVER.isNull)
                .execute()

        check(updated == 1) { "service environment ${id.uuid} is already pinned to a server" }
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
                .leftJoin(SERVERS)
                .on(SERVICE_ENVIRONMENTS.SERVER.eq(SERVERS.ID))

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

        return dsl
            .selectFrom(joins)
            .where(where)
            .orderBy(SERVICE_ENVIRONMENTS.CREATED.asc())
            .apply { limit?.let { this.limit(it) } }
            .fetch()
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
                    server =
                        it.get(SERVERS.ID)?.let { serverId ->
                            ServerEntityReference(
                                ServerId(serverId),
                                ServerResourceId(it.get(SERVERS.RESOURCE_ID)!!),
                                ServerName(it.get(SERVERS.NAME)!!),
                            )
                        },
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
     * The pair a machine belongs to. A machine is created for one pair and hosts nothing else
     * (`idx_service_environments_server`), so this is a single row by construction. It is what
     * turns a server-side caller - the wireguard identity is read from one - back into the scope
     * the secret is kept under.
     */
    fun getByServer(
        server: ServerId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? = list(permissions, SERVICE_ENVIRONMENTS.SERVER.eq(server.uuid), null).singleOrNull()

    /** Every environment the service has been deployed into. */
    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<ServiceEnvironmentEntity> = list(permissions, SERVICE_ENVIRONMENTS.SERVICE.eq(service.uuid), null)
}
