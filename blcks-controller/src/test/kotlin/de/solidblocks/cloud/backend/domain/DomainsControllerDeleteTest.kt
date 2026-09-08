package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

/**
 * The delete endpoint at the controller level: what each outcome of [DomainService.delete] becomes
 * on the wire. The dns validator is never reached on this path, so its resolver answers nothing.
 */
@BackendServiceTest
@DisableJobs
class DomainsControllerDeleteTest
    @Autowired
    constructor(
        private val domainService: DomainService,
    ) {
        private val controller =
            DomainsController(
                domainService,
                SolidblocksAddressesConfiguration(
                    ipAddressesV4 = listOf("192.0.2.1"),
                    ipAddressesV6 = listOf("2001:db8::1"),
                ),
                DnsValidator { emptyList() },
            )

        @Test
        fun `deleteDomain removes the domain`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "example.com", adminPermissions())

            controller.delete(tenantPrincipal(tenant), domain.id.uuid)

            domainService.get(domain.id, adminPermissions()) shouldBe null
        }

        @Test
        fun `deleteDomain answers not found for a domain that is not the tenant's`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val other = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(other.id, "example.com", adminPermissions())

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.delete(tenantPrincipal(tenant), domain.id.uuid)
                }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
            domainService.get(domain.id, adminPermissions()).shouldNotBeNull()
        }

        @Test
        fun `deleteDomain answers not found for an unknown id`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.delete(tenantPrincipal(tenant), UUID.randomUUID())
                }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `deleteDomain refuses a domain a service serves`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = domainService.create(fixture.tenant.id, "served.example.com", adminPermissions())
            domainService.assign(domain.id, fixture.service.id, fixture.environment.id, adminPermissions())

            // a validation error, which the exception handler answers as 400 with the message
            val exception =
                shouldThrow<ValidationErrorsException> {
                    controller.delete(tenantPrincipal(fixture.tenant), domain.id.uuid)
                }

            exception.errors.single().code shouldBe ErrorCodes.DOMAIN_IN_USE
            domainService.get(domain.id, adminPermissions()).shouldNotBeNull()
        }
    }
