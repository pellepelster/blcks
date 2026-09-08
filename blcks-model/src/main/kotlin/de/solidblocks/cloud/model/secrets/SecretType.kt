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

    // The passphrase every pgBackRest repository of the environment is encrypted with. History is
    // retained, because a rotation re-encrypts nothing: what was written under a retired
    // generation is readable only with it.
    data object EnvironmentBackupEncryptionKey :
        SecretType<EnvironmentId>("backup-encryption-key", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object ServerSshPrivateKey : SecretType<ServerId>("ssh-private-key", false, SECRETS.SERVER, ::ServerId)

    data object ServerSshPublicKey : SecretType<ServerId>("ssh-public-key", false, SECRETS.SERVER, ::ServerId)

    // The machine's own ssh identity, minted with it and installed on its first boot by
    // cloud-init. sshd answers with the private half and every client pins the public one.
    //
    // Scoped to the server, not to the placement slot the wireguard identity uses: only the
    // controller connects over ssh, and it reads the secret on every connect, so a re-created
    // machine may answer with a new identity.
    data object ServerSshHostPrivateKey :
        SecretType<ServerId>("ssh-host-private-key", false, SECRETS.SERVER, ::ServerId)

    data object ServerSshHostPublicKey :
        SecretType<ServerId>("ssh-host-public-key", false, SECRETS.SERVER, ::ServerId)

    data object SharedHetznerApiKey : SecretType<ProviderId>("hetzner-api-key", false, SECRETS.PROVIDER, ::ProviderId)

    data object SharedAwsAccessKeyId : SecretType<ProviderId>("aws-access-key-id", false, SECRETS.PROVIDER, ::ProviderId)

    data object SharedAwsSecretAccessKey : SecretType<ProviderId>("aws-secret-access-key", false, SECRETS.PROVIDER, ::ProviderId)

    // The key of the IAM user provisioned for the environment's own bucket, not the account
    // credential above - it is the environment that the bucket and its writer belong to.
    data object EnvironmentAwsAccessKeyId : SecretType<EnvironmentId>("aws-access-key-id", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object EnvironmentAwsSecretAccessKey :
        SecretType<EnvironmentId>("aws-secret-access-key", false, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object ServerApiSecret : SecretType<ServerId>("api-secret", false, SECRETS.SERVER, ::ServerId)

    // The wireguard identity of the machine a connect tunnel terminates on. The role installs the
    // private half; the public half is what a device is told to expect.
    //
    // Scoped to the placement slot: not to the machine, because a replacement has to answer with
    // the identity the devices trust, and not to the pair, because each slot needs its own.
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

    // The page's own S3 secrets. The bucket is per environment, so the key that writes it is too.
    //
    // History is retained like every service-scoped secret: a deployment pins the generation it
    // was made with (see `deployment_secrets`), which stays readable after a rotation.
    data object PagesAccessKey :
        SecretType<ServiceEnvironmentId>("pages-access-key", true, SECRETS.SERVICE_ENVIRONMENT, ::ServiceEnvironmentId)

    data object PagesSecretKey :
        SecretType<ServiceEnvironmentId>("pages-secret-key", true, SECRETS.SERVICE_ENVIRONMENT, ::ServiceEnvironmentId)

    // The password of the superuser the postgres_standalone role creates. It belongs to the
    // service in one environment: a replacement server has to come up with the password its
    // clients hold, while a service-wide password would put the prod one on a dev server.
    //
    // History is retained: a deployment pins the generation it was made with, and a rotation takes
    // effect with the next deployment, so the running instance still answers with the retired one.
    data object ServicePostgresqlSuperuserPassword :
        SecretType<ServiceEnvironmentId>(
            "postgresql-superuser-password",
            true,
            SECRETS.SERVICE_ENVIRONMENT,
            ::ServiceEnvironmentId,
        )

    /**
     * The password of one login role inside a postgresql instance. The only type with a parameter,
     * because the roles come from the configuration and there is no fixed set to declare. [user] is
     * the role's name, unique within the service, so this is one secret per role per service
     * environment. Per environment, like the superuser password, and it retains history for the
     * same reason.
     */
    data class ServicePostgresqlUserPassword(
        val user: String,
    ) : SecretType<ServiceEnvironmentId>(
            "$SERVICE_POSTGRESQL_USER_PREFIX$user",
            true,
            SECRETS.SERVICE_ENVIRONMENT,
            ::ServiceEnvironmentId,
        )

    companion object {
        /** What tells a parameterised user password apart from the fixed names in [all]. */
        const val SERVICE_POSTGRESQL_USER_PREFIX = "postgresql-user-password-"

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

            // The parameterised family first: its members are not in `all`, because the set of
            // them is whatever roles the services happen to be configured with.
            if (name != null && name.startsWith(SERVICE_POSTGRESQL_USER_PREFIX) && record.get(SECRETS.SERVICE_ENVIRONMENT) != null) {
                return ServicePostgresqlUserPassword(name.removePrefix(SERVICE_POSTGRESQL_USER_PREFIX))
            }

            return all.singleOrNull {
                it.secretName == name && record.get(it.tableField) != null
            } ?: throw IllegalArgumentException("unknown or not unique secret name '$name'")
        }
    }
}
