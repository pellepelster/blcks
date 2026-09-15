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
import de.solidblocks.cloud.controller.jobs.BaseEntityJob
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.providers.NetworkResourcesFactoryRegistry
import de.solidblocks.cloud.controller.providers.aws.AwsProviderService
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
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
    // lazy: servers are created into environments, so the server service depends on this one
    @Lazy private val serverService: ServerService,
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    /**
     * Whether the tenant may take one more environment called [name]: below
     * [SolidblocksLimitsConfiguration.environmentsPerTenant], a valid name, and free among the
     * tenant's own.
     *
     * The limit is reported alone and names no field: a full tenant takes no environment whatever
     * it is called, and the console renders an unbound error above the form.
     *
     * A read, so it answers the caller before anything is made or generated, but not the decision:
     * a concurrent create can take the last slot or the name between this and the insert.
     * [EnvironmentsRepository.create] holds both under a lock and has the last word; [create] maps
     * its refusals to the same two errors, so which of the two answered is not visible.
     *
     * The tenant-wide checks read with admin permissions: a name or a slot is taken by an
     * environment the caller cannot see just as much as by one it can. Deleted environments are
     * not in the list: they hold nothing, so they take neither a slot nor a name.
     */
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

    /** The one wording for a full tenant, whether [validateCreate] read it or the create decided it. */
    private fun limitReached() =
        ErrorMessage(
            ErrorCodes.LIMIT_REACHED,
            "",
            "an organization can have at most ${limits.environmentsPerTenant} environments, " +
                "delete one before you add another",
        )

    /** The one wording for a name the tenant already uses; see [limitReached]. */
    private fun nameTaken() = ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an environment with this name already exists")

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        validateCreate(tenant, name).throwIfInvalid()

        // Generated before the row is claimed. The create holds a lock on the tenant until this
        // transaction commits, and generating two root cas is the slowest step here; under the
        // lock it would be time every other create of the tenant waits out.
        val sshKey = SSHKeyUtils.ED25519.generate().toPem()
        val caValidUntil = Instant.now().plus(CA_VALIDITY_DAYS, ChronoUnit.DAYS)
        val clientRootCa = CaUtils.generateRootCa("$name client root ca", caValidUntil)
        val serverRootCa = CaUtils.generateRootCa("$name server root ca", caValidUntil)

        // The decision, not the read above: the repository holds the name and the limit against a
        // create that ran beside this one. Throwing rolls the transaction back, so a refusal here
        // leaves no environment, no secret and no job behind.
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
        // The recurring diff carries a phase of its own, so the first diff of a new environment is
        // asked for here rather than waited for; see JobManager.createAndScheduleJob.
        scheduleDiff(environment)

        return environment
    }

    /**
     * A secret of the environment, or null when [id] is not visible with [permissions]. The
     * accessors below exist for this check; none of them may bypass it. [generation] selects a
     * historic generation; null takes the active one.
     */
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

    /**
     * Mints a new backup encryption key and retires the one before it.
     *
     * Retired generations are kept, because the key is the passphrase every pgBackRest repository
     * in this environment is encrypted with. A rotation re-encrypts nothing, so an instance that
     * takes the new key on its next deployment starts a repository of its own; its older backups
     * are read only under the generation they were written with.
     *
     * That next deployment takes the first full backup into the new repository. Until it runs, a
     * replacement server is handed the new key, finds an empty repository and comes up empty. So
     * deploy the instances of an environment after its key is rotated.
     */
    fun rotateBackupEncryptionKey(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): Int {
        val environment =
            repository.get(id, permissions)
                ?: throw IllegalArgumentException("environment ${id.uuid} not found")

        val secret = secretService.rotate(SecretType.EnvironmentBackupEncryptionKey, environment.id, RandomSecrets.hexKey())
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

    /** The environments with these ids in one read, deleted ones included as [get] has them. */
    fun list(
        ids: Collection<EnvironmentId>,
        permissions: ResourcePermissions,
    ) = repository.list(ids, permissions)

    /** Every environment that still holds its resources, across all tenants, in one read. */
    fun listActive(permissions: ResourcePermissions) = repository.listActive(permissions)

    /**
     * The network the environment's servers share, one per provider they sit on, with the subnet
     * the machines take their address in, and the group the environment's diff and apply jobs
     * reconcile. An environment has no provider of its own, so the network appears with the first
     * server whose provider has one. Two providers of one type would want the same network under
     * the same name, which the provisioner cannot tell apart.
     *
     * The machines are not here. Each server reconciles its own group and refers to the subnet by a
     * lookup, so a machine applied before this group is applied would fail that lookup. The first
     * server of an environment is always in that position - it is what puts the network in this
     * group in the first place - so [de.solidblocks.cloud.backend.server.ServerApplyJob] gates on
     * the environment's status and lets this group go first.
     */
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

    /**
     * The environment's own bucket and the IAM user that writes to it; nothing when no AWS account
     * is registered. The bucket is a dependency of the user, so the user is created after it and
     * carries the same name - there is one writer per bucket.
     *
     * The bucket outlives the environment ([BaseInfrastructureResource.preventDestroy]): a backup
     * is what a tenant wants back after everything else is gone, so the destroy of an environment,
     * and with it the delete of a tenant, leaves it. The writer is not kept, and it goes first
     * because it depends on the bucket, so nothing can write to the backups afterwards. The
     * environment's own access key goes with its rows.
     *
     * Nothing in blcks removes the bucket after that. Its lifetime belongs to whoever runs the
     * account: a lifecycle policy on the bucket, or a sweep over the buckets whose environment is
     * gone. The name is the environment's resource id, so a retained bucket never stands in the
     * way of a later tenant of the same name, and its labels say whose it was.
     */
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

    /**
     * The bucket [environment] is named, or null when no AWS account is registered.
     *
     * Named is not yet made: this answers from the account alone. A deployment reads it and fails
     * while the bucket is not there, which the next reconcile cycle recovers from. The health
     * check reads [provisionedBackupBucket] instead, which does not report that window as a loss.
     */
    fun backupBucket(environment: EnvironmentEntity): AwsS3BucketLookup? =
        awsProviderService.provider()?.let { AwsS3BucketLookup(ModelConstants.environmentResourceName(environment)) }

    /**
     * The bucket [environment] was provisioned with, or null while it has none to lose.
     *
     * [backupBucket] names a bucket from the moment an account is registered, which is one apply
     * before the environment has one. The writer's key is written by that apply and outlives the
     * bucket, so its absence marks an environment that was never provisioned rather than one whose
     * bucket went missing.
     *
     * For the health check, which reports the loss. A deployment reads [backupBucket] instead.
     */
    fun provisionedBackupBucket(environment: EnvironmentEntity): AwsS3BucketLookup? =
        backupBucket(environment)?.takeIf {
            secretService.get(SecretType.EnvironmentAwsAccessKeyId, environment.id) != null
        }

    /**
     * Diffs the environment now rather than at the next tick: a new server may be the first on a
     * provider with networks, and its network should not wait an interval.
     */
    fun scheduleDiff(environment: EnvironmentEntity) = jobManager.scheduleOneShot(environment, EnvironmentDiffJob::class.java)

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("environment", { listActive(adminPermissions()) }, ::createJobs)

    private fun createJobs(entity: EnvironmentEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }

        // While it is being deleted, a diff would create again what the destroy removes.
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

    /**
     * Records the request to delete the environment and answers the row as it is now. Null when
     * [permissions] cannot see it. Asking twice is not an error; the request stands.
     *
     * An environment goes last: the repository refuses while it holds a server or a deployment.
     * Once recorded, the diff and health check jobs are stopped and [EnvironmentDestroyJob] takes
     * their place. The stop is best effort, with [BaseEntityJob.isDone] as the backstop.
     */
    fun requestDeletion(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? {
        val environment = repository.get(id, permissions) ?: return null

        when (repository.requestDeletion(id, permissions)) {
            EnvironmentDeletionResult.NotFound -> return null
            EnvironmentDeletionResult.NotActive ->
                refuse(ErrorCodes.REJECTED, "${environment.logText()} is already deleted, there is nothing to destroy")
            EnvironmentDeletionResult.HasServers ->
                refuse(
                    ErrorCodes.REJECTED,
                    "${environment.logText()} still has servers; delete them before the environment",
                )
            EnvironmentDeletionResult.HasDeployments ->
                refuse(
                    ErrorCodes.REJECTED,
                    "${environment.logText()} still has deployed services; delete them before the environment",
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

    /**
     * Records that the delete went through. Called by [EnvironmentDestroyJob] when every resource
     * it could remove is gone. [skipped] names what stays behind, so the log does not report a
     * clean removal that was not one.
     */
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

    /**
     * Asks for the delete of every environment the tenant still has, for the tenant delete. An
     * environment that still holds a server or a deployed service is refused and left for the next
     * run of the tenant's destroy job; both go before the environments.
     */
    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        repository
            .list(tenant.id, adminPermissions())
            .filter { it.deletionRequested == null }
            .count { environment ->
                runCatching { requestDeletion(environment.id, adminPermissions()) != null }
                    .onFailure { logger.info { "no delete requested for ${environment.logText()}: ${it.message}" } }
                    .getOrDefault(false)
            }

    /** Done once every environment of the tenant is destroyed. */
    override fun isDeleted(tenant: TenantDeletionTarget) = repository.list(tenant.id, adminPermissions()).isEmpty()

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))
}
