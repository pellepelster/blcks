package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
class DomainServiceTest
    @Autowired
    constructor(
        private val domainService: DomainService,
        private val activityLogService: ActivityLogService,
        private val scheduler: Scheduler,
        private val baseConfiguration: SolidblocksBaseConfiguration,
    ) {
        @Test
        fun `create persists the canonical lowercase domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainService.create(tenant.id, "  Example.COM ", adminPermissions())

            domain.name shouldBe DomainName("example.com")
            domain.tenant.id shouldBe tenant.id

            val listed = domainService.list(tenant.id, adminPermissions())
            listed shouldHaveSize 1
            domainService.get(listed.single().id, adminPermissions())?.name shouldBe DomainName("example.com")
        }

        @Test
        fun `create writes an activity log entry`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainService.create(tenant.id, "logged.example.com", adminPermissions())

            // the entry is filed under the domain, and under the tenant it belongs to
            activityLogService.logs(adminPermissions(), tenant.id).items.map { it.line } shouldContain
                "${domain.logText()} created"
        }

        @Test
        fun `create schedules the recurring domain health check job`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainService.create(tenant.id, "health-checked.example.com", adminPermissions())

            scheduler.hasJob("DomainHealthCheckJob", domain) shouldBe true
        }

        @Test
        fun `delete removes the domain, its name and its jobs`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "example.com", adminPermissions())

            domainService.delete(domain.id, adminPermissions()) shouldBe true

            domainService.get(domain.id, adminPermissions()) shouldBe null
            scheduler.hasJob("DomainHealthCheckJob", domain) shouldBe false
            scheduler.hasJob("DomainDiffJob", domain) shouldBe false
            // the name is free again, which is the whole point of deleting the row
            domainService.create(tenant.id, "example.com", adminPermissions()).name shouldBe DomainName("example.com")
        }

        @Test
        fun `delete keeps the log entry that says the domain is gone`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "logged.example.com", adminPermissions())

            domainService.delete(domain.id, adminPermissions()) shouldBe true

            // fk_activity_log_domain sets the reference to null, so the line stays under the tenant
            activityLogService.logs(adminPermissions(), tenant.id).items.map { it.line } shouldContain
                "${domain.logText()} deleted"
        }

        @Test
        fun `delete refuses a domain a service serves and names it`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = domainService.create(fixture.tenant.id, "served.example.com", adminPermissions())
            domainService.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())

            val exception =
                shouldThrow<ValidationErrorsException> {
                    domainService.delete(domain.id, adminPermissions())
                }

            val error = exception.errors.single()
            error.code shouldBe ErrorCodes.DOMAIN_IN_USE
            error.message shouldContain fixture.service.name.name
            error.message shouldContain fixture.environment.name.name

            domainService.get(domain.id, adminPermissions()) shouldNotBe null
            // the refusal rolls its own log entry back, so nothing says the domain was deleted
            activityLogService.logs(adminPermissions(), fixture.tenant.id).items.map { it.line } shouldNotContain
                "${domain.logText()} deleted"
        }

        @Test
        fun `delete answers false for a domain that is not there`(modelTestbed: ModelTestbed) {
            modelTestbed.tenantFixture()

            domainService.delete(DomainId(UUID.randomUUID()), adminPermissions()) shouldBe false
        }

        @Test
        fun `create rejects a name that is not an rfc conformant domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val exception =
                shouldThrow<ValidationErrorsException> {
                    domainService.create(tenant.id, "not_a_domain", adminPermissions())
                }
            exception.errors.single().code shouldBe ErrorCodes.PATTERN
        }

        /**
         * Every name below the root domain resolves to the platform, so registering one would let a
         * tenant serve its page under another tenant's page host, or under a host of the platform.
         */
        @Test
        fun `create rejects a name below the platform's root domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val root = baseConfiguration.rootDomain

            listOf(root, "blog.acme.$root", "shop.default.acme.$root", "api.$root", "Blog.Acme.${root.uppercase()}")
                .forEach { name ->
                    val exception =
                        shouldThrow<ValidationErrorsException> {
                            domainService.create(tenant.id, name, adminPermissions())
                        }
                    exception.errors.single().code shouldBe ErrorCodes.NAME_RESERVED
                    exception.errors.single().field shouldBe "name"
                }

            // nothing of a refused domain is made, and a name that only ends in the same letters is fine
            domainService.list(tenant.id, adminPermissions()) shouldHaveSize 0
            domainService.create(tenant.id, "not$root", adminPermissions()).name shouldBe DomainName("not$root")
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
            exception.errors.single().code shouldBe ErrorCodes.NAME_TAKEN
        }
    }
