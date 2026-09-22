package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.domain.model.DnsEntryHealth
import de.solidblocks.cloud.backend.domain.model.DnsEntryResponse
import de.solidblocks.cloud.backend.domain.model.DnsEntryType
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.net.InetAddress
import java.net.UnknownHostException

@BackendServiceTest
@DisableJobs
class DomainsControllerVerifyTest
    @Autowired
    constructor(
        private val domainService: DomainService,
    ) {
        // a fixed pair of addresses, so the checks do not depend on the test host's network
        private val configuration =
            SolidblocksAddressesConfiguration(
                ipAddressesV4 = listOf("192.0.2.1"),
                ipAddressesV6 = listOf("2001:db8::1"),
            )

        private fun controller(
            resolver: (String) -> List<InetAddress> = { throw UnknownHostException(it) },
            txt: (String) -> List<String> = { emptyList() },
        ) = DomainsController(domainService, configuration, DnsValidator(resolver, txt))

        /** The one TXT string the domain's record has to carry. */
        private fun token(domain: DomainEntity) = "blcks-verification=${domain.verificationToken}"

        private fun txtEntry(
            domain: DomainEntity,
            health: DnsEntryHealth,
            actual: List<String> = emptyList(),
        ) = DnsEntryResponse(DnsEntryType.TXT, "_blcks-verification.${domain.name.name}", token(domain), health, actual)

        @Test
        fun `getDomainVerification reports the TXT entry first, then an OK A and AAAA entry when the domain points at the controller`(
            modelTestbed: ModelTestbed,
        ) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "example.com", adminPermissions())
            val controller =
                controller({ listOf(InetAddress.getByName("192.0.2.1"), InetAddress.getByName("2001:db8::1")) })

            val response = controller.verification(tenantPrincipal(tenant), domain.id.uuid)

            response.verified.shouldBeNull()
            response.entries shouldContainExactly
                listOf(
                    txtEntry(domain, DnsEntryHealth.MISSING),
                    DnsEntryResponse(DnsEntryType.A, "example.com", "192.0.2.1", DnsEntryHealth.OK, listOf("192.0.2.1")),
                    DnsEntryResponse(
                        DnsEntryType.AAAA,
                        "example.com",
                        "2001:db8::1",
                        DnsEntryHealth.OK,
                        listOf("2001:db8:0:0:0:0:0:1"),
                    ),
                )
        }

        @Test
        fun `getDomainVerification reports MISSING entries when the domain does not resolve`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "fresh.example.com", adminPermissions())
            val controller = controller()

            val response = controller.verification(tenantPrincipal(tenant), domain.id.uuid)

            response.entries.map { it.health } shouldContainExactly
                listOf(DnsEntryHealth.MISSING, DnsEntryHealth.MISSING, DnsEntryHealth.MISSING)
            response.entries.map { it.type } shouldContainExactly listOf(DnsEntryType.TXT, DnsEntryType.A, DnsEntryType.AAAA)
        }

        @Test
        fun `getDomainVerification reports a MISMATCH entry when the domain resolves elsewhere`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "wrong.example.com", adminPermissions())
            val controller = controller({ listOf(InetAddress.getByName("198.51.100.1")) })

            val response = controller.verification(tenantPrincipal(tenant), domain.id.uuid)

            response.entries[1] shouldBe
                DnsEntryResponse(DnsEntryType.A, "wrong.example.com", "192.0.2.1", DnsEntryHealth.MISMATCH, listOf("198.51.100.1"))
            response.entries.last().health shouldBe DnsEntryHealth.MISSING
        }

        @Test
        fun `getDomainVerification reports a MISMATCH TXT entry with what the record holds`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "other-token.example.com", adminPermissions())
            val controller = controller(txt = { listOf("blcks-verification=someone-elses", "v=spf1 -all") })

            val response = controller.verification(tenantPrincipal(tenant), domain.id.uuid)

            response.entries.first() shouldBe
                txtEntry(domain, DnsEntryHealth.MISMATCH, listOf("blcks-verification=someone-elses", "v=spf1 -all"))
            // a read changes nothing
            domainService.get(domain.id, adminPermissions())!!.isVerified shouldBe false
        }

        @Test
        fun `verifyDomain marks the domain verified when the record carries its token`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "proven.example.com", adminPermissions())
            val asked = mutableListOf<String>()
            val controller =
                controller(txt = { name ->
                    asked += name
                    listOf(token(domain))
                })

            val response = controller.verify(tenantPrincipal(tenant), domain.id.uuid)

            asked.first() shouldBe "_blcks-verification.proven.example.com"
            response.verified.shouldNotBeNull()
            response.entries.first() shouldBe txtEntry(domain, DnsEntryHealth.OK, listOf(token(domain)))
            domainService.get(domain.id, adminPermissions())!!.isVerified shouldBe true
        }

        @Test
        fun `verifyDomain leaves the domain pending when the record is not there`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "unproven.example.com", adminPermissions())
            val controller = controller()

            val response = controller.verify(tenantPrincipal(tenant), domain.id.uuid)

            response.verified.shouldBeNull()
            response.entries.first().health shouldBe DnsEntryHealth.MISSING
            domainService.get(domain.id, adminPermissions())!!.isVerified shouldBe false
        }

        @Test
        fun `verifyDomain refuses a name another tenant holds verified`(modelTestbed: ModelTestbed) {
            val tenant1 = modelTestbed.tenantFixture().tenant
            val tenant2 = modelTestbed.tenantFixture().tenant
            val first = domainService.create(tenant1.id, "contested.example.com", adminPermissions())
            val second = domainService.create(tenant2.id, "contested.example.com", adminPermissions())
            domainService.verifyAsAdmin(first.id, adminPermissions())
            val controller = controller(txt = { listOf(token(second)) })

            val exception =
                shouldThrow<ValidationErrorsException> {
                    controller.verify(tenantPrincipal(tenant2), second.id.uuid)
                }

            exception.errors.single().code shouldBe ErrorCodes.NAME_TAKEN
            domainService.get(second.id, adminPermissions())!!.isVerified shouldBe false
        }
    }
