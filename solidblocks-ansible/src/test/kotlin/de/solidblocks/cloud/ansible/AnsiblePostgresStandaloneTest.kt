package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtWrapper
import de.solidblocks.cloud.ansible.kotest.acceptSuperuserLogin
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
    fun `rotates superuser password`(vm: LibVirtWrapper.Vm) {
        val notifyUrl = "http://localhost:${wiremock.port()}/ansible/events"

        val postgresStandaloneRole = PostgresStandaloneRole(generateTestId(), "/data", "first-secret")

        Ansible().applyRoles(
            vm,
            listOf(postgresStandaloneRole),
            httpNotifyUrl = notifyUrl,
        )
        vm.ip should acceptSuperuserLogin(5432, "first-secret")

        Ansible().applyRoles(
            vm,
            listOf(postgresStandaloneRole.copy(password = "second-secret")),
            httpNotifyUrl = notifyUrl,
        )

        vm.ip should acceptSuperuserLogin(5432, "second-secret")
        vm.ip shouldNot acceptSuperuserLogin(5432, "first-secret")
    }
}
