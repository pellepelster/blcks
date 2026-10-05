package de.solidblocks.cloud.model.secrets

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentServerId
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

    data object EnvironmentBackupEncryptionKey :
        SecretType<EnvironmentId>("backup-encryption-key", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object ServerSshPrivateKey : SecretType<ServerId>("ssh-private-key", false, SECRETS.SERVER, ::ServerId)

    data object ServerSshPublicKey : SecretType<ServerId>("ssh-public-key", false, SECRETS.SERVER, ::ServerId)

    data object ServerSshHostPrivateKey :
        SecretType<ServerId>("ssh-host-private-key", false, SECRETS.SERVER, ::ServerId)

    data object ServerSshHostPublicKey :
        SecretType<ServerId>("ssh-host-public-key", false, SECRETS.SERVER, ::ServerId)

    data object SharedHetznerApiKey : SecretType<ProviderId>("hetzner-api-key", false, SECRETS.PROVIDER, ::ProviderId)

    data object SharedAwsAccessKeyId : SecretType<ProviderId>("aws-access-key-id", false, SECRETS.PROVIDER, ::ProviderId)

    data object SharedAwsSecretAccessKey : SecretType<ProviderId>("aws-secret-access-key", false, SECRETS.PROVIDER, ::ProviderId)

    data object EnvironmentAwsAccessKeyId : SecretType<EnvironmentId>("aws-access-key-id", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentAwsSecretAccessKey :
        SecretType<EnvironmentId>("aws-secret-access-key", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object ServerApiSecret : SecretType<ServerId>("api-secret", false, SECRETS.SERVER, ::ServerId)

    data object ServerWireguardPrivateKey :
        SecretType<ServiceEnvironmentServerId>(
            "wireguard-private-key",
            false,
            SECRETS.SERVICE_ENVIRONMENT_SERVER,
            ::ServiceEnvironmentServerId,
        )

    data object ServerWireguardPublicKey :
        SecretType<ServiceEnvironmentServerId>(
            "wireguard-public-key",
            false,
            SECRETS.SERVICE_ENVIRONMENT_SERVER,
            ::ServiceEnvironmentServerId,
        )

    data object PagesAccessKey :
        SecretType<ServiceEnvironmentId>("pages-access-key", true, SECRETS.SERVICE_ENVIRONMENT, ::ServiceEnvironmentId)

    data object PagesSecretKey :
        SecretType<ServiceEnvironmentId>("pages-secret-key", true, SECRETS.SERVICE_ENVIRONMENT, ::ServiceEnvironmentId)

    data object ServicePostgresqlSuperuserPassword :
        SecretType<ServiceEnvironmentId>(
            "postgresql-superuser-password",
            true,
            SECRETS.SERVICE_ENVIRONMENT,
            ::ServiceEnvironmentId,
        )

    data class ServicePostgresqlUserPassword(
        val user: String,
    ) : SecretType<ServiceEnvironmentId>(
            "$SERVICE_POSTGRESQL_USER_PREFIX$user",
            true,
            SECRETS.SERVICE_ENVIRONMENT,
            ::ServiceEnvironmentId,
        )

    companion object {
        const val SERVICE_POSTGRESQL_USER_PREFIX = "postgresql-user-password-"

        val all: List<SecretType<*>> by lazy {
            listOf(
                EnvironmentSshPrivateKey,
                EnvironmentSshPublicKey,
                EnvironmentClientCaPrivateKey,
                EnvironmentClientCaCertificate,
                EnvironmentServerCaPrivateKey,
                EnvironmentServerCaCertificate,
                EnvironmentBackupEncryptionKey,
                ServerSshPrivateKey,
                ServerSshPublicKey,
                ServerSshHostPrivateKey,
                ServerSshHostPublicKey,
                SharedHetznerApiKey,
                SharedAwsAccessKeyId,
                SharedAwsSecretAccessKey,
                EnvironmentAwsAccessKeyId,
                EnvironmentAwsSecretAccessKey,
                ServerApiSecret,
                ServerWireguardPrivateKey,
                ServerWireguardPublicKey,
                PagesAccessKey,
                PagesSecretKey,
                ServicePostgresqlSuperuserPassword,
            )
        }

        fun fromRecord(record: Record): SecretType<*> {
            val name = record.get(SECRETS.NAME)

            if (name != null && name.startsWith(SERVICE_POSTGRESQL_USER_PREFIX) && record.get(SECRETS.SERVICE_ENVIRONMENT) != null) {
                return ServicePostgresqlUserPassword(name.removePrefix(SERVICE_POSTGRESQL_USER_PREFIX))
            }

            return all.singleOrNull {
                it.secretName == name && record.get(it.tableField) != null
            } ?: throw IllegalArgumentException("unknown or not unique secret name '$name'")
        }
    }
}
