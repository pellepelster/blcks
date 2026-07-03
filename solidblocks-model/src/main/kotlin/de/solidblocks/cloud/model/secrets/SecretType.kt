package de.solidblocks.cloud.model.secrets

import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ProviderId
import de.solidblocks.cloud.model.entities.ServerId
import java.util.UUID

/**
 * Catalog of all known secrets. The type parameter pins each secret to the id type of
 * its owning scope entity, so callers can't ask for e.g. a backup encryption key with
 * a server id. [retainsHistory] decides whether rotated-out generations are kept
 * (needed to decrypt data that was encrypted with an older value) or deleted.
 */
sealed class SecretType<ID : EntityId>(
    val secretName: String,
    val retainsHistory: Boolean,
    internal val scopeId: (UUID) -> ID,
) {
    data object EnvironmentSshPrivateKey :
        SecretType<EnvironmentId>("ssh-private-key", false, ::EnvironmentId)

    data object EnvironmentSshPublicKey :
        SecretType<EnvironmentId>("ssh-public-key", false, ::EnvironmentId)

    data object BackupEncryptionKey :
        SecretType<EnvironmentId>("backup-encryption-key", true, ::EnvironmentId)

    data object ServerSshPrivateKey :
        SecretType<ServerId>("ssh-private-key", false, ::ServerId)

    data object ServerSshPublicKey :
        SecretType<ServerId>("ssh-public-key", false, ::ServerId)

    data object ProviderApiKey :
        SecretType<ProviderId>("api-key", false, ::ProviderId)

    companion object {
        // Lazy so initializing a data object (which runs this class's static init) can't
        // capture a not-yet-constructed sibling as null.
        val all: List<SecretType<*>> by lazy {
            listOf(
                EnvironmentSshPrivateKey,
                EnvironmentSshPublicKey,
                BackupEncryptionKey,
                ServerSshPrivateKey,
                ServerSshPublicKey,
                ProviderApiKey,
            )
        }

        fun fromName(name: String): SecretType<*> =
            all.firstOrNull { it.secretName == name }
                ?: throw IllegalArgumentException("unknown secret name '$name'")
    }
}
