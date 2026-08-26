package de.solidblocks.cloud.ansible

import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.RoleFile
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleJavaServiceTest {
    private val example = JavaSpringExample.ensureBuilt()

    private fun apply(
        vm: LibvirtWrapper.LibVirtVm,
        role: JavaServiceRole,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role),
        )
    }

    // spring boots for a few seconds after the unit starts, so poll
    private fun awaitVisitPage(ip: String): String {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
        val request = HttpRequest.newBuilder(URI("http://$ip:8080/")).timeout(Duration.ofSeconds(5)).build()
        val deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos()
        var lastFailure: Exception? = null
        while (System.nanoTime() < deadline) {
            try {
                val response = client.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() == 200) return response.body()
            } catch (e: Exception) {
                lastFailure = e
            }
            Thread.sleep(2000)
        }
        throw AssertionError("the service never answered on http://$ip:8080/", lastFailure)
    }

    @Test
    fun `runs a standalone jar as a systemd service`(vm: LibvirtWrapper.LibVirtVm) {
        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar)))

        awaitVisitPage(vm.ip) shouldContain "visited"
        ssh(vm, "ps -o user= -C java") shouldBe "visits"
    }

    @Test
    fun `runs an application zip as a systemd service`(vm: LibvirtWrapper.LibVirtVm) {
        apply(vm, JavaServiceRole("visits", zip = RoleFile.of(example.distZip), zipBin = "dist/bin/java-spring-example"))

        awaitVisitPage(vm.ip) shouldContain "visited"
        ssh(vm, "ps -o user= -C java") shouldBe "visits"
    }

    @Test
    fun `the structured logging switch reaches the application, and taking it back removes it`(vm: LibvirtWrapper.LibVirtVm) {
        val properties = "/opt/visits/config/application.properties"

        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar), structuredLogging = true))

        awaitVisitPage(vm.ip) shouldContain "visited"
        ssh(vm, "sudo cat $properties") shouldContain "logging.structured.format.console=ecs"
        // where spring boot looks relative to the working directory the unit sets
        ssh(vm, "sudo journalctl -u visits.service --no-pager") shouldContain "\"ecs.version\""

        // the file is written either way, so turning the switch off takes the property away
        // rather than leaving the application logging json nobody asked for any more
        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar)))

        awaitVisitPage(vm.ip) shouldContain "visited"
        ssh(vm, "sudo cat $properties") shouldNotContain "logging.structured.format.console"
    }
}
