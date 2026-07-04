package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.throwIfHasErrors
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.backend.tenant.TenantDiffJob
import de.solidblocks.cloud.backend.tenant.TenantHealthCheckJob
import de.solidblocks.cloud.backend.utils.isOpenApiProfile
import de.solidblocks.cloud.backend.validation.validateName
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom

/** Owns the `Environment` entity; the only code that talks to [EnvironmentsRepository]. */
@Service
class EnvironmentService(
    private val repository: EnvironmentsRepository,
    private val activityLogService: ActivityLogService,
    private val secretService: SecretService,
    private val environment: Environment,
    private val jobManager: JobManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
) {
    private val logger = KotlinLogging.logger {}

    private fun validate(name: String) = validateName(name)

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        validate(name).throwIfHasErrors()

        val environment =
            repository.create(
                tenant = tenant,
                name = name,
                publicDefault = publicDefault,
                permissions = permissions,
            )

        val sshKey = SSHKeyUtils.ED25519.generate().toPem()

        secretService.create(
            SecretType.EnvironmentSshPrivateKey,
            environment.id,
            SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshKey.privateKey),
        )
        secretService.create(
            SecretType.EnvironmentSshPublicKey,
            environment.id,
            SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshKey.publicKey),
        )
        secretService.create(SecretType.BackupEncryptionKey, environment.id, generateBackupEncryptionKey())
        activityLogService.log(environment, ActivityLogSeverity.info, "environment '${environment.name.name}' created")

        createJobs(environment)

        return environment
    }

    fun sshPrivateKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.EnvironmentSshPrivateKey, it.id) }

    fun sshPublicKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.EnvironmentSshPublicKey, it.id) }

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

    @PostConstruct
    fun createJobs() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "creating tenant jobs" }
        repository.list(adminPermissions()).forEach {
            createJobs(it)
        }
    }

    private fun createJobs(entity: EnvironmentEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }
        jobManager.scheduleOneShot(entity, EnvironmentDiffJob::class.java)
        jobManager.createAndScheduleDiffJob(entity, EnvironmentDiffJob::class.java)
        jobManager.createAndScheduleJob(
            entity,
            EnvironmentHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
    }
}
