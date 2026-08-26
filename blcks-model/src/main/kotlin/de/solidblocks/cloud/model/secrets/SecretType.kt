package de.solidblocks.cloud.model.secrets

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.db.tables.records.SecretsRecord
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import org.jooq.Record
import org.jooq.TableField
import java.util.UUID

sealed class SecretType<ID : EntityId>(
    val secretName: String,
    val retainsHistory: Boolean,
    val tableField: TableField<SecretsRecord, UUID?>,
    internal val scopeId: (UUID) -> ID,
) {
    data object EnvironmentSshPrivateKey :
        SecretType<EnvironmentId>("ssh-private-key", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentSshPublicKey :
        SecretType<EnvironmentId>("ssh-public-key", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentClientCaPrivateKey :
        SecretType<EnvironmentId>("client-root-ca-private-key", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentClientCaCertificate :
        SecretType<EnvironmentId>("client-root-ca-certificate", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentServerCaPrivateKey :
        SecretType<EnvironmentId>("server-root-ca-private-key", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentServerCaCertificate :
        SecretType<EnvironmentId>("server-root-ca-certificate", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object BackupEncryptionKey :
        SecretType<EnvironmentId>("backup-encryption-key", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object ServerSshPrivateKey : SecretType<ServerId>("ssh-private-key", false, SECRETS.SERVER, ::ServerId)

    data object ServerSshPublicKey : SecretType<ServerId>("ssh-public-key", false, SECRETS.SERVER, ::ServerId)

    data object SharedHetznerApiKey : SecretType<ProviderId>("hetzner-api-key", false, SECRETS.PROVIDER, ::ProviderId)

    data object SharedAwsAccessKeyId : SecretType<ProviderId>("aws-access-key-id", false, SECRETS.PROVIDER, ::ProviderId)

    data object SharedAwsSecretAccessKey : SecretType<ProviderId>("aws-secret-access-key", false, SECRETS.PROVIDER, ::ProviderId)

    // The key of the IAM user provisioned for the environment's own bucket, not the account
    // credential above - it is the environment that the bucket and its writer belong to.
    data object EnvironmentAwsAccessKeyId : SecretType<EnvironmentId>("aws-access-key-id", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentAwsSecretAccessKey :
        SecretType<EnvironmentId>("aws-secret-access-key", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object ServerApiSecret : SecretType<ServerId>("api-secret", false, SECRETS.SERVER, ::ServerId)

    data object ServiceAccessKey : SecretType<ServiceId>("access-key", false, SECRETS.SERVICE, ::ServiceId)

    data object ServiceSecretKey : SecretType<ServiceId>("secret-key", false, SECRETS.SERVICE, ::ServiceId)

    companion object {
        // Lazy so initializing a data object (which runs this class's static init) can't
        // capture a not-yet-constructed sibling as null.
        val all: List<SecretType<*>> by lazy {
            listOf(
                EnvironmentSshPrivateKey,
                EnvironmentSshPublicKey,
                EnvironmentClientCaPrivateKey,
                EnvironmentClientCaCertificate,
                EnvironmentServerCaPrivateKey,
                EnvironmentServerCaCertificate,
                BackupEncryptionKey,
                ServerSshPrivateKey,
                ServerSshPublicKey,
                SharedHetznerApiKey,
                SharedAwsAccessKeyId,
                SharedAwsSecretAccessKey,
                EnvironmentAwsAccessKeyId,
                EnvironmentAwsSecretAccessKey,
                ServerApiSecret,
                ServiceAccessKey,
                ServiceSecretKey,
            )
        }

        fun fromRecord(record: Record): SecretType<*> {
            val name = record.get(SECRETS.NAME)

            return all.singleOrNull {
                it.secretName == name && record.get(it.tableField) != null
            } ?: throw IllegalArgumentException("unknown or not unique secret name '$name'")
        }
    }
}
