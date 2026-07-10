package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.kotest.acceptSuperuserLogin
import de.solidblocks.cloud.ansible.kotest.containDog
import de.solidblocks.cloud.ansible.kotest.createDogsTable
import de.solidblocks.cloud.ansible.kotest.insertDog
import de.solidblocks.cloud.ansible.kotest.isListeningOn
import de.solidblocks.cloud.ansible.kotest.postgresConnection
import de.solidblocks.cloud.ansible.kotest.shouldHaveServerMajorVersion
import de.solidblocks.cloud.ansible.roles.PostgresStandaloneRole
import de.solidblocks.provider.libvirt.LibvirtWrapper
import io.kotest.matchers.should
import io.kotest.matchers.shouldNot
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsiblePostgresStandaloneTest {
    val wiremock = WireMockServer(options().dynamicPort())

    init {
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
        wiremock.start()
    }

    val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

    @Test
    fun `installs two postgres instances of different versions side by side`(vm: LibvirtWrapper.LibVirtVm) {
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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            roles,
            notifyUrl,
        )

        vm.ip isListeningOn 5432
        vm.ip isListeningOn 5433

        vm.ip should acceptSuperuserLogin(5432, "alpha-secret")
        vm.ip should acceptSuperuserLogin(5433, "beta-secret")

        vm.ip.postgresConnection(5432, "rds", "alpha-secret").shouldHaveServerMajorVersion(18)
        vm.ip.postgresConnection(5433, "rds", "beta-secret").shouldHaveServerMajorVersion(17)
    }

    @Test
    fun `rotates superuser password`(vm: LibvirtWrapper.LibVirtVm) {
        val role = PostgresStandaloneRole(generateTestId(), "/data", "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role),
            notifyUrl,
        )
        vm.ip should acceptSuperuserLogin(5432, "first-secret")

        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role.copy(password = "second-secret")),
            httpNotifyUrl = notifyUrl,
        )

        vm.ip should acceptSuperuserLogin(5432, "second-secret")
        vm.ip shouldNot acceptSuperuserLogin(5432, "first-secret")
    }

    @Test
    fun `auto starts after reboot`(
        vm: LibvirtWrapper.LibVirtVm,
        testBed: LibVirtVmTestbed,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(PostgresStandaloneRole(generateTestId(), "/data", "first-secret")),
            notifyUrl,
        )

        vm.ip.postgresConnection(5432, "rds", "first-secret").apply {
            createDogsTable()
            insertDog("rex")
        }

        val rebootedVm = testBed.reboot(vm)
        rebootedVm.ip.postgresConnection(5432, "rds", "first-secret") should containDog("rex")
    }
}
