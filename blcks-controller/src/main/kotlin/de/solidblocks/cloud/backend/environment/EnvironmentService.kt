package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.error.throwIfInvalid
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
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
import de.solidblocks.core.secret.SecretService
import de.solidblocks.core.utils.isOpenApiProfile
import de.solidblocks.pki.CaUtils
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val CA_VALIDITY_DAYS = 10L * 365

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
        validate(name).throwIfInvalid()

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
        val caValidUntil = Instant.now().plus(CA_VALIDITY_DAYS, ChronoUnit.DAYS)

        val clientRootCa = CaUtils.generateRootCa("${environment.name.name} client root ca", caValidUntil)
        secretService.create(SecretType.EnvironmentClientCaPrivateKey, environment.id, clientRootCa.privateKeyPem)
        secretService.create(SecretType.EnvironmentClientCaCertificate, environment.id, clientRootCa.certificatePem)

        val serverRootCa = CaUtils.generateRootCa("${environment.name.name} server root ca", caValidUntil)
        secretService.create(SecretType.EnvironmentServerCaPrivateKey, environment.id, serverRootCa.privateKeyPem)
        secretService.create(SecretType.EnvironmentServerCaCertificate, environment.id, serverRootCa.certificatePem)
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

    fun clientCaPrivateKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.EnvironmentClientCaPrivateKey, it.id) }

    fun clientCaCertificate(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.EnvironmentClientCaCertificate, it.id) }

    fun serverCaPrivateKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.EnvironmentServerCaPrivateKey, it.id) }

    fun serverCaCertificate(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.EnvironmentServerCaCertificate, it.id) }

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

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = repository.list(tenant, permissions)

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

        logger.info { "creating environment jobs" }
        repository.list(adminPermissions()).forEach {
            createJobs(it)
        }
    }

    private fun createJobs(entity: EnvironmentEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }
        jobManager.createAndScheduleDiffJob(entity, EnvironmentDiffJob::class.java)
        jobManager.createAndScheduleJob(
            entity,
            EnvironmentHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
    }
}
