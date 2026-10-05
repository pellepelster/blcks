package de.solidblocks.cloud.ansible

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.roles.JavaServiceRole
import de.solidblocks.cloud.ansible.roles.RoleFile
import de.solidblocks.cloud.ansible.roles.TypedRole
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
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
        role: TypedRole,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
            listOf(role),
        )
    }

    private fun awaitVisitJson(ip: String): JsonNode {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
        val request =
            HttpRequest
                .newBuilder(URI("http://$ip:8080/"))
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(5))
                .build()
        val deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos()
        var lastFailure: Exception? = null
        while (System.nanoTime() < deadline) {
            try {
                val response = client.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() == 200) return ObjectMapper().readTree(response.body())
            } catch (e: Exception) {
                lastFailure = e
            }
            Thread.sleep(2000)
        }
        throw AssertionError("the service never answered on http://$ip:8080/", lastFailure)
    }

    private fun JsonNode.shouldBeAVisitCountedInMemory() {
        this["visited"].asLong() shouldBeGreaterThan 0
        this["storage"]["kind"].asText() shouldBe "memory"
    }

    private fun lastEcsRecord(journal: String): JsonNode {
        val line =
            journal
                .lines()
                .mapNotNull { line -> line.substringAfter('{', "").let { if (it.isEmpty()) null else "{$it" } }
                .lastOrNull { it.contains("\"@timestamp\"") }
                ?: throw AssertionError("the journal holds no ECS json:\n$journal")

        return ObjectMapper().readTree(line)
    }

    @Test
    fun `runs a standalone jar as a systemd service`(vm: LibvirtWrapper.LibVirtVm) {
        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar)))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "ps -o user= -C java") shouldBe "visits"
    }

    @Test
    fun `runs an application zip as a systemd service`(vm: LibvirtWrapper.LibVirtVm) {
        apply(vm, JavaServiceRole("visits", zip = RoleFile.of(example.distZip), zipBin = "java-spring-wuphf/bin/java-spring-wuphf"))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "ps -o user= -C java") shouldBe "visits"
    }

    @Test
    fun `an undeploy stops and disables the service, and a later deploy starts it again`(vm: LibvirtWrapper.LibVirtVm) {
        val role = JavaServiceRole("visits", jar = RoleFile.of(example.jar))
        apply(vm, role)
        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()

        apply(vm, role.undeployed())

        ssh(vm, "systemctl is-active visits.service || true") shouldBe "inactive"
        ssh(vm, "systemctl is-enabled visits.service || true") shouldBe "disabled"
        ssh(vm, "ps -o user= -C java || true") shouldBe ""
        ssh(vm, "sudo test -f /opt/visits/service.jar && echo kept") shouldBe "kept"
        ssh(vm, "sudo test -f /opt/visits/config/environment && echo kept") shouldBe "kept"

        apply(vm, role)

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "systemctl is-enabled visits.service") shouldBe "enabled"
    }

    @Test
    fun `the structured logging switch reaches the application, and taking it back removes it`(vm: LibvirtWrapper.LibVirtVm) {
        val properties = "/opt/visits/config/application.properties"

        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar), structuredLogging = true))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "sudo cat $properties") shouldContain "logging.structured.format.console=ecs"
        val record = lastEcsRecord(ssh(vm, "sudo journalctl -u visits.service --no-pager"))
        record.at("/ecs/version").asText() shouldNotBe ""
        record.at("/log/level").asText() shouldNotBe ""
        record.at("/log/logger").asText() shouldNotBe ""

        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar)))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "sudo cat $properties") shouldNotContain "logging.structured.format.console"
    }

    @Test
    fun `the metrics switch attaches the exporter on the loopback, and taking it back removes it`(vm: LibvirtWrapper.LibVirtVm) {
        val port = JavaServiceRole.DEFAULT_METRICS_PORT

        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar), metricsPort = port))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()

        val metrics = ssh(vm, "curl -sf http://localhost:$port/metrics")
        metrics shouldContain "jvm_memory_used_bytes"
        metrics shouldContain "jvm_gc_collection_seconds"
        metrics shouldContain "jvm_threads_current"
        metrics shouldContain "jvm_classes_currently_loaded"
        metrics shouldNotContain "java_lang_"

        ssh(vm, "curl -sf --max-time 5 http://${vm.ip}:$port/metrics >/dev/null 2>&1; echo $?") shouldNotBe "0"

        ssh(vm, "sudo stat -c %U:%G:%a /opt/visits/jmx-exporter.jar") shouldBe "root:visits:640"

        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar)))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "test -e /opt/visits/jmx-exporter.jar && echo kept || echo gone") shouldBe "gone"
        ssh(vm, "sudo cat /opt/visits/config/environment") shouldNotContain "JAVA_TOOL_OPTIONS"
        ssh(vm, "curl -sf --max-time 5 http://localhost:$port/metrics >/dev/null 2>&1; echo $?") shouldNotBe "0"
    }

    @Test
    fun `removeRoles drives the role's undeploy`(vm: LibvirtWrapper.LibVirtVm) {
        val role = JavaServiceRole("visits", jar = RoleFile.of(example.jar))
        apply(vm, role)
        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()

        Ansible().removeRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey), listOf(role))

        ssh(vm, "systemctl is-active visits.service || true") shouldBe "inactive"
        ssh(vm, "systemctl is-enabled visits.service || true") shouldBe "disabled"
        ssh(vm, "test -e /opt/visits && echo kept || echo gone") shouldBe "kept"
        ssh(vm, "getent passwd visits > /dev/null && echo kept || echo gone") shouldBe "kept"

        Ansible().removeRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey), listOf(role))
        ssh(vm, "systemctl is-active visits.service || true") shouldBe "inactive"
    }
}
