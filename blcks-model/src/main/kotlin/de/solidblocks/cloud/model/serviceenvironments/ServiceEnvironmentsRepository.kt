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

@Repository
class ServiceEnvironmentsRepository(
    dsl: DSLContext,
    private val placement: ServiceEnvironmentServersRepository,
) : BaseRepository<ServiceEnvironmentEntity, ServiceEnvironmentId>(dsl) {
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

        server?.let { placement.create(id, it) }

        return checkNotNull(get(id, permissions)) {
            "created service environment ${id.uuid} is not visible with the given permissions"
        }
    }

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

    fun getByServer(
        server: ServerId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? = placement.getByServer(server)?.let { get(it.serviceEnvironment, permissions) }

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<ServiceEnvironmentEntity> = list(permissions, SERVICE_ENVIRONMENTS.SERVICE.eq(service.uuid), null)
}
