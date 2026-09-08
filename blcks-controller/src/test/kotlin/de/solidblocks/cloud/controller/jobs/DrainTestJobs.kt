package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared state of the jobs the drain tests schedule. They run on a quartz worker while the test
 * drives the drain from its own thread, so everything they report crosses a thread boundary.
 */
object DrainTestJobState {
    /** Counted down once a job is actually executing, so the test drains a running job. */
    lateinit var started: CountDownLatch

    /** Set when a job ran to its end instead of stopping at an interrupt. */
    lateinit var completedNormally: AtomicBoolean

    /** Set when a job stopped because it was interrupted. */
    lateinit var interrupted: AtomicBoolean

    /** Releases [StubbornTestJob] so an ignored-interrupt test does not leak a worker. */
    lateinit var release: CountDownLatch

    fun reset() {
        started = CountDownLatch(1)
        completedNormally = AtomicBoolean(false)
        interrupted = AtomicBoolean(false)
        release = CountDownLatch(1)
    }

    fun awaitStarted() = started.await(10, TimeUnit.SECONDS)
}

/** Stops promptly: checks for an interrupt on every pass, the way a well-behaved job should. */
class CooperativeTestJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
) : BaseEntityJob<TenantEntity, TenantId>(applicationContext, repository, CooperativeTestJob::class) {
    override fun executeForEntity(
        entity: TenantEntity,
        jobData: JobDataMap,
    ): Boolean {
        DrainTestJobState.started.countDown()

        try {
            // Bounded so a test that never interrupts cannot hang the build.
            repeat(500) {
                checkInterrupted("test loop")
                Thread.sleep(20)
            }
        } catch (e: JobInterruptedException) {
            DrainTestJobState.interrupted.set(true)
            throw e
        }

        DrainTestJobState.completedNormally.set(true)
        return true
    }

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}

/** Retires every entity, to pin down what a job of a retired entity does with itself. */
class RetiredTestJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
) : BaseEntityJob<TenantEntity, TenantId>(applicationContext, repository, RetiredTestJob::class) {
    override fun isDeletionRequested(entity: TenantEntity) = true

    override fun executeForEntity(
        entity: TenantEntity,
        jobData: JobDataMap,
    ): Boolean {
        DrainTestJobState.started.countDown()
        DrainTestJobState.completedNormally.set(true)
        return true
    }

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}

/** Never checks, so an interrupt cannot land: what the drain reports as a timeout. */
class StubbornTestJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
) : BaseEntityJob<TenantEntity, TenantId>(applicationContext, repository, StubbornTestJob::class) {
    override fun executeForEntity(
        entity: TenantEntity,
        jobData: JobDataMap,
    ): Boolean {
        DrainTestJobState.started.countDown()
        DrainTestJobState.release.await(10, TimeUnit.SECONDS)
        DrainTestJobState.completedNormally.set(true)
        return true
    }

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}

/** A status job, to pin down what an interrupted run records. */
class InterruptibleStatusTestJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
) : BaseEntityStatusJob<TenantEntity, TenantId, TenantStatus>(
        applicationContext,
        repository,
        InterruptibleStatusTestJob::class,
        TenantStatus.error,
    ) {
    override fun entityStatus(
        entity: TenantEntity,
        currentStatus: TenantStatus?,
        jobData: JobDataMap,
    ): TenantStatus {
        DrainTestJobState.started.countDown()

        repeat(500) {
            checkInterrupted("test loop")
            Thread.sleep(20)
        }

        DrainTestJobState.completedNormally.set(true)
        return TenantStatus.ok
    }

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
