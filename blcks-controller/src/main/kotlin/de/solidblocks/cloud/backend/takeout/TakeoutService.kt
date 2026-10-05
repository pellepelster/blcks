package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import de.solidblocks.core.utils.isOpenApiProfile
import de.solidblocks.storage.BinaryStorage
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.jooq.Condition
import org.springframework.core.env.Environment
import org.springframework.dao.DuplicateKeyException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.io.InputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

@Service
class TakeoutService(
    private val repository: TakeoutsRepository,
    private val deploymentService: DeploymentService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val storage: BinaryStorage,
    private val jobManager: JobManager,
    private val takeoutRateLimiter: TakeoutRateLimiter,
    private val takeoutConfiguration: SolidblocksTakeoutConfiguration,
    private val environment: Environment,
    private val activityLogService: ActivityLogService,
) {
    private val logger = KotlinLogging.logger {}

    fun request(
        service: ServiceId,
        environmentName: String?,
        permissions: ResourcePermissions,
    ): TakeoutEntity {
        val deployments = deploymentService.listActive(service, permissions)
        if (deployments.isEmpty()) {
            refuse(ErrorCodes.NO_ACTIVE_DEPLOYMENT, "service", "service has no active deployment")
        }

        val environments = deployments.joinToString(", ") { "'${it.environment.name.name}'" }
        val deployment =
            when {
                environmentName != null ->
                    deployments.firstOrNull { it.environment.name.name == environmentName }
                        ?: refuse(
                            ErrorCodes.SERVICE_NOT_IN_ENVIRONMENT,
                            "environment",
                            "service is not deployed in environment '$environmentName', only in $environments",
                        )

                deployments.size == 1 -> deployments.single()

                else ->
                    refuse(
                        ErrorCodes.ENVIRONMENT_AMBIGUOUS,
                        "environment",
                        "service is deployed in more than one environment, name one of $environments",
                    )
            }

        return request(deployment.id, permissions)
    }

    fun request(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ): TakeoutEntity {
        val entity =
            deploymentService.get(deployment, permissions)
                ?: throw ValidationErrorsException(
                    listOf(ErrorMessage(ErrorCodes.UNKNOWN_DEPLOYMENT, "deployment", "unknown deployment")),
                )

        if (!entity.isActive) {
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        ErrorCodes.DEPLOYMENT_NOT_ACTIVE,
                        "deployment",
                        "${entity.logText()} is superseded or deleted, there is nothing to make a takeout of",
                    ),
                ),
            )
        }

        if (entity.deletionRequested != null) {
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        ErrorCodes.DEPLOYMENT_UNDEPLOYING,
                        "deployment",
                        "${entity.logText()} is being deleted; the takeout would read what the delete removes",
                    ),
                ),
            )
        }

        val manager =
            serviceManagerRegistry.byType(entity.service.type)
                ?: throw ValidationErrorsException(
                    listOf(ErrorMessage(ErrorCodes.UNKNOWN_TYPE, "deployment", "unknown service type '${entity.service.type}'")),
                )

        if (!manager.supportsTakeout) {
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        ErrorCodes.TAKEOUT_NOT_SUPPORTED,
                        "deployment",
                        "service type '${entity.service.type}' offers no takeout",
                    ),
                ),
            )
        }

        repository.pending(deployment, permissions)?.let { return it }

        takeoutRateLimiter.checkRequest(deployment)

        val takeout =
            try {
                repository.create(deployment, permissions)
            } catch (e: DuplicateKeyException) {
                logger.debug(e) { "a takeout for deployment ${deployment.uuid} was requested concurrently" }
                return checkNotNull(repository.pending(deployment, permissions)) {
                    "takeout for deployment ${deployment.uuid} vanished after a duplicate request"
                }
            }

        activityLogService.log(
            takeout,
            ActivityLogSeverity.info,
            "takeout requested for service '${takeout.service.name.name}' in ${takeout.environment.logText()}",
        )

        scheduleJob(takeout)
        return takeout
    }

    fun get(
        id: TakeoutId,
        permissions: ResourcePermissions,
    ) = repository.get(id, permissions)

    fun list(permissions: ResourcePermissions) = repository.list(permissions)

    fun page(
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
        service: ServiceId? = null,
        deployment: DeploymentId? = null,
        environment: EnvironmentId? = null,
    ): Page<TakeoutEntity> =
        repository.page(
            permissions = permissions,
            filter =
                listOfNotNull(
                    when {
                        deployment != null -> TAKEOUTS.DEPLOYMENT.eq(deployment.uuid)
                        service != null -> DEPLOYMENTS.SERVICE.eq(service.uuid)
                        else -> null
                    },
                    environment?.let { DEPLOYMENTS.ENVIRONMENT.eq(it.uuid) },
                ).reduceOrNull(Condition::and),
            page = page,
            pageSize = pageSize,
        )

    fun list(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = repository.list(deployment, permissions)

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = repository.list(service, permissions)

    fun expiresAt(takeout: TakeoutEntity): Instant? =
        takeout.finished
            ?.takeIf { takeout.status.status == TakeoutStatus.finished }
            ?.plus(takeoutConfiguration.retentionDays.toLong(), ChronoUnit.DAYS)

    fun download(
        id: TakeoutId,
        permissions: ResourcePermissions,
    ): TakeoutEntity? {
        val takeout = repository.get(id, permissions) ?: return null
        if (takeout.status.status != TakeoutStatus.finished) return null

        if (storage.stat(takeoutBlobPath(takeout)) == null) {
            logger.warn { "${takeout.logText()} claims an archive the store does not have" }
            return null
        }
        return takeout
    }

    fun open(takeout: TakeoutEntity): InputStream? = storage.open(takeoutBlobPath(takeout))

    fun openRange(
        takeout: TakeoutEntity,
        offset: Long,
        length: Long,
    ): InputStream? = storage.openRange(takeoutBlobPath(takeout), offset, length)

    @Scheduled(
        initialDelayString = "\${solidblocks.takeout.sweep-interval-seconds:300}",
        fixedDelayString = "\${solidblocks.takeout.sweep-interval-seconds:300}",
        timeUnit = TimeUnit.SECONDS,
    )
    fun sweepPeriodically() {
        if (environment.isOpenApiProfile()) {
            return
        }
        runCatching { sweep() }.onFailure { logger.warn(it) { "takeout sweep failed" } }
    }

    fun sweep(
        expireBefore: OffsetDateTime = modelNow().minusDays(takeoutConfiguration.retentionDays.toLong()),
        staleBefore: OffsetDateTime = modelNow().minusMinutes(takeoutConfiguration.staleMinutes.toLong()),
    ) {
        val expirable = repository.listExpirable(expireBefore, adminPermissions())
        expirable.forEach { takeout ->
            storage.delete(takeoutBlobPath(takeout))
            repository.markExpired(takeout.id)
            logger.info { "expired ${takeout.logText()}" }

            activityLogService.log(
                takeout,
                ActivityLogSeverity.warning,
                "takeout for service '${takeout.service.name.name}' expired, the archive was removed",
            )
        }

        val stale = repository.listStaleRunning(staleBefore, adminPermissions())
        stale.forEach { takeout ->
            repository.markFailed(takeout.id, "abandoned: no result after ${takeoutConfiguration.staleMinutes} minutes")
            logger.warn { "reclaimed abandoned ${takeout.logText()}" }

            activityLogService.log(
                takeout,
                ActivityLogSeverity.error,
                "takeout for service '${takeout.service.name.name}' was aborted, it gave no result",
            )
        }
    }

    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting(
            "pending takeout",
            { repository.list(adminPermissions()).filter { it.isPending } },
            ::scheduleJob,
        )

    private fun refuse(
        code: ErrorCodes,
        field: String,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, field, message)))

    private fun scheduleJob(takeout: TakeoutEntity) {
        jobManager.createAndScheduleJob(takeout, TakeoutJob::class.java, takeoutConfiguration.interval)
    }
}
