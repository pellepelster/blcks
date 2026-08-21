package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.entities.DomainName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.quartz.JobKey
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class DomainServiceTest
    @Autowired
    constructor(
        private val domainService: DomainService,
        private val activityLogService: ActivityLogService,
        private val scheduler: Scheduler,
    ) {
        @Test
        fun `create persists the canonical lowercase domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainService.create(tenant.id, "  Example.COM ", adminPermissions())

            domain.name shouldBe DomainName("example.com")
            domain.tenant shouldBe tenant.id

            val listed = domainService.list(tenant.id, adminPermissions())
            listed shouldHaveSize 1
            domainService.get(listed.single().id, adminPermissions())?.name shouldBe DomainName("example.com")
        }

        @Test
        fun `create writes an activity log entry`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainService.create(tenant.id, "logged.example.com", adminPermissions())

            // activity_log has no domain column, so the entry hangs off the tenant's log
            activityLogService.logs(adminPermissions(), tenant.id).entries.map { it.line } shouldContain
                "domain 'logged.example.com' (${domain.resourceId.id}) created"
        }

        @Test
        fun `create schedules the recurring domain health check job`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainService.create(tenant.id, "health-checked.example.com", adminPermissions())

            scheduler.checkExists(JobKey.jobKey("DomainHealthCheckJob", domain.id.toString())) shouldBe true
        }

        @Test
        fun `create rejects a name that is not an rfc conformant domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val exception =
                shouldThrow<ValidationErrorsException> {
                    domainService.create(tenant.id, "not_a_domain", adminPermissions())
                }
            exception.errors.single().code shouldBe "PATTERN"
        }

        @Test
        fun `create rejects a domain already registered by another tenant`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant

            domainService.create(tenant1.id, "example.com", adminPermissions())

            val exception =
                shouldThrow<ValidationErrorsException> {
                    domainService.create(tenant2.id, "example.com", adminPermissions())
                }
            exception.errors.single().code shouldBe "NAME_TAKEN"
        }
    }
