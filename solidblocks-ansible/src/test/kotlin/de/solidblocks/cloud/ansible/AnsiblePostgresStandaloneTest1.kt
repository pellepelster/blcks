package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtWrapper
import de.solidblocks.cloud.ansible.kotest.acceptSuperuserLogin
import de.solidblocks.cloud.ansible.kotest.portIsOpen
import io.kotest.matchers.should
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(LibVirtVmExtension::class)
class AnsiblePostgresStandaloneTest1 {
    val wiremock = WireMockServer(options().dynamicPort())

    init {
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
        wiremock.start()
    }

    /*

    @Test
    fun `installs two postgres instances of different versions side by side`(vm: LibVirtWrapper.Vm) {
        val instances =
            listOf(
                Role(
                    "blcks.cloud.postgres_standalone",
                    mapOf(
                        "postgres_standalone_version" to "18",
                        "postgres_standalone_instance" to "alpha",
                        "postgres_standalone_data_dir" to "/data/postgres/alpha",
                        "postgres_standalone_port" to "5432",
                        "postgres_standalone_superuser_password" to "alpha-secret",
                    ),
                ),
                Role(
                    "blcks.cloud.postgres_standalone",
                    mapOf(
                        "postgres_standalone_version" to "17",
                        "postgres_standalone_instance" to "beta",
                        "postgres_standalone_data_dir" to "/data/postgres/beta",
                        "postgres_standalone_port" to "5433",
                        "postgres_standalone_superuser_password" to "beta-secret",
                    ),
                ),
            )

        try {
            Ansible().applyRoles(
                vm,
                roles = instances,
                httpNotifyUrl = "http://localhost:${wiremock.port()}/ansible/events",
            )

            vm.ip should portIsOpen(5432)
            vm.ip should portIsOpen(5433)

            vm.ip should acceptSuperuserLogin(5432, "alpha-secret")
            vm.ip should acceptSuperuserLogin(5433, "beta-secret")
        } finally {
            wiremock.stop()
        }
    }*/
}
