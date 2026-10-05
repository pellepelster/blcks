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

object DrainTestJobState {
    lateinit var started: CountDownLatch

    lateinit var completedNormally: AtomicBoolean

    lateinit var interrupted: AtomicBoolean

    lateinit var release: CountDownLatch

    fun reset() {
        started = CountDownLatch(1)
        completedNormally = AtomicBoolean(false)
        interrupted = AtomicBoolean(false)
        release = CountDownLatch(1)
    }

    fun awaitStarted() = started.await(10, TimeUnit.SECONDS)
}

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

class DoneTestJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
) : BaseEntityJob<TenantEntity, TenantId>(applicationContext, repository, DoneTestJob::class) {
    override fun isDone(entity: TenantEntity) = true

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
        return TenantStatus.idle
    }

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
