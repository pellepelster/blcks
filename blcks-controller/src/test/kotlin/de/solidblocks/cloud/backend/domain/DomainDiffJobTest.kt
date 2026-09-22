package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsRecordCheck
import de.solidblocks.cloud.backend.dns.DnsRecordType
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean

@BackendServiceTest
@DisableJobs
class DomainDiffJobTest
    @Autowired
    constructor(
        private val job: DomainDiffJob,
        private val domainService: DomainService,
        private val entityStatusService: EntityStatusService,
        private val activityLogService: ActivityLogService,
    ) {
        @MockitoBean
        val dnsValidator: DnsValidator = mock()

        private fun domain(
            modelTestbed: ModelTestbed,
            name: String = "${randomName("d")}.example.com",
        ) = domainService.create(modelTestbed.tenantFixture().tenant.id, name, adminPermissions())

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

        private fun statusOf(domain: DomainEntity) = entityStatusService.latest(domain).shouldNotBeNull().status

        private fun reread(domain: DomainEntity) = domainService.get(domain.id, adminPermissions()).shouldNotBeNull()

        @Test
        fun `a domain whose record is published is verified and idle`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            recordSays(domain, DnsCheckStatus.OK)
            entityStatusService.latest(domain) shouldBe null

            job.executeForEntity(domain, JobDataMap())

            statusOf(domain) shouldBe DomainStatus.idle
            reread(domain).isVerified shouldBe true
        }

        /** What the tenant reads: the domain says it was verified, without anyone pressing Verify. */
        @Test
        fun `verifying writes the activity log entry`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            recordSays(domain, DnsCheckStatus.OK)

            job.executeForEntity(domain, JobDataMap())

            activityLogService
                .logs(adminPermissions(), domain.tenant.id)
                .items
                .map { it.line } shouldContain "${domain.logText()} verified"
        }

        @Test
        fun `a domain with no record stays pending and says the record is missing`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            recordSays(domain, DnsCheckStatus.MISSING)

            job.executeForEntity(domain, JobDataMap())

            statusOf(domain) shouldBe DomainStatus.missing
            reread(domain).isVerified shouldBe false
        }

        /** A record carrying another token proves control no more than an absent one does. */
        @Test
        fun `a domain whose record carries another token stays pending`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            recordSays(domain, DnsCheckStatus.MISMATCH)

            job.executeForEntity(domain, JobDataMap())

            statusOf(domain) shouldBe DomainStatus.mismatch
            reread(domain).isVerified shouldBe false
        }

        /**
         * A hiccup of the resolver says nothing about the record. Reading it as a missing one would
         * report a domain that is set up correctly as broken, and write an entry for every hiccup.
         */
        @Test
        fun `a lookup that could not be answered leaves the status as it was`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            entityStatusService.updateStatus(domain, DomainStatus.missing)
            recordSays(domain, null)

            job.executeForEntity(domain, JobDataMap())

            statusOf(domain) shouldBe DomainStatus.missing
            reread(domain).isVerified shouldBe false
        }

        /**
         * Verification is a latch, so there is nothing left to reconcile - and a name that is proved
         * already should not cost a dns query every time the job fires.
         */
        @Test
        fun `a verified domain is idle without a lookup`(modelTestbed: ModelTestbed) {
            val domain = domainService.verifyAsAdmin(domain(modelTestbed).id, adminPermissions()).shouldNotBeNull()

            job.executeForEntity(domain, JobDataMap())

            statusOf(domain) shouldBe DomainStatus.idle
            verify(dnsValidator, never()).checkTxtOrNull(anyString(), anyString())
        }

        /**
         * Nothing this job does will make the name free, so the refusal is a status and not a throw:
         * thrown, it would mark the run failed every time the job fires.
         */
        @Test
        fun `a name another account holds verified is an error, not a failed run`(modelTestbed: ModelTestbed) {
            val name = "${randomName("d")}.example.com"
            val mine = domain(modelTestbed, name)
            // the other account registers the same name and proves it first
            domainService.verifyAsAdmin(domain(modelTestbed, name).id, adminPermissions())
            recordSays(mine, DnsCheckStatus.OK)

            job.executeForEntity(mine, JobDataMap())

            statusOf(mine) shouldBe DomainStatus.error
            reread(mine).isVerified shouldBe false
        }

        @Test
        fun `recovers a domain that was left in error`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            entityStatusService.updateStatus(domain, DomainStatus.error)
            recordSays(domain, DnsCheckStatus.OK)

            job.executeForEntity(domain, JobDataMap())

            statusOf(domain) shouldBe DomainStatus.idle
        }

        // activity_log has no domain column, so the entry has to hang off the tenant -
        // without that expansion the status write above would throw.
        @Test
        fun `records the transition on the tenant activity log`(modelTestbed: ModelTestbed) {
            val domain = domain(modelTestbed)
            entityStatusService.updateStatus(domain, DomainStatus.error)
            recordSays(domain, DnsCheckStatus.OK)

            job.executeForEntity(domain, JobDataMap())

            val entry =
                activityLogService
                    .logs(adminPermissions(), domain.tenant.id)
                    .items
                    .first { it.line.contains("status changed") }

            entry.line shouldBe "provisioner for ${domain.logText()} status changed from error to idle"
            entry.tenant?.id shouldBe domain.tenant.id
        }
    }
