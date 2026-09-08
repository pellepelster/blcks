package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.domain.model.DnsEntryHealth
import de.solidblocks.cloud.backend.domain.model.DnsEntryResponse
import de.solidblocks.cloud.backend.domain.model.DnsEntryType
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.collections.shouldContainExactly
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

        private fun controller(resolver: (String) -> List<InetAddress>) =
            DomainsController(domainService, configuration, DnsValidator(resolver))

        @Test
        fun `getDomainVerification reports an OK A and AAAA entry when the domain points at the controller`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "example.com", adminPermissions())
            val controller = controller { listOf(InetAddress.getByName("192.0.2.1"), InetAddress.getByName("2001:db8::1")) }

            val response = controller.verify(tenantPrincipal(tenant), domain.id.uuid)

            response.entries shouldContainExactly
                listOf(
                    DnsEntryResponse(DnsEntryType.A, "192.0.2.1", DnsEntryHealth.OK, listOf("192.0.2.1")),
                    DnsEntryResponse(
                        DnsEntryType.AAAA,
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
            val controller = controller { throw UnknownHostException(it) }

            val response = controller.verify(tenantPrincipal(tenant), domain.id.uuid)

            response.entries.map { it.health } shouldContainExactly
                listOf(DnsEntryHealth.MISSING, DnsEntryHealth.MISSING)
            response.entries.map { it.type } shouldContainExactly listOf(DnsEntryType.A, DnsEntryType.AAAA)
        }

        @Test
        fun `getDomainVerification reports a MISMATCH entry when the domain resolves elsewhere`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainService.create(tenant.id, "wrong.example.com", adminPermissions())
            val controller = controller { listOf(InetAddress.getByName("198.51.100.1")) }

            val response = controller.verify(tenantPrincipal(tenant), domain.id.uuid)

            response.entries.first() shouldBe
                DnsEntryResponse(DnsEntryType.A, "192.0.2.1", DnsEntryHealth.MISMATCH, listOf("198.51.100.1"))
            response.entries.last().health shouldBe DnsEntryHealth.MISSING
        }
    }
