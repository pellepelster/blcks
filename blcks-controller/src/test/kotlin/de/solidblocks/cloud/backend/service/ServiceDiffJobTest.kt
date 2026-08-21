package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.services.ServiceStatus
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class ServiceDiffJobTest
    @Autowired
    constructor(
        private val job: ServiceDiffJob,
        private val entityStatusService: EntityStatusService,
    ) {
        @Test
        fun `takes a service from unknown to ok`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service
            entityStatusService.latest(service) shouldBe null

            job.executeForEntity(service, JobDataMap())

            entityStatusService.latest(service).shouldNotBeNull().status shouldBe ServiceStatus.ok
        }

        @Test
        fun `recovers a service that was left in error`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service
            entityStatusService.updateStatus(service, ServiceStatus.error)

            job.executeForEntity(service, JobDataMap())

            entityStatusService.latest(service).shouldNotBeNull().status shouldBe ServiceStatus.ok
        }
    }
