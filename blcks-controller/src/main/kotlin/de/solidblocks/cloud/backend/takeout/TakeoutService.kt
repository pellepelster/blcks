package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.service.ServiceManagerRegistry
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TakeoutId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.dao.DuplicateKeyException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** A finished takeout resolved to the archive behind it. */
data class TakeoutDownload(
    val takeout: TakeoutEntity,
    val path: java.nio.file.Path,
)

/**
 * Owns takeout requests and the archives they produce. The export itself runs in
 * [TakeoutJob], one job per takeout, so a slow export never blocks a request.
 */
@Service
class TakeoutService(
    private val repository: TakeoutsRepository,
    private val deploymentService: DeploymentService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val storage: TakeoutStorageManager,
    private val jobManager: JobManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Requests a takeout of what [service] currently has deployed, or hands back the one
     * already in flight for it. A service that was never deployed has no data to export,
     * and a service the caller cannot see is indistinguishable from that.
     */
    fun request(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): TakeoutEntity {
        val deployment =
            deploymentService.listActive(service, permissions).maxByOrNull { it.created }
                ?: throw ValidationErrorsException(
                    listOf(ErrorMessage("NO_ACTIVE_DEPLOYMENT", "service", "service has no active deployment")),
                )

        return request(deployment.id, permissions)
    }

    /**
     * Requests a takeout of [deployment], or hands back the one already in flight for it.
     *
     * Deliberately **not** transactional: the race between two requests is resolved by
     * the pending index rejecting the second insert, and catching that inside a
     * transaction would leave it rollback-only, so the compensating re-read could not
     * commit.
     */
    fun request(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ): TakeoutEntity {
        val entity =
            deploymentService.get(deployment, permissions)
                ?: throw ValidationErrorsException(
                    listOf(ErrorMessage("UNKNOWN_DEPLOYMENT", "deployment", "unknown deployment")),
                )

        val manager =
            serviceManagerRegistry.byType(entity.service.type)
                ?: throw ValidationErrorsException(
                    listOf(ErrorMessage("UNKNOWN_TYPE", "deployment", "unknown service type '${entity.service.type}'")),
                )

        if (!manager.supportsTakeout) {
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        "TAKEOUT_NOT_SUPPORTED",
                        "deployment",
                        "service type '${entity.service.type}' cannot export its data",
                    ),
                ),
            )
        }

        repository.pending(deployment, permissions)?.let { return it }

        val takeout =
            try {
                repository.create(deployment, permissions)
            } catch (e: DuplicateKeyException) {
                // lost the race against a concurrent request; that one's takeout is ours too
                logger.debug(e) { "a takeout for deployment ${deployment.uuid} was requested concurrently" }
                return checkNotNull(repository.pending(deployment, permissions)) {
                    "takeout for deployment ${deployment.uuid} vanished after a duplicate request"
                }
            }

        scheduleJob(takeout)
        return takeout
    }

    fun get(
        id: TakeoutId,
        permissions: ResourcePermissions,
    ) = repository.get(id, permissions)

    fun list(permissions: ResourcePermissions) = repository.list(permissions)

    fun list(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = repository.list(deployment, permissions)

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = repository.list(service, permissions)

    /** When a finished takeout's archive is deleted; null while it has no file. */
    fun expiresAt(takeout: TakeoutEntity): Instant? =
        takeout.finished
            ?.takeIf { takeout.status == TakeoutStatus.finished }
            ?.plus(baseConfiguration.takeoutRetentionDays.toLong(), ChronoUnit.DAYS)

    /**
     * The archive of a finished takeout, or null when there is nothing to download —
     * including a row that claims a file the disk no longer has, which is drift worth
     * treating as gone rather than as an error.
     */
    fun download(
        id: TakeoutId,
        permissions: ResourcePermissions,
    ): TakeoutDownload? {
        val takeout = repository.get(id, permissions) ?: return null
        if (takeout.status != TakeoutStatus.finished) return null

        val path = takeout.path ?: return null
        if (!storage.exists(path)) {
            logger.warn { "takeout ${takeout.resourceId.id} claims '$path', which is not on disk" }
            return null
        }
        return TakeoutDownload(takeout, storage.resolve(path))
    }

    /**
     * Housekeeping the per-takeout jobs cannot do: deleting archives nobody may download
     * any more, and reclaiming takeouts whose worker died. The reclaim is not optional —
     * the pending index means one stranded `running` row would block its deployment from
     * ever requesting another takeout.
     */
    @Scheduled(
        initialDelayString = "\${solidblocks.takeout-sweep-interval-seconds:300}",
        fixedDelayString = "\${solidblocks.takeout-sweep-interval-seconds:300}",
        timeUnit = TimeUnit.SECONDS,
    )
    fun sweepPeriodically() {
        if (environment.isOpenApiProfile()) {
            return
        }
        runCatching { sweep() }.onFailure { logger.warn(it) { "takeout sweep failed" } }
    }

    /**
     * The cutoffs are parameters rather than read inside, so a caller — a test, or an
     * operator draining archives early — can sweep to a different line than the
     * configured one.
     */
    fun sweep(
        expireBefore: java.time.OffsetDateTime = modelNow().minusDays(baseConfiguration.takeoutRetentionDays.toLong()),
        staleBefore: java.time.OffsetDateTime = modelNow().minusMinutes(baseConfiguration.takeoutStaleMinutes.toLong()),
    ) {
        val expirable = repository.listExpirable(expireBefore, adminPermissions())
        expirable.forEach { takeout ->
            // file first: a failure between the two is retried harmlessly next sweep,
            // whereas the other order would strand the archive with no row pointing at it
            takeout.path?.let { storage.delete(it) }
            repository.markExpired(takeout.id)
            logger.info { "expired takeout ${takeout.resourceId.id}" }
        }

        val stale = repository.listStaleRunning(staleBefore, adminPermissions())
        stale.forEach { takeout ->
            repository.markFailed(takeout.id, "abandoned: no result after ${baseConfiguration.takeoutStaleMinutes} minutes")
            logger.warn { "reclaimed abandoned takeout ${takeout.resourceId.id}" }
        }
    }

    /**
     * Quartz keeps its jobs in memory, so takeouts left pending by a restart would never
     * run again without this.
     */
    @PostConstruct
    fun createJobs() {
        if (environment.isOpenApiProfile()) {
            return
        }

        repository
            .list(adminPermissions())
            .filter { it.isPending }
            .also { if (it.isNotEmpty()) logger.info { "rescheduling ${it.size} pending takeout(s)" } }
            .forEach { scheduleJob(it) }
    }

    private fun scheduleJob(takeout: TakeoutEntity) {
        jobManager.createAndScheduleJob(takeout, TakeoutJob::class.java, baseConfiguration.takeoutInterval)
    }
}
