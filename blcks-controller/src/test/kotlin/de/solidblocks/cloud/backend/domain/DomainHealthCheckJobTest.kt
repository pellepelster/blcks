package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksDomainsConfiguration
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsRecordCheck
import de.solidblocks.cloud.backend.dns.DnsRecordType
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.anyList
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.quartz.JobDataMap
import org.quartz.Scheduler
import org.quartz.SimpleTrigger
import org.quartz.TriggerKey
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean

@BackendServiceTest
@DisableJobs
class DomainHealthCheckJobTest
    @Autowired
    constructor(
        private val domainService: DomainService,
        private val activityLogService: ActivityLogService,
        private val job: DomainHealthCheckJob,
        private val scheduler: Scheduler,
        private val domainsConfiguration: SolidblocksDomainsConfiguration,
    ) {
        @MockitoBean
        val dnsValidator: DnsValidator = mock()

        private fun trigger(domain: DomainEntity) =
            scheduler.getTrigger(
                TriggerKey.triggerKey("DomainHealthCheckJob", jobGroupName(domain)),
            ) as SimpleTrigger

        private fun runCheck(
            domain: DomainEntity,
            pointsTo: Boolean?,
        ) {
            `when`(dnsValidator.pointsToOrNull(anyString(), anyList(), anyList())).thenReturn(pointsTo)
            job.executeForEntity(domain, JobDataMap())
        }

        /** The health the check leaves on [domain], which is what a reader of the console sees. */
        private fun healthOf(domain: DomainEntity) = domainService.get(domain.id, adminPermissions())!!.health.status

        /** A domain that is verified, the way one is once its record was found. */
        private fun verified(
            modelTestbed: ModelTestbed,
            name: String,
        ): DomainEntity {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, name, adminPermissions())
            return domainService.verifyAsAdmin(domain.id, adminPermissions())!!
        }

        /** What the resolver says about the verification record of [domain]; null is a failed lookup. */
        private fun recordSays(
            domain: DomainEntity,
            status: DnsCheckStatus?,
        ) {
            val name = DomainVerification.recordName(domain)
            val value = DomainVerification.recordValue(domain)
            `when`(dnsValidator.checkTxtOrNull(name, value))
                .thenReturn(status?.let { DnsRecordCheck(DnsRecordType.TXT, name, value, it, emptyList()) })
        }

        @Test
        fun `a verified domain that still publishes its record is healthy`(modelTestbed: ModelTestbed) {
            val domain = verified(modelTestbed, "kept.example.com")
            recordSays(domain, DnsCheckStatus.OK)

            runCheck(domain, pointsTo = true)

            healthOf(domain) shouldBe HealthStatus.healthy
        }

        /**
         * The record is what proves the tenant controls the name, so a verified domain that stopped
         * publishing it proves nothing any more - even while it still points here.
         */
        @Test
        fun `a verified domain that lost its record is unhealthy`(modelTestbed: ModelTestbed) {
            val domain = verified(modelTestbed, "lost.example.com")
            recordSays(domain, DnsCheckStatus.MISSING)

            runCheck(domain, pointsTo = true)

            healthOf(domain) shouldBe HealthStatus.unhealthy
        }

        /** A record carrying another value proves control no more than an absent one does. */
        @Test
        fun `a verified domain whose record carries another value is unhealthy`(modelTestbed: ModelTestbed) {
            val domain = verified(modelTestbed, "other.example.com")
            recordSays(domain, DnsCheckStatus.MISMATCH)

            runCheck(domain, pointsTo = true)

            healthOf(domain) shouldBe HealthStatus.unhealthy
        }

        /**
         * A lookup the resolver could not answer says nothing about the record. Reading it as a
         * missing one would report a domain that is set up correctly as broken.
         */
        @Test
        fun `a verification lookup that could not be answered is unknown, not unhealthy`(modelTestbed: ModelTestbed) {
            val domain = verified(modelTestbed, "resolverdown.example.com")
            recordSays(domain, null)

            runCheck(domain, pointsTo = true)

            healthOf(domain) shouldBe HealthStatus.unknown
        }

        /**
         * A name that does not exist points nowhere, which is unhealthy. A resolver that could not
         * answer says nothing, and must not report a domain that is set up correctly as broken.
         */
        @Test
        fun `an address lookup that could not be answered is unknown, not unhealthy`(modelTestbed: ModelTestbed) {
            val domain = verified(modelTestbed, "addressresolverdown.example.com")

            runCheck(domain, pointsTo = null)

            healthOf(domain) shouldBe HealthStatus.unknown
            // the record is not even asked for: the name has to be reachable first
            verify(dnsValidator, never()).checkTxtOrNull(anyString(), anyString())
        }

        /**
         * A pending domain has not published the record yet by definition, so it is not held to
         * one; otherwise every domain would be unhealthy from the moment it is created.
         */
        @Test
        fun `a domain that is not verified yet is not held to its record`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "pending.example.com", adminPermissions())

            runCheck(domain, pointsTo = true)

            healthOf(domain) shouldBe HealthStatus.healthy
            verify(dnsValidator, never()).checkTxtOrNull(anyString(), anyString())
        }

        /** A domain is verified once. Losing the record costs it its health, never its verification. */
        @Test
        fun `a lost record leaves the domain verified`(modelTestbed: ModelTestbed) {
            val domain = verified(modelTestbed, "stays.example.com")
            recordSays(domain, DnsCheckStatus.MISSING)

            runCheck(domain, pointsTo = true)

            val after = domainService.get(domain.id, adminPermissions())!!
            after.health.status shouldBe HealthStatus.unhealthy
            after.verified shouldBe domain.verified
            after.isVerified shouldBe true
        }

        @Test
        fun `a health change is logged, an unchanged or first result is not`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "watched.example.com", adminPermissions())

            // activity_log has no domain column, so the entries hang off the tenant's log
            fun healthChanges() =
                activityLogService
                    .logs(adminPermissions(), tenant.id)
                    .items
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

            trigger(domain).repeatInterval shouldBe domainsConfiguration.healthCheckInterval * 1000L

            runCheck(domain, pointsTo = false)
            trigger(domain).repeatInterval shouldBe domainsConfiguration.healthCheckFailedInterval * 1000L

            runCheck(domain, pointsTo = true)
            trigger(domain).repeatInterval shouldBe domainsConfiguration.healthCheckInterval * 1000L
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
