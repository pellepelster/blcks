package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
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
class DomainDiffJobTest
    @Autowired
    constructor(
        private val job: DomainDiffJob,
        private val domainsService: DomainsService,
        private val entityStatusService: EntityStatusService,
        private val activityLogService: ActivityLogService,
    ) {
        private fun domain(modelTestbed: ModelTestbed) =
            domainsService.create(
                modelTestbed.tenantFixture().tenant.id,
                "${randomName("d")}.example.com",
                adminPermissions(),
            )

        @Test
        fun `takes a domain from unknown to ok`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            entityStatusService.latest(domain) shouldBe null

            job.executeForEntity(domain, JobDataMap())

            entityStatusService.latest(domain).shouldNotBeNull().status shouldBe DomainStatus.ok
        }

        @Test
        fun `recovers a domain that was left in error`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            entityStatusService.updateStatus(domain, DomainStatus.error)

            job.executeForEntity(domain, JobDataMap())

            entityStatusService.latest(domain).shouldNotBeNull().status shouldBe DomainStatus.ok
        }

        // activity_log has no domain column, so the entry has to hang off the tenant —
        // without that expansion the status write above would throw.
        @Test
        fun `records the transition on the tenant activity log`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            entityStatusService.updateStatus(domain, DomainStatus.error)

            job.executeForEntity(domain, JobDataMap())

            val entry =
                activityLogService
                    .logs(adminPermissions(), domain.tenant)
                    .entries
                    .first { it.line.contains("status changed") }

            entry.line shouldBe "domain '${domain.name.name}' (${domain.resourceId.id}) status changed from error to ok"
            entry.tenant?.id shouldBe domain.tenant
        }
    }
