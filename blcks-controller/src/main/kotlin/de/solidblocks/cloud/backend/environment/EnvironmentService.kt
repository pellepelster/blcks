package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.providers.NetworkResourcesFactoryRegistry
import de.solidblocks.cloud.controller.providers.aws.AwsProviderService
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.quotedNames
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ResourceLabels
import de.solidblocks.cloud.model.environments.EnvironmentCreationResult
import de.solidblocks.cloud.model.environments.EnvironmentDeletionResult
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import de.solidblocks.pki.CaUtils
import de.solidblocks.provisioner.aws.iam.AwsIamPolicies
import de.solidblocks.provisioner.aws.iam.AwsIamUser
import de.solidblocks.provisioner.aws.s3.AwsS3Bucket
import de.solidblocks.provisioner.aws.s3.AwsS3BucketLookup
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val CA_VALIDITY_DAYS = 10L * 365

@Service
class EnvironmentService(
    private val repository: EnvironmentsRepository,
    private val activityLogService: ActivityLogService,
    private val secretService: SecretService,
    private val jobManager: JobManager,
    private val environmentsConfiguration: SolidblocksEnvironmentsConfiguration,
    private val limits: SolidblocksLimitsConfiguration,
    private val awsProviderService: AwsProviderService,
    private val awsConfiguration: SolidblocksAwsConfiguration,
    private val networkResourcesFactoryRegistry: NetworkResourcesFactoryRegistry,
    @Lazy private val serverService: ServerService,
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    private fun validateCreate(
        tenant: TenantId,
        name: String,
    ): List<ErrorMessage> {
        val existing = repository.list(tenant, adminPermissions())

        if (existing.size >= limits.environmentsPerTenant) {
            return listOf(limitReached())
        }

        val errors = validateName(name)
        if (errors.isNotEmpty()) {
            return errors
        }

        return if (existing.any { it.name.name == name }) {
            listOf(nameTaken())
        } else {
            emptyList()
        }
    }

    private fun limitReached() =
        ErrorMessage(
            ErrorCodes.LIMIT_REACHED,
            "",
            "an account can have at most ${limits.environmentsPerTenant} environments, " +
                "delete one before you add another",
        )

    private fun nameTaken() = ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an environment with this name already exists")

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        validateCreate(tenant, name).throwIfInvalid()

        val sshKey = SSHKeyUtils.ED25519.generate().toPem()
        val caValidUntil = Instant.now().plus(CA_VALIDITY_DAYS, ChronoUnit.DAYS)
        val clientRootCa = CaUtils.generateRootCa("$name client root ca", caValidUntil)
        val serverRootCa = CaUtils.generateRootCa("$name server root ca", caValidUntil)

        val environment =
            when (
                val result =
                    repository.create(
                        tenant = tenant,
                        name = name,
                        publicDefault = publicDefault,
                        permissions = permissions,
                    )
            ) {
                is EnvironmentCreationResult.Created -> result.environment
                EnvironmentCreationResult.LimitReached -> throw ValidationErrorsException(listOf(limitReached()))
                EnvironmentCreationResult.NameTaken -> throw ValidationErrorsException(listOf(nameTaken()))
            }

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

        secretService.create(SecretType.EnvironmentClientCaPrivateKey, environment.id, clientRootCa.privateKeyPem)
        secretService.create(SecretType.EnvironmentClientCaCertificate, environment.id, clientRootCa.certificatePem)

        secretService.create(SecretType.EnvironmentServerCaPrivateKey, environment.id, serverRootCa.privateKeyPem)
        secretService.create(SecretType.EnvironmentServerCaCertificate, environment.id, serverRootCa.certificatePem)
        secretService.create(SecretType.EnvironmentBackupEncryptionKey, environment.id, RandomSecrets.hexKey())
        activityLogService.log(environment, ActivityLogSeverity.info, "${environment.logText()} created")

        createJobs(environment)
        scheduleDiff(environment)

        return environment
    }

    private fun secret(
        type: SecretType<EnvironmentId>,
        id: EnvironmentId,
        permissions: ResourcePermissions,
        generation: Int? = null,
    ): String? =
        repository.get(id, permissions)?.let {
            if (generation == null) {
                secretService.get(type, it.id)
            } else {
                secretService.get(type, it.id, generation)
            }
        }

    fun sshPrivateKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.EnvironmentSshPrivateKey, id, permissions)

    fun sshPublicKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.EnvironmentSshPublicKey, id, permissions)

    fun clientCaPrivateKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.EnvironmentClientCaPrivateKey, id, permissions)

    fun clientCaCertificate(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.EnvironmentClientCaCertificate, id, permissions)

    fun serverCaPrivateKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.EnvironmentServerCaPrivateKey, id, permissions)

    fun serverCaCertificate(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.EnvironmentServerCaCertificate, id, permissions)

    fun backupEncryptionKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
        generation: Int? = null,
    ): String? = secret(SecretType.EnvironmentBackupEncryptionKey, id, permissions, generation)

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

    fun list(
        ids: Collection<EnvironmentId>,
        permissions: ResourcePermissions,
    ) = repository.list(ids, permissions)

    fun listActive(permissions: ResourcePermissions) = repository.listActive(permissions)

    fun createResourceGroup(environment: EnvironmentEntity): ResourceGroup {
        val providers =
            serverService
                .list(environment.id, adminPermissions())
                .map { it.serverType.provider }
                .distinctBy { it.id }

        providers.groupBy { it.type }.filterValues { it.size > 1 }.keys.firstOrNull()?.let {
            throw IllegalStateException("${environment.logText()} has servers on more than one '$it' provider")
        }

        val name = ModelConstants.environmentResourceName(environment)
        val labels = ResourceLabels.environment(environment)

        return ResourceGroup(
            ModelConstants.resourceGroupName(environment),
            providers
                .mapNotNull { networkResourcesFactoryRegistry.forProvider(it) }
                .flatMap { it.create(name, labels).resources } +
                backupStorageResources(environment),
        )
    }

    private fun backupStorageResources(environment: EnvironmentEntity): List<BaseInfrastructureResource<*>> {
        val labels = ResourceLabels.environment(environment)
        val bucket =
            backupBucket(environment)?.let {
                AwsS3Bucket(it.name, awsConfiguration.region, labels = labels, preventDestroy = true)
            } ?: return emptyList()
        val name = bucket.name

        return listOf(
            bucket,
            AwsIamUser(
                name,
                AwsIamPolicies.bucketWritePolicy(bucket.arn),
                dependsOn = setOf(bucket.asLookup()),
                labels = labels,
            ),
        )
    }

    fun backupBucket(environment: EnvironmentEntity): AwsS3BucketLookup? =
        awsProviderService.provider()?.let { AwsS3BucketLookup(ModelConstants.environmentResourceName(environment)) }

    fun provisionedBackupBucket(environment: EnvironmentEntity): AwsS3BucketLookup? =
        backupBucket(environment)?.takeIf {
            secretService.get(SecretType.EnvironmentAwsAccessKeyId, environment.id) != null
        }

    fun scheduleDiff(environment: EnvironmentEntity) = jobManager.scheduleOneShot(environment, EnvironmentDiffJob::class.java)

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("environment", { listActive(adminPermissions()) }, ::createJobs)

    private fun createJobs(entity: EnvironmentEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }

        if (entity.deletionRequested != null) {
            jobManager.createAndScheduleJob(entity, EnvironmentDestroyJob::class.java, environmentsConfiguration.diffCheckInterval)
            return
        }

        jobManager.createAndScheduleJob(entity, EnvironmentDiffJob::class.java, environmentsConfiguration.diffCheckInterval)
        jobManager.createAndScheduleJob(
            entity,
            EnvironmentHealthCheckJob::class.java,
            environmentsConfiguration.healthCheckInterval,
        )
    }

    fun requestDeletion(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? {
        val environment = repository.get(id, permissions) ?: return null

        when (repository.requestDeletion(id, permissions)) {
            EnvironmentDeletionResult.NotFound -> return null
            EnvironmentDeletionResult.NotActive ->
                refuse(ErrorCodes.REJECTED, "${environment.logText()} is already deleted, there is nothing to delete")
            EnvironmentDeletionResult.HasServers ->
                refuse(
                    ErrorCodes.REJECTED,
                    "${environment.logText()} still has servers (${quotedNames(repository.activeServerNames(id))}); " +
                        "delete them before the environment",
                )
            EnvironmentDeletionResult.HasDeployments ->
                refuse(
                    ErrorCodes.REJECTED,
                    "${environment.logText()} still has deployed services (${quotedNames(repository.deployedServiceNames(id))}); " +
                        "delete their deployments in it before the environment",
                )
            EnvironmentDeletionResult.AlreadyRequested -> return environment
            EnvironmentDeletionResult.Requested -> {}
        }

        activityLogService.log(
            environment,
            ActivityLogSeverity.warning,
            "delete requested for ${environment.logText()}",
        )

        if (!jobManager.stopAndDeleteAllJobsForEntity(environment)) {
            logger.warn { "a job of ${environment.logText()} outlived the stop, it removes itself on its next run" }
        }
        jobManager.createAndScheduleJobNow(environment, EnvironmentDestroyJob::class.java, environmentsConfiguration.diffCheckInterval)

        return repository.get(id, permissions)
    }

    fun markDeleted(
        environment: EnvironmentEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        if (!repository.markDeleted(environment.id)) {
            logger.warn { "${environment.logText()} was not marked deleted, it is not being deleted or is deleted already" }
            return
        }

        if (skipped.isNotEmpty()) {
            activityLogService.log(
                environment,
                ActivityLogSeverity.warning,
                "left behind, no provisioner destroys them: ${skipped.joinToString { it.logText() }}",
            )
        }

        activityLogService.log(environment, ActivityLogSeverity.info, "${environment.logText()} deleted")
    }

    override val what = "environments"

    override val stage = TenantDeletionStages.ENVIRONMENTS

    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        repository
            .list(tenant.id, adminPermissions())
            .filter { it.deletionRequested == null }
            .count { environment ->
                runCatching { requestDeletion(environment.id, adminPermissions()) != null }
                    .onFailure { logger.info { "no delete requested for ${environment.logText()}: ${it.message}" } }
                    .getOrDefault(false)
            }

    override fun isDeleted(tenant: TenantDeletionTarget) = repository.list(tenant.id, adminPermissions()).isEmpty()

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))
}
