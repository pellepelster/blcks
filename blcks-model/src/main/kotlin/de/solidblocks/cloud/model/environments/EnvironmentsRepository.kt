package de.solidblocks.cloud.model.environments

import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class EnvironmentsRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
) : BaseNamedRepository<EnvironmentEntity, EnvironmentId, EnvironmentName>(dsl) {
    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(
            ENVIRONMENTS
                .leftJoin(TENANTS)
                .on(ENVIRONMENTS.TENANT.eq(TENANTS.ID))
                .leftJoin(entityHealthRepository.latestHealth)
                .on(ENVIRONMENTS.ID.eq(entityHealthRepository.latestHealthEntity()))
                .leftJoin(entityStatusRepository.latestStatus)
                .on(ENVIRONMENTS.ID.eq(entityStatusRepository.latestStatusEntity())),
        ).where(
            DSL
                .noCondition()
                .and(filter)
                .and(
                    createPermissionConditions(
                        permissions.permissions,
                        tenants = TENANTS,
                        environments = ENVIRONMENTS,
                    ),
                ),
        ).orderBy(ENVIRONMENTS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            EnvironmentEntity(
                id = EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                resourceId = EnvironmentResourceId(it.get(ENVIRONMENTS.RESOURCE_ID)!!),
                name = EnvironmentName(it.get(ENVIRONMENTS.NAME)!!),
                tenant = it.toTenantEntityReference(),
                publicDefault = it.get(ENVIRONMENTS.PUBLIC_DEFAULT)!!,
                health = entityHealthRepository.toHealthOrDefault(it, it.get(ENVIRONMENTS.ID)!!),
                status = entityStatusRepository.toStatusOrDefault(it, it.get(ENVIRONMENTS.ID)!!, EnvironmentStatus.unknown),
                created = it.get(ENVIRONMENTS.CREATED)!!.toInstant(),
            )
        }

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        EntityName.requireValid(name)

        val id = EnvironmentId(newId())

        if (publicDefault) {
            dsl
                .update(ENVIRONMENTS)
                .set(ENVIRONMENTS.PUBLIC_DEFAULT, false)
                .where(ENVIRONMENTS.TENANT.eq(tenant.uuid).and(ENVIRONMENTS.PUBLIC_DEFAULT.eq(true)))
                .execute()
        }

        dsl
            .insertInto(ENVIRONMENTS)
            .columns(
                ENVIRONMENTS.ID,
                ENVIRONMENTS.RESOURCE_ID,
                ENVIRONMENTS.NAME,
                ENVIRONMENTS.CREATED,
                ENVIRONMENTS.PUBLIC_DEFAULT,
                ENVIRONMENTS.TENANT,
            ).values(
                id.uuid,
                newResourceId(),
                name,
                modelNow(),
                publicDefault,
                tenant.uuid,
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created environment ${id.uuid} is not visible with the given permissions"
        }
    }

    override fun get(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.ID.eq(id.uuid)).singleOrNull()

    override fun get(
        name: EnvironmentName,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.NAME.eq(name.name)).singleByName(name)

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))

    fun get(
        tenant: TenantId,
        name: EnvironmentName,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.NAME.eq(name.name).and(ENVIRONMENTS.TENANT.eq(tenant.uuid))).singleOrNull()

    fun get(
        resourceId: EnvironmentResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.RESOURCE_ID.eq(resourceId.id)).singleOrNull()

    fun hasPublic(permissions: ResourcePermissions) = list(permissions, ENVIRONMENTS.PUBLIC_DEFAULT.isTrue).isNotEmpty()
}
