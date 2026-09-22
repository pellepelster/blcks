package de.solidblocks.cloud.controller.service

import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.services.ServiceStatus
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class ServiceDiffJobTest
    @Autowired
    constructor(
        private val job: ServiceDiffJob,
        private val entityStatusService: EntityStatusService,
    ) {
        @Test
        fun `takes a service from unknown to idle`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service
            entityStatusService.latest(service) shouldBe null

            job.executeForEntity(service, JobDataMap())

            entityStatusService.latest(service).shouldNotBeNull().status shouldBe ServiceStatus.idle
        }

        @Test
        fun `recovers a service that was left in error`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service
            entityStatusService.updateStatus(service, ServiceStatus.error)

            job.executeForEntity(service, JobDataMap())

            entityStatusService.latest(service).shouldNotBeNull().status shouldBe ServiceStatus.idle
        }
    }
