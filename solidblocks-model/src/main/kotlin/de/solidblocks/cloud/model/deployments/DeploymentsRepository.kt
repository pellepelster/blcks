package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.ResourceEntityBreadcrumb
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.environments.EnvironmentEntityBreadcrumb
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantEntityBreadcrumb
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.jooq.impl.DSL.count
import org.jooq.impl.DSL.max
import org.jooq.impl.DSL.select
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.ZoneOffset

@Repository
class DeploymentsRepository(
    dsl: DSLContext,
    val servicesRepository: ServicesRepository,
    val healthRepository: EntityHealthRepository,
    val statusRepository: EntityStatusRepository,
) : BaseRepository<DeploymentEntity, DeploymentId>(dsl) {
    @Transactional
    fun create(
        service: ServiceId,
        serviceVersion: Int,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity {
        val id = DeploymentId(newId())

        dsl
            .insertInto(DEPLOYMENTS)
            .columns(
                DEPLOYMENTS.ID,
                DEPLOYMENTS.RESOURCE_ID,
                DEPLOYMENTS.SERVICE_VERSION,
                DEPLOYMENTS.SERVICE,
                DEPLOYMENTS.ENVIRONMENT,
                DEPLOYMENTS.CREATED,
                DEPLOYMENTS.SUPERSEDED_BY,
            ).values(
                id.uuid,
                newResourceId(),
                serviceVersion,
                service.uuid,
                environment.uuid,
                modelNow(),
                null,
            ).execute()

        dsl
            .update(DEPLOYMENTS)
            .set(DEPLOYMENTS.SUPERSEDED_BY, id.uuid)
            .where(
                DEPLOYMENTS.ID
                    .notEqual(id.uuid)
                    .and(DEPLOYMENTS.SERVICE.eq(service.uuid))
                    .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                    .and(DEPLOYMENTS.SUPERSEDED_BY.isNull),
            ).execute()

        return get(id, permissions)!!
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
    ): List<DeploymentEntity> {
        val superseded = DEPLOYMENTS.`as`("superseded")

        return dsl
            .selectFrom(
                DEPLOYMENTS
                    .join(SERVICES)
                    .on(DEPLOYMENTS.SERVICE.eq(SERVICES.ID))
                    .join(RESOURCE_GROUPS)
                    .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                    .join(ENVIRONMENTS)
                    .on(DEPLOYMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
                    .join(TENANTS)
                    .on(ENVIRONMENTS.TENANT.eq(TENANTS.ID))
                    .leftJoin(superseded)
                    .on(DEPLOYMENTS.SUPERSEDED_BY.eq(superseded.ID)),
            ).where(
                if (showDeleted) {
                    DSL.noCondition()
                } else {
                    DEPLOYMENTS.DELETED.isNull
                }.and(filter).and(
                    createPermissionConditions(
                        permissions.permissions,
                        tenants = TENANTS,
                        resourceGroups = RESOURCE_GROUPS,
                        environments = ENVIRONMENTS,
                    ),
                ),
            ).orderBy(DEPLOYMENTS.CREATED.asc())
            .apply {
                limit?.let { this.limit(it) }
            }.fetch()
            .map {
                DeploymentEntity(
                    id = DeploymentId(it.get(DEPLOYMENTS.ID)!!),
                    health = healthRepository.latestWithDefault(it.get(DEPLOYMENTS.ID)!!),
                    status = statusRepository.latest(it.get(DEPLOYMENTS.ID)!!)?.status,
                    resourceId = DeploymentResourceId(it.get(DEPLOYMENTS.RESOURCE_ID)!!),
                    service = servicesRepository.getIncludingSuperseded(ServiceId(it.get(DEPLOYMENTS.SERVICE)!!), permissions)!!,
                    created = it.get(DEPLOYMENTS.CREATED)!!.toInstant(ZoneOffset.UTC),
                    serviceConfigurationVersion = it.get(DEPLOYMENTS.SERVICE_VERSION)!!,
                    supersededBy =
                        it.get(superseded.ID)?.let { _ ->
                            ResourceEntityBreadcrumb(
                                DeploymentId(it.get(superseded.ID)!!),
                                DeploymentResourceId(it.get(superseded.RESOURCE_ID)!!),
                            )
                        },
                    version = it.get(DEPLOYMENTS.SERVICE_VERSION)!!,
                    environment =
                        EnvironmentEntityBreadcrumb(
                            EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                            EnvironmentResourceId(it.get(ENVIRONMENTS.RESOURCE_ID)!!),
                            EnvironmentName(it.get(ENVIRONMENTS.NAME)!!),
                            it.get(ENVIRONMENTS.PUBLIC_DEFAULT)!!,
                            TenantEntityBreadcrumb(
                                TenantId(it.get(TENANTS.ID)!!),
                                TenantResourceId(it.get(TENANTS.RESOURCE_ID)!!),
                                TenantName(it.get(TENANTS.NAME)!!),
                            ),
                        ),
                )
            }
    }

    override fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = list(permissions, DEPLOYMENTS.ID.eq(id.uuid), null).singleOrNull()

    fun get(
        id: DeploymentResourceId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = list(permissions, DEPLOYMENTS.RESOURCE_ID.eq(id.id), null).singleOrNull()

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, DEPLOYMENTS.SERVICE.eq(service.uuid))

    fun runningDeployments(
        service: ServiceId,
        environment: EnvironmentId,
    ): Int {
        val latestEntityStatusIds =
            select(ENTITY_STATUS.ENTITY, max(ENTITY_STATUS.TIMESTAMP).`as`(ENTITY_STATUS.TIMESTAMP))
                .from(ENTITY_STATUS)
                .groupBy(ENTITY_STATUS.ENTITY)

        val latestEntityStatus =
            dsl
                .select(ENTITY_STATUS.ENTITY, ENTITY_STATUS.STATUS)
                .from(ENTITY_STATUS)
                .innerJoin(latestEntityStatusIds)
                .on(
                    ENTITY_STATUS.ENTITY
                        .eq(latestEntityStatusIds.field(ENTITY_STATUS.ENTITY))
                        .and(ENTITY_STATUS.TIMESTAMP.eq(latestEntityStatusIds.field(ENTITY_STATUS.TIMESTAMP))),
                ).asTable("latestEntityStatus")

        return dsl
            .select(count())
            .from(
                DEPLOYMENTS
                    .leftJoin(latestEntityStatus)
                    .on(DEPLOYMENTS.ID.eq(latestEntityStatus.field(ENTITY_STATUS.ENTITY))),
            ).where(
                DEPLOYMENTS.SERVICE.eq(service.uuid).and(
                    DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid).and(
                        latestEntityStatus
                            .field(ENTITY_STATUS.STATUS)!!
                            .`in`(EntityStatus.applyPending.name, EntityStatus.applyRunning.name),
                    ),
                ),
            ).fetchSingle()
            .component1()
    }

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(permissions, DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))

    fun listActive(
        environment: EnvironmentId?,
        service: ServiceId?,
        serviceVersion: Int?,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        DEPLOYMENTS.DELETED.isNull
            .and(DEPLOYMENTS.SUPERSEDED_BY.isNull)
            .and(
                if (service == null) DSL.noCondition() else DEPLOYMENTS.SERVICE.eq(service.uuid),
            ).and(
                if (environment == null) DSL.noCondition() else DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid),
            ).and(
                if (serviceVersion == null) DSL.noCondition() else DEPLOYMENTS.SERVICE_VERSION.eq(serviceVersion),
            ),
    )

    fun activeDeployment(
        environment: EnvironmentId,
        service: ServiceId,
        serviceVersion: Int,
        permissions: ResourcePermissions,
    ) = listActive(environment, service, serviceVersion, permissions).singleOrNull()

    fun activeDeployment(
        environment: EnvironmentId,
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = listActive(environment, service, null, permissions).singleOrNull()

    fun activeDeployments(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = listActive(environment, null, null, permissions)

    fun activeDeployments(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = listActive(null, service, null, permissions)

    fun activeDeployments(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        DEPLOYMENTS.SUPERSEDED_BY
            .isNull()
            .and(DEPLOYMENTS.DELETED.isNull)
            .and(TENANTS.ID.eq(tenant.uuid)),
    )

    fun activeDeployments() =
        list(
            adminPermissions(),
            DEPLOYMENTS.SUPERSEDED_BY.isNull().and(DEPLOYMENTS.DELETED.isNull),
        )

    fun hasActiveDeployment(
        environment: EnvironmentId,
        service: ServiceId,
        serviceVersion: Int,
        permissions: ResourcePermissions,
    ) = activeDeployment(environment, service, serviceVersion, permissions) != null

    fun isActive(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        DEPLOYMENTS.SUPERSEDED_BY
            .isNull()
            .and(DEPLOYMENTS.DELETED.isNull)
            .and(DEPLOYMENTS.ID.eq(deployment.uuid)),
    ).isNotEmpty()

    fun previousDeployment(id: DeploymentId): DeploymentEntity? =
        list(adminPermissions(), DEPLOYMENTS.SUPERSEDED_BY.eq(id.uuid)).singleOrNull()
}
