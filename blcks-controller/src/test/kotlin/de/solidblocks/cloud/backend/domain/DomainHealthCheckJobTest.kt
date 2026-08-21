package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.logText
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.anyList
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.quartz.JobDataMap
import org.quartz.Scheduler
import org.quartz.SimpleTrigger
import org.quartz.TriggerKey
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.bean.override.mockito.MockitoBean

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class DomainHealthCheckJobTest
    @Autowired
    constructor(
        private val domainService: DomainService,
        private val activityLogService: ActivityLogService,
        private val job: DomainHealthCheckJob,
        private val scheduler: Scheduler,
        private val baseConfiguration: SolidblocksBaseConfiguration,
    ) {
        @MockitoBean
        val dnsValidator: DnsValidator = mock()

        private fun trigger(domain: DomainEntity) =
            scheduler.getTrigger(
                TriggerKey.triggerKey("DomainHealthCheckJob", jobGroupName(domain)),
            ) as SimpleTrigger

        private fun runCheck(
            domain: DomainEntity,
            pointsTo: Boolean,
        ) {
            `when`(dnsValidator.pointsTo(anyString(), anyList(), anyList())).thenReturn(pointsTo)
            job.executeForEntity(domain, JobDataMap())
        }

        @Test
        fun `a health change is logged, an unchanged or first result is not`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "watched.example.com", adminPermissions())

            // activity_log has no domain column, so the entries hang off the tenant's log
            fun healthChanges() =
                activityLogService
                    .logs(adminPermissions(), tenant.id)
                    .entries
                    .filter { it.line.contains("health changed") }

            runCheck(domain, pointsTo = false)
            healthChanges() shouldBe emptyList()

            runCheck(domain, pointsTo = false)
            healthChanges() shouldBe emptyList()

            runCheck(domain, pointsTo = true)
            val entry = healthChanges().single()
            entry.line shouldBe "${domain.logText()} health changed from unhealthy to healthy"
            entry.severity shouldBe ActivityLogSeverity.info
        }

        @Test
        fun `a failing check speeds the trigger up, a healthy one slows it back down`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "example.com", adminPermissions())

            trigger(domain).repeatInterval shouldBe baseConfiguration.healthCheckInterval * 1000L

            runCheck(domain, pointsTo = false)
            trigger(domain).repeatInterval shouldBe baseConfiguration.healthCheckFailedInterval * 1000L

            runCheck(domain, pointsTo = true)
            trigger(domain).repeatInterval shouldBe baseConfiguration.healthCheckInterval * 1000L
        }

        @Test
        fun `an unchanged result does not reset the trigger`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "stable.example.com", adminPermissions())

            runCheck(domain, pointsTo = false)
            val nextFireTime = trigger(domain).nextFireTime

            runCheck(domain, pointsTo = false)

            trigger(domain).nextFireTime shouldBe nextFireTime
        }
    }
