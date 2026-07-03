package de.solidblocks.cloud.model.secrets

import de.solidblocks.base.EncryptedSecret
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.SecretId
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Secrets are never surfaced by user-driven queries, so no [de.solidblocks.cloud.model.resources.ResourcePermissions]
 * conditions apply here: callers permission-check the owning scope entity first and then go
 * through the backend `SecretService`. At most one active (not retired) generation exists per
 * secret name and scope (enforced by `idx_secrets_scope_active`); retired generations are kept
 * only for [SecretType.retainsHistory] types.
 */
@Repository
class SecretsRepository(
    val dsl: DSLContext,
) {
    @Transactional
    fun <ID : EntityId> create(
        type: SecretType<ID>,
        scope: ID,
        secret: EncryptedSecret,
    ): SecretEntity = get(insert(type, scope, 1, secret))!!

    fun <ID : EntityId> get(
        type: SecretType<ID>,
        scope: ID,
    ): SecretEntity? = list(type, scope, SECRETS.RETIRED.isNull).singleOrNull()

    fun <ID : EntityId> get(
        type: SecretType<ID>,
        scope: ID,
        generation: Int,
    ): SecretEntity? = list(type, scope, SECRETS.GENERATION.eq(generation)).singleOrNull()

    fun <ID : EntityId> listGenerations(
        type: SecretType<ID>,
        scope: ID,
    ): List<SecretEntity> = list(type, scope, DSL.noCondition())

    /**
     * Retires the active generation (if any) and inserts the next one. For types that do
     * not retain history the retired generations are deleted in the same transaction, so
     * only the latest one survives. `idx_secrets_scope_generation` backstops two concurrent
     * rotations allocating the same generation.
     */
    @Transactional
    fun <ID : EntityId> rotate(
        type: SecretType<ID>,
        scope: ID,
        secret: EncryptedSecret,
    ): SecretEntity {
        val scopeColumn = scopeColumn(type)

        dsl
            .update(SECRETS)
            .set(SECRETS.RETIRED, modelNow())
            .where(SECRETS.NAME.eq(type.secretName))
            .and(scopeColumn.eq(scope.uuid))
            .and(SECRETS.RETIRED.isNull)
            .execute()

        val generation =
            dsl
                .select(DSL.coalesce(DSL.max(SECRETS.GENERATION), 0))
                .from(SECRETS)
                .where(SECRETS.NAME.eq(type.secretName))
                .and(scopeColumn.eq(scope.uuid))
                .fetchSingle()
                .value1()!! + 1

        val id = insert(type, scope, generation, secret)

        if (!type.retainsHistory) {
            dsl
                .deleteFrom(SECRETS)
                .where(SECRETS.NAME.eq(type.secretName))
                .and(scopeColumn.eq(scope.uuid))
                .and(SECRETS.RETIRED.isNotNull)
                .execute()
        }

        return get(id)!!
    }

    fun listByKeyVersionBelow(version: Int): List<SecretEntity> =
        dsl
            .selectFrom(SECRETS)
            .where(SECRETS.KEY_VERSION.lessThan(version))
            .orderBy(SECRETS.CREATED.asc())
            .fetch()
            .map { it.toSecretEntity() }

    /** Compare-and-set re-encryption for encryption key rotation; the secret value stays the same. */
    @Transactional
    fun reEncrypt(
        id: SecretId,
        expectedKeyVersion: Int,
        secret: EncryptedSecret,
    ): Boolean =
        dsl
            .update(SECRETS)
            .set(SECRETS.CIPHERTEXT, secret.ciphertext)
            .set(SECRETS.SALT, secret.salt)
            .set(SECRETS.KEY_VERSION, secret.keyVersion)
            .set(SECRETS.UPDATED, modelNow())
            .where(SECRETS.ID.eq(id.uuid))
            .and(SECRETS.KEY_VERSION.eq(expectedKeyVersion))
            .execute() == 1

    private fun <ID : EntityId> insert(
        type: SecretType<ID>,
        scope: ID,
        generation: Int,
        secret: EncryptedSecret,
    ): SecretId {
        val id = SecretId(newId())

        dsl
            .insertInto(SECRETS)
            .columns(
                SECRETS.ID,
                SECRETS.NAME,
                scopeColumn(type),
                SECRETS.GENERATION,
                SECRETS.CIPHERTEXT,
                SECRETS.SALT,
                SECRETS.KEY_VERSION,
                SECRETS.CREATED,
            ).values(
                id.uuid,
                type.secretName,
                scope.uuid,
                generation,
                secret.ciphertext,
                secret.salt,
                secret.keyVersion,
                modelNow(),
            ).execute()

        return id
    }

    private fun get(id: SecretId): SecretEntity? =
        dsl
            .selectFrom(SECRETS)
            .where(SECRETS.ID.eq(id.uuid))
            .fetchOne()
            ?.toSecretEntity()

    private fun list(
        type: SecretType<*>,
        scope: EntityId,
        condition: Condition,
    ): List<SecretEntity> =
        dsl
            .selectFrom(SECRETS)
            .where(SECRETS.NAME.eq(type.secretName))
            .and(scopeColumn(type).eq(scope.uuid))
            .and(condition)
            .orderBy(SECRETS.GENERATION.desc())
            .fetch()
            .map { it.toSecretEntity() }

    private fun scopeColumn(type: SecretType<*>) =
        when (type) {
            SecretType.EnvironmentSshPrivateKey, SecretType.BackupEncryptionKey -> SECRETS.ENVIRONMENT
            SecretType.EnvironmentSshPublicKey, SecretType.BackupEncryptionKey -> SECRETS.ENVIRONMENT
            SecretType.ServerSshPrivateKey -> SECRETS.SERVER
            SecretType.ServerSshPublicKey -> SECRETS.SERVER
            SecretType.ProviderApiKey -> SECRETS.PROVIDER
        }

    private fun Record.toSecretEntity(): SecretEntity {
        val type = SecretType.fromName(get(SECRETS.NAME)!!)

        return SecretEntity(
            id = SecretId(get(SECRETS.ID)!!),
            type = type,
            scope = type.scopeId(get(scopeColumn(type))!!),
            generation = get(SECRETS.GENERATION)!!,
            secret =
                EncryptedSecret(
                    ciphertext = get(SECRETS.CIPHERTEXT)!!,
                    salt = get(SECRETS.SALT)!!,
                    keyVersion = get(SECRETS.KEY_VERSION)!!,
                ),
            retired = get(SECRETS.RETIRED)?.toInstant(),
            created = get(SECRETS.CREATED)!!.toInstant(),
            updated = get(SECRETS.UPDATED)?.toInstant(),
        )
    }
}
