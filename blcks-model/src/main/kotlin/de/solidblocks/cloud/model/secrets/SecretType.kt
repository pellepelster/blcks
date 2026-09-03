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

    // The passphrase the backup repositories of the environment are encrypted with - the pgBackRest
    // repository of every postgresql instance in it. History is retained because a repository is
    // not re-encrypted when the key is rotated: what was written under a retired generation is
    // readable only with that generation.
    data object EnvironmentBackupEncryptionKey :
        SecretType<EnvironmentId>("backup-encryption-key", true, SECRETS.ENVIRONMENT, ::EnvironmentId)

    data object ServerSshPrivateKey : SecretType<ServerId>("ssh-private-key", false, SECRETS.SERVER, ::ServerId)

    data object ServerSshPublicKey : SecretType<ServerId>("ssh-public-key", false, SECRETS.SERVER, ::ServerId)

    // The machine's own ssh identity, minted with the machine and installed on its first boot
    // through cloud-init. The private half is what sshd answers with, the public half is what
    // every client pins, so a machine that answers with anything else is not talked to.
    //
    // Scoped to the server rather than to the placement slot the wireguard identity uses: only
    // the controller connects over ssh, and it reads the secret fresh on every connect, so a
    // machine that is created again is free to answer with a new identity.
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

    // The wireguard identity of the machine a connect tunnel terminates on. The private half
    // is installed by the role and never leaves the controller otherwise; the public half is
    // what a device is told to expect, so it can tell the machine it dialed from anything else
    // answering on that address.
    //
    // Scoped to the placement slot: not to the machine, because a machine that replaces this one
    // has to answer with the identity the devices already trust, and not to the pair, because a
    // pair fills several slots and each of its machines needs an identity a device can tell apart.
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

    // The page's own S3 credentials. One environment's content is not the other's, and the bucket
    // is already per environment, so the key that writes it is too.
    //
    // History is retained for the same reason every service-scoped secret retains it: a deployment
    // pins the generation it rolled out with (see `deployment_secrets`), and that generation has to
    // stay readable after a rotation retires it.
    data object PagesAccessKey :
        SecretType<ServiceEnvironmentId>("pages-access-key", true, SECRETS.SERVICE_ENVIRONMENT, ::ServiceEnvironmentId)

    data object PagesSecretKey :
        SecretType<ServiceEnvironmentId>("pages-secret-key", true, SECRETS.SERVICE_ENVIRONMENT, ::ServiceEnvironmentId)

    // The password of the superuser the postgres_standalone role creates. It belongs to the
    // service in one environment rather than to a deployment: a deployment is one rollout, and a
    // replacement machine has to come up with the password its clients already hold. Scoping it to
    // the service alone would go too far the other way - every environment would share one
    // password, so a dev machine would hold the prod credential.
    //
    // History is retained: a deployment pins the generation it rolled out with, and a rotation is
    // applied by the deployment of the next configuration version rather than under the running
    // one, so the retired generation is what the running instance still answers with.
    data object ServicePostgresqlSuperuserPassword :
        SecretType<ServiceEnvironmentId>(
            "postgresql-superuser-password",
            true,
            SECRETS.SERVICE_ENVIRONMENT,
            ::ServiceEnvironmentId,
        )

    /**
     * The password of one login role inside a postgresql instance. The only type carrying a
     * parameter: a service holds as many roles as it has databases and database users, and which
     * ones those are is configuration rather than vocabulary, so there is no fixed set of them to
     * declare. [user] is the role's name, which is unique within the service, so the name this
     * builds is still one secret per role per service environment - exactly what the
     * active-generation index already enforces. Per environment, like the superuser password
     * beside it: the roles of a dev instance are not the roles of the prod one. History is
     * retained for the same reason as the superuser password's.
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
