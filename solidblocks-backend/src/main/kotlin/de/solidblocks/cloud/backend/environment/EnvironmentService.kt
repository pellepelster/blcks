package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom

/** Owns the `Environment` entity; the only code that talks to [EnvironmentsRepository]. */
@Service
class EnvironmentService(
    private val repository: EnvironmentsRepository,
    private val activityLogService: ActivityLogService,
    private val secretService: SecretService,
) {
    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        sshPrivateKey: String,
        sshPublicKey: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        val environment =
            repository.create(
                tenant = tenant,
                name = name,
                sshPublicKey = sshPublicKey,
                publicDefault = publicDefault,
                permissions = permissions,
            )
        secretService.create(SecretType.EnvironmentSshPrivateKey, environment.id, sshPrivateKey)
        secretService.create(SecretType.BackupEncryptionKey, environment.id, generateBackupEncryptionKey())
        activityLogService.log(environment, ActivityLogSeverity.info, "environment '${environment.name.name}' created")
        return environment
    }

    fun sshPrivateKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.EnvironmentSshPrivateKey, it.id) }

    /**
     * The backup encryption key for [generation], or the active one when no generation is
     * given. Retired generations stay retrievable so backups encrypted with an older key
     * can still be decrypted.
     */
    fun backupEncryptionKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
        generation: Int? = null,
    ): String? =
        repository.get(id, permissions)?.let {
            if (generation == null) {
                secretService.get(SecretType.BackupEncryptionKey, it.id)
            } else {
                secretService.get(SecretType.BackupEncryptionKey, it.id, generation)
            }
        }

    /** Rotates to a fresh random backup encryption key and returns the new generation. */
    fun rotateBackupEncryptionKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): Int {
        val environment =
            repository.get(id, permissions)
                ?: throw IllegalArgumentException("environment ${id.uuid} not found")

        val secret = secretService.rotate(SecretType.BackupEncryptionKey, environment.id, generateBackupEncryptionKey())
        activityLogService.log(
            environment,
            ActivityLogSeverity.info,
            "backup encryption key rotated to generation ${secret.generation}",
        )
        return secret.generation
    }

    fun getDefault(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = repository.list(tenant, permissions).find { it.publicDefault }

    fun get(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ) = repository.get(id, permissions)

    private fun generateBackupEncryptionKey(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
