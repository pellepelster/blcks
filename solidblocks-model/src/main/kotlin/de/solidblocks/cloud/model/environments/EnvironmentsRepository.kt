package de.solidblocks.cloud.model.environments

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.cloud.model.utils.decrypt
import de.solidblocks.cloud.model.utils.encrypt
import org.jooq.Condition
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.ZoneOffset

@Repository
class EnvironmentsRepository(
    dsl: DSLContext,
    val tenantsRepository: TenantsRepository,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
    val deploymentsRepository: DeploymentsRepository,
    val baseConfiguration: SolidblocksBaseConfiguration,
) : BaseNamedRepository<EnvironmentEntity, EnvironmentId, EnvironmentName>(dsl) {
    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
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
            notDeleted(ENVIRONMENTS.DELETED, showDeleted)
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
                tenant =
                    tenantsRepository.get(TenantId(it.get(ENVIRONMENTS.TENANT)!!), permissions)
                        ?: throw RuntimeException("no tenant found for environment ${it.get(ENVIRONMENTS.TENANT)}"),
                sshPrivateKey =
                    decrypt(
                        baseConfiguration,
                        it.get(ENVIRONMENTS.SSH_PRIVATE_KEY_SALT)!!,
                        it.get(ENVIRONMENTS.SSH_PRIVATE_KEY)!!,
                    ),
                sshPublicKey = it.get(ENVIRONMENTS.SSH_PUBLIC_KEY)!!,
                publicDefault = it.get(ENVIRONMENTS.PUBLIC_DEFAULT)!!,
                health = entityHealthRepository.toHealthOrDefault(it, it.get(ENVIRONMENTS.ID)!!),
                status = entityStatusRepository.toStatusOrDefault(it, it.get(ENVIRONMENTS.ID)!!),
                activeDeployments =
                    deploymentsRepository.activeDeployments(
                        EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                        permissions,
                    ),
                created = it.get(ENVIRONMENTS.CREATED)!!.toInstant(ZoneOffset.UTC),
                deleted = it.get(ENVIRONMENTS.DELETED)?.toInstant(ZoneOffset.UTC),
            )
        }

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        sshPrivateKey: String,
        sshPublicKey: String,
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

        val encryptedSshPrivateKey = encrypt(baseConfiguration, sshPrivateKey)

        dsl
            .insertInto(ENVIRONMENTS)
            .columns(
                ENVIRONMENTS.ID,
                ENVIRONMENTS.RESOURCE_ID,
                ENVIRONMENTS.NAME,
                ENVIRONMENTS.SSH_PRIVATE_KEY,
                ENVIRONMENTS.SSH_PRIVATE_KEY_SALT,
                ENVIRONMENTS.SSH_PUBLIC_KEY,
                ENVIRONMENTS.CREATED,
                ENVIRONMENTS.PUBLIC_DEFAULT,
                ENVIRONMENTS.TENANT,
            ).values(
                id.uuid,
                newResourceId(),
                name,
                encryptedSshPrivateKey.secret,
                encryptedSshPrivateKey.salt,
                sshPublicKey,
                modelNow(),
                publicDefault,
                tenant.uuid,
            ).execute()

        return get(id, permissions)!!
    }

    override fun get(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.ID.eq(id.uuid)).singleOrNull()

    fun getDeleted(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.ID.eq(id.uuid), showDeleted = true).singleOrNull()

    override fun get(
        name: EnvironmentName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.NAME.eq(name.name), showDeleted = showDeleted).singleByName(name)

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))

    fun get(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.NAME.eq(name).and(ENVIRONMENTS.TENANT.eq(tenant.uuid))).singleOrNull()

    fun get(
        resourceId: EnvironmentResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.RESOURCE_ID.eq(resourceId.id)).singleOrNull()

    fun markDeleted(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ) = get(id, permissions)?.let {
        dsl
            .update(ENVIRONMENTS)
            .set(ENVIRONMENTS.DELETED, modelNow())
            .where(ENVIRONMENTS.ID.eq(id.uuid))
            .execute() == 1
    } ?: false

    fun listDeletedNotCleaned(permissions: ResourcePermissions) =
        list(permissions, ENVIRONMENTS.DELETED.isNotNull().and(ENVIRONMENTS.CLEANED.isNull()), showDeleted = true)

    fun markCleaned(
        id: EnvironmentId,
        permissions: ResourcePermissions,
        // An environment is only cleaned after it has been deleted, so the lookup must include
        // deleted rows; otherwise this could never succeed.
    ) = getDeleted(id, permissions)?.let {
        dsl
            .update(ENVIRONMENTS)
            .set(ENVIRONMENTS.CLEANED, modelNow())
            .where(ENVIRONMENTS.ID.eq(id.uuid))
            .execute() == 1
    } ?: false

    fun hasPublic(permissions: ResourcePermissions) = list(permissions, ENVIRONMENTS.PUBLIC_DEFAULT.isTrue).isNotEmpty()
}
