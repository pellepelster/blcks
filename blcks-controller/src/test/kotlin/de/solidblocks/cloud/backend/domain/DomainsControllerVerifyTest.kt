package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.domain.model.DnsEntryHealth
import de.solidblocks.cloud.backend.domain.model.DnsEntryResponse
import de.solidblocks.cloud.backend.domain.model.DnsEntryType
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class DomainsControllerVerifyTest
    @Autowired
    constructor(
        private val domainsService: DomainsService,
    ) {
        // a fixed pair of addresses, so the checks do not depend on the test host's network
        private val configuration =
            SolidblocksBaseConfiguration(
                ipAddressesV4 = listOf("192.0.2.1"),
                ipAddressesV6 = listOf("2001:db8::1"),
            )

        private fun controller(resolver: (String) -> List<InetAddress>) =
            DomainsController(domainsService, configuration, DnsValidator(resolver))

        private fun principal(tenant: TenantEntity) =
            SolidblocksJwtPrincipal(
                subject = UUID.randomUUID().toString(),
                email = "actor@blcks.local",
                groups = listOf("/${tenant.name.name}"),
                tenant = tenant.id,
                tenantName = tenant.name,
            )

        @Test
        fun `getDomainVerification reports an OK A and AAAA entry when the domain points at the controller`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainsService.create(tenant.id, "example.com", adminPermissions())
            val controller = controller { listOf(InetAddress.getByName("192.0.2.1"), InetAddress.getByName("2001:db8::1")) }

            val response = controller.verify(principal(tenant), domain.id.uuid)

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
            val domain = domainsService.create(tenant.id, "fresh.example.com", adminPermissions())
            val controller = controller { throw UnknownHostException(it) }

            val response = controller.verify(principal(tenant), domain.id.uuid)

            response.entries.map { it.health } shouldContainExactly
                listOf(DnsEntryHealth.MISSING, DnsEntryHealth.MISSING)
            response.entries.map { it.type } shouldContainExactly listOf(DnsEntryType.A, DnsEntryType.AAAA)
        }

        @Test
        fun `getDomainVerification reports a MISMATCH entry when the domain resolves elsewhere`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val domain = domainsService.create(tenant.id, "wrong.example.com", adminPermissions())
            val controller = controller { listOf(InetAddress.getByName("198.51.100.1")) }

            val response = controller.verify(principal(tenant), domain.id.uuid)

            response.entries.first() shouldBe
                DnsEntryResponse(DnsEntryType.A, "192.0.2.1", DnsEntryHealth.MISMATCH, listOf("198.51.100.1"))
            response.entries.last().health shouldBe DnsEntryHealth.MISSING
        }
    }
