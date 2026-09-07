package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.controller.providers.aws.AwsProviderService
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ResourceLabels
import de.solidblocks.cloud.model.environments.EnvironmentDeletionResult
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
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

/**
 * How many environments one tenant may hold, the tenant's own default counted. Every environment
 * carries a bucket, a network and a set of jobs of its own, so the number is capped rather than
 * open. Hardcoded for now: there is no per-tenant plan to read it from yet.
 */
const val MAX_ENVIRONMENTS_PER_TENANT = 3

@Service
class EnvironmentService(
    private val repository: EnvironmentsRepository,
    private val activityLogService: ActivityLogService,
    private val secretService: SecretService,
    private val jobManager: JobManager,
    private val environmentsConfiguration: SolidblocksEnvironmentsConfiguration,
    private val awsProviderService: AwsProviderService,
    private val awsConfiguration: SolidblocksAwsConfiguration,
    // lazy: servers are created into environments, so the server service - and through the
    // factories reporting addresses back to it, the registry - depends on this one
    @Lazy private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    @Lazy private val serverService: ServerService,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Whether the tenant may take one more environment called [name]: the tenant has to be below
     * [MAX_ENVIRONMENTS_PER_TENANT], the name has to be a name, and it has to be free among the
     * tenant's own.
     *
     * The limit is read first and reported alone: a full tenant takes no environment whatever it
     * is called, so a name error beside it only sends the reader back to the input for nothing.
     * It names no field for the same reason - the limit is not a property of the name, and the
     * console renders an unbound error above the form instead of under the input. This is the
     * only place the limit is enforced; the console offers the action and reports what comes back.
     *
     * The two tenant-wide checks read the rows with admin permissions on purpose - a name is taken
     * by an environment the caller cannot see just as much as by one it can, and so is a slot.
     */
    private fun validateCreate(
        tenant: TenantId,
        name: String,
    ): List<ErrorMessage> {
        val existing = repository.list(tenant, adminPermissions())

        if (existing.size >= MAX_ENVIRONMENTS_PER_TENANT) {
            return listOf(
                ErrorMessage(
                    ErrorCodes.LIMIT_REACHED,
                    "",
                    "an organization can have at most $MAX_ENVIRONMENTS_PER_TENANT environments, " +
                        "delete one before you add another",
                ),
            )
        }

        val errors = validateName(name)
        if (errors.isNotEmpty()) {
            return errors
        }

        return if (existing.any { it.name.name == name }) {
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "an environment with this name already exists"))
        } else {
            emptyList()
        }
    }

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        validateCreate(tenant, name).throwIfInvalid()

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
        secretService.create(SecretType.EnvironmentBackupEncryptionKey, environment.id, RandomSecrets.hexKey())
        activityLogService.log(environment, ActivityLogSeverity.info, "${environment.logText()} created")

        createJobs(environment)

        return environment
    }

    /**
     * A secret of the environment, or null when [id] is not visible with [permissions] - the
     * visibility check is what every accessor below is for, so none of them may bypass it.
     * [generation] selects a historic generation; the active one is used when it is null.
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
     * The retired generations are kept, and they have to be: the key is the passphrase the
     * pgBackRest repository of every postgresql instance in this environment is encrypted with. A
     * rotation does not re-encrypt what a repository already holds, so an instance that takes the
     * new key on its next deployment starts a repository of its own - it keeps backing up and
     * stays restorable, but the backups it took under the old key are read only by the generation
     * they were written under.
     *
     * An instance is restorable from the new repository from the moment its next deployment runs,
     * because that run takes the first full backup into it. In the window between the rotation and
     * that run the instance's backups are all the old key's, while a replacement server is handed
     * the new one: it finds the new key's repository empty and comes up empty rather than
     * restoring. So the instances of an environment are to be deployed after its key is rotated.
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

    /**
     * The network the environment's servers share, one per provider those servers sit on - the
     * group the environment's own diff and apply jobs reconcile. An environment has no provider
     * of its own, so without servers there is nothing to provision, and the network appears with
     * the first server whose provider has one. Two providers of the same type would each want
     * the same network under the same name, which the provisioner cannot tell apart.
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
            providers.flatMap { serverResourcesFactoryRegistry.forProvider(it).networkResources(name, labels) } +
                backupStorageResources(environment),
        )
    }

    /**
     * The environment's own bucket and the IAM user that writes to it - nothing when no AWS
     * account is registered. The user is given the bucket as a dependency so it is created after
     * the bucket it is given access to, and named after it: one writer per bucket, so the two
     * carry the same name.
     */
    private fun backupStorageResources(environment: EnvironmentEntity): List<BaseInfrastructureResource<*>> {
        val labels = ResourceLabels.environment(environment)
        val bucket =
            backupBucket(environment)?.let { AwsS3Bucket(it.name, awsConfiguration.region, labels = labels) }
                ?: return emptyList()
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
     * The bucket [environment] is named, or null when no AWS account is registered - the
     * installation then makes no bucket for any environment, so there is none to look up either.
     *
     * Named is not yet made: this answers from the account alone, so it names a bucket for every
     * environment from the moment one is registered. A deployment reads it to back up into and
     * fails while the bucket is not there, which is what the next reconcile cycle recovers from.
     * The health check reads [provisionedBackupBucket] instead, which does not report that window
     * as a loss.
     */
    fun backupBucket(environment: EnvironmentEntity): AwsS3BucketLookup? =
        awsProviderService.provider()?.let { AwsS3BucketLookup(ModelConstants.environmentResourceName(environment)) }

    /**
     * The bucket [environment] was provisioned with, or null while it has none to lose.
     *
     * [backupBucket] names the bucket an environment should have from the moment an account is
     * registered, which is one apply before it has one - every environment of an installation that
     * registers its first account is in that state until its own apply has run. The writer's key is
     * written by that apply, after the bucket the writer is given access to, and it outlives the
     * bucket: its presence is the mark of an environment that was provisioned with one, and its
     * absence an environment that has not been yet rather than one whose bucket went missing.
     *
     * For the health check, which reports the loss. A deployment keeps reading [backupBucket] - it
     * needs the bucket to exist now, and the reason it does not is the environment's own to report.
     */
    fun provisionedBackupBucket(environment: EnvironmentEntity): AwsS3BucketLookup? =
        backupBucket(environment)?.takeIf {
            secretService.get(SecretType.EnvironmentAwsAccessKeyId, environment.id) != null
        }

    /**
     * Diffs the environment now rather than at the next tick: a server just created may be the
     * first on a provider with networks, and its network should not wait an interval.
     */
    fun scheduleDiff(environment: EnvironmentEntity) = jobManager.scheduleOneShot(environment, EnvironmentDiffJob::class.java)

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("environment", { repository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(entity: EnvironmentEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }

        // Being deleted is what the environment does now: reconciling it would create again what
        // the destroy removes, and a health check would only record that it is going away.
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
     * Records the tenant's request to delete the environment, and answers the row as it is now.
     * Null when [permissions] cannot see it. Each refusal of the repository is its own error;
     * asking twice is not one - the request stands, and the reader is told so by the row it gets
     * back.
     *
     * An environment is the last thing to go: every server in it and every service deployed into
     * it has to be deleted first, which is what the repository refuses on. Once recorded, the
     * environment changes hands - its diff and health check jobs are stopped and
     * [EnvironmentDestroyJob] is scheduled in their place. The stop is best effort; the jobs'
     * own [EnvironmentDiffJob.isRetired] gate is the backstop.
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
            logger.warn { "a job of ${environment.logText()} outlived the stop, it retires itself on its next run" }
        }
        jobManager.createAndScheduleJob(environment, EnvironmentDestroyJob::class.java, environmentsConfiguration.diffCheckInterval)

        return repository.get(id, permissions)
    }

    /**
     * Records that the delete went through: called by [EnvironmentDestroyJob] once every resource
     * it could remove is gone. [skipped] names what it could not remove, so the log says what
     * stays behind rather than reporting a clean removal that was not one.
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

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))
}
