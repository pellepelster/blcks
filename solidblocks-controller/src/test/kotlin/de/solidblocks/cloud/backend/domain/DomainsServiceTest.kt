package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.model.entities.DomainName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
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
class DomainsServiceTest
    @Autowired
    constructor(
        private val domainsService: DomainsService,
        private val scheduler: Scheduler,
    ) {
        @Test
        fun `create persists the canonical lowercase domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainsService.create(tenant.id, "  Example.COM ", adminPermissions())

            domain.name shouldBe DomainName("example.com")
            domain.tenant shouldBe tenant.id

            val listed = domainsService.list(tenant.id, adminPermissions())
            listed shouldHaveSize 1
            domainsService.get(listed.single().id, adminPermissions())?.name shouldBe DomainName("example.com")
        }

        @Test
        fun `create schedules the recurring domain health check job`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val domain = domainsService.create(tenant.id, "health-checked.example.com", adminPermissions())

            scheduler.checkExists(JobKey.jobKey("DomainHealthCheckJob", domain.id.toString())) shouldBe true
        }

        @Test
        fun `create rejects a name that is not an rfc conformant domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val exception =
                shouldThrow<ValidationErrorsException> {
                    domainsService.create(tenant.id, "not_a_domain", adminPermissions())
                }
            exception.errors.single().code shouldBe "PATTERN"
        }

        @Test
        fun `create rejects a domain already registered by another tenant`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant

            domainsService.create(tenant1.id, "example.com", adminPermissions())

            val exception =
                shouldThrow<ValidationErrorsException> {
                    domainsService.create(tenant2.id, "example.com", adminPermissions())
                }
            exception.errors.single().code shouldBe "NAME_TAKEN"
        }
    }
