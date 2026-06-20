package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.extension.LibVirtWrapper
import de.solidblocks.cloud.ansible.kotest.acceptSuperuserLogin
import de.solidblocks.cloud.ansible.kotest.containDog
import de.solidblocks.cloud.ansible.kotest.createDogsTable
import de.solidblocks.cloud.ansible.kotest.insertDog
import de.solidblocks.cloud.ansible.kotest.isListeningOn
import de.solidblocks.cloud.ansible.kotest.postgresConnection
import de.solidblocks.cloud.ansible.kotest.shouldHaveServerMajorVersion
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import io.kotest.matchers.should
import io.kotest.matchers.shouldNot
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(LibVirtVmExtension::class)
class AnsiblePostgresStandaloneTest {
    val wiremock = WireMockServer(options().dynamicPort())

    init {
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
        wiremock.start()
    }

    @Test
    fun `installs two postgres instances of different versions side by side`(vm: LibVirtWrapper.LibVirtVm) {
        val roles =
            listOf(
                PostgresStandaloneRole(
                    "alpha",
                    "/data/a",
                    "alpha-secret",
                ),
                PostgresStandaloneRole(
                    "beta",
                    "/data/b",
                    "beta-secret",
                    port = 5433,
                    version = 17,
                ),
            )

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.privateKey),
            roles,
            httpNotifyUrl = "http://localhost:${wiremock.port()}/ansible/events",
        )

        vm.ip isListeningOn 5432
        vm.ip isListeningOn 5433

        vm.ip should acceptSuperuserLogin(5432, "alpha-secret")
        vm.ip should acceptSuperuserLogin(5433, "beta-secret")

        vm.ip.postgresConnection(5432, "rds", "alpha-secret").shouldHaveServerMajorVersion(18)
        vm.ip.postgresConnection(5433, "rds", "beta-secret").shouldHaveServerMajorVersion(17)
    }

    @Test
    fun `rotates superuser password`(vm: LibVirtWrapper.LibVirtVm) {
        val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

        val role = PostgresStandaloneRole(generateTestId(), "/data", "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.privateKey),
            listOf(role),
            httpNotifyUrl = notifyUrl,
        )
        vm.ip should acceptSuperuserLogin(5432, "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.privateKey),
            listOf(role.copy(password = "second-secret")),
            httpNotifyUrl = notifyUrl,
        )

        vm.ip should acceptSuperuserLogin(5432, "second-secret")
        vm.ip shouldNot acceptSuperuserLogin(5432, "first-secret")
    }

    @Test
    fun `auto starts after reboot`(
        vm: LibVirtWrapper.LibVirtVm,
        testBed: LibVirtVmTestbed,
    ) {
        val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.privateKey),
            listOf(PostgresStandaloneRole(generateTestId(), "/data", "first-secret")),
            httpNotifyUrl = notifyUrl,
        )

        vm.ip.postgresConnection(5432, "rds", "first-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        val rebootedVm = testBed.reboot(vm)
        rebootedVm.ip.postgresConnection(5432, "rds", "first-secret") should containDog("rex")
    }
}
