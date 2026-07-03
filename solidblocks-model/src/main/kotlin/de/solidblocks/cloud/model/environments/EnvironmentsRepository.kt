package de.solidblocks.cloud.model.environments

import de.solidblocks.base.EncryptedSecret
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
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantEntityReference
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
                tenant =
                    TenantEntityReference(
                        TenantId(it.get(TENANTS.ID)!!),
                        TenantResourceId(it.get(TENANTS.RESOURCE_ID)!!),
                        TenantName(it.get(TENANTS.NAME)!!),
                    ),
                sshPrivateKey =
                    EncryptedSecret(
                        ciphertext = it.get(ENVIRONMENTS.SSH_PRIVATE_KEY)!!,
                        salt = it.get(ENVIRONMENTS.SSH_PRIVATE_KEY_SALT)!!,
                        keyVersion = it.get(ENVIRONMENTS.SSH_PRIVATE_KEY_VERSION)!!,
                    ),
                sshPublicKey = it.get(ENVIRONMENTS.SSH_PUBLIC_KEY)!!,
                publicDefault = it.get(ENVIRONMENTS.PUBLIC_DEFAULT)!!,
                health = entityHealthRepository.toHealthOrDefault(it, it.get(ENVIRONMENTS.ID)!!),
                status = entityStatusRepository.toStatusOrDefault(it, it.get(ENVIRONMENTS.ID)!!),
                created = it.get(ENVIRONMENTS.CREATED)!!.toInstant(),
            )
        }

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        sshPrivateKey: EncryptedSecret,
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

        dsl
            .insertInto(ENVIRONMENTS)
            .columns(
                ENVIRONMENTS.ID,
                ENVIRONMENTS.RESOURCE_ID,
                ENVIRONMENTS.NAME,
                ENVIRONMENTS.SSH_PRIVATE_KEY,
                ENVIRONMENTS.SSH_PRIVATE_KEY_SALT,
                ENVIRONMENTS.SSH_PRIVATE_KEY_VERSION,
                ENVIRONMENTS.SSH_PUBLIC_KEY,
                ENVIRONMENTS.CREATED,
                ENVIRONMENTS.PUBLIC_DEFAULT,
                ENVIRONMENTS.TENANT,
            ).values(
                id.uuid,
                newResourceId(),
                name,
                sshPrivateKey.ciphertext,
                sshPrivateKey.salt,
                sshPrivateKey.keyVersion,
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
        name: String,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.NAME.eq(name).and(ENVIRONMENTS.TENANT.eq(tenant.uuid))).singleOrNull()

    fun get(
        resourceId: EnvironmentResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.RESOURCE_ID.eq(resourceId.id)).singleOrNull()

    fun hasPublic(permissions: ResourcePermissions) = list(permissions, ENVIRONMENTS.PUBLIC_DEFAULT.isTrue).isNotEmpty()

    @Transactional
    fun updateSshPrivateKey(
        id: EnvironmentId,
        expectedKeyVersion: Int,
        sshPrivateKey: EncryptedSecret,
    ): Boolean =
        dsl
            .update(ENVIRONMENTS)
            .set(ENVIRONMENTS.SSH_PRIVATE_KEY, sshPrivateKey.ciphertext)
            .set(ENVIRONMENTS.SSH_PRIVATE_KEY_SALT, sshPrivateKey.salt)
            .set(ENVIRONMENTS.SSH_PRIVATE_KEY_VERSION, sshPrivateKey.keyVersion)
            .where(ENVIRONMENTS.ID.eq(id.uuid))
            .and(ENVIRONMENTS.SSH_PRIVATE_KEY_VERSION.eq(expectedKeyVersion))
            .execute() == 1
}
