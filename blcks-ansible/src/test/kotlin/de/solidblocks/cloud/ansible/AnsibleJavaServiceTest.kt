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

    /**
     * The visit document the example answers with. Asked for as json, not as the page: the page is
     * what the example shows a person, and its wording belongs to the example rather than to this
     * test.
     *
     * Spring boots for a few seconds after the unit starts, so this polls.
     */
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

    /**
     * The application answers, counts, and says where it keeps the count. This role links no
     * database, so the count stays in the process.
     */
    private fun JsonNode.shouldBeAVisitCountedInMemory() {
        this["visited"].asLong() shouldBeGreaterThan 0
        this["storage"]["kind"].asText() shouldBe "memory"
    }

    /**
     * The last ECS document in [journal]. The unit's journal holds the jvm's own plain lines
     * before the logging system takes over, so the json starts partway down and each entry is
     * prefixed with the syslog header journalctl prints.
     */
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
        apply(vm, JavaServiceRole("visits", zip = RoleFile.of(example.distZip), zipBin = "dist/bin/java-spring-example"))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "ps -o user= -C java") shouldBe "visits"
    }

    /**
     * The undeploy stops the service and keeps everything it needs to run again: the caller that
     * asks for it holds no artifact any more, so the role must take the service off the machine
     * without one and start it again from what is still there.
     */
    @Test
    fun `an undeploy stops and disables the service, and a later deploy starts it again`(vm: LibvirtWrapper.LibVirtVm) {
        val role = JavaServiceRole("visits", jar = RoleFile.of(example.jar))
        apply(vm, role)
        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()

        // `is-active` and `is-enabled` answer non-zero for a service that is neither, and the
        // ssh helper asserts the exit code, so the state is read rather than exited on
        apply(vm, role.undeployed())

        ssh(vm, "systemctl is-active visits.service || true") shouldBe "inactive"
        // stopped alone would leave the unit wanted by multi-user.target, and the next boot
        // would start the service again
        ssh(vm, "systemctl is-enabled visits.service || true") shouldBe "disabled"
        ssh(vm, "ps -o user= -C java || true") shouldBe ""
        // what makes the service startable again is still there: the application, its
        // configuration and the unit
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
        // Read as a document rather than matched as a substring: what the shipper reads off
        // a record is these field *paths*, and spring boot spells them as nested objects
        // (`log: {level}`), not as the dotted keys the ECS field names are written with.
        val record = lastEcsRecord(ssh(vm, "sudo journalctl -u visits.service --no-pager"))
        record.at("/ecs/version").asText() shouldNotBe ""
        record.at("/log/level").asText() shouldNotBe ""
        record.at("/log/logger").asText() shouldNotBe ""

        // the file is written either way, so turning the switch off takes the property away
        // rather than leaving the application logging json nobody asked for any more
        apply(vm, JavaServiceRole("visits", jar = RoleFile.of(example.jar)))

        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()
        ssh(vm, "sudo cat $properties") shouldNotContain "logging.structured.format.console"
    }

    /**
     * What a delete of the deployment comes to on the machine, driven the way the destroy job
     * drives it: [Ansible.removeRoles] rather than a role told by hand to be absent. It reads
     * [JavaServiceRole.removalVars], so the role's own undeploy path is what runs - the service
     * stops and what it needs to run again stays.
     *
     * The undeploy itself is covered above; what this adds is that the removal plumbing reaches it.
     */
    @Test
    fun `removeRoles drives the role's undeploy`(vm: LibvirtWrapper.LibVirtVm) {
        val role = JavaServiceRole("visits", jar = RoleFile.of(example.jar))
        apply(vm, role)
        awaitVisitJson(vm.ip).shouldBeAVisitCountedInMemory()

        Ansible().removeRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey), listOf(role))

        ssh(vm, "systemctl is-active visits.service || true") shouldBe "inactive"
        ssh(vm, "systemctl is-enabled visits.service || true") shouldBe "disabled"
        // kept, so a later deploy starts the service again from what is still there
        ssh(vm, "test -e /opt/visits && echo kept || echo gone") shouldBe "kept"
        ssh(vm, "getent passwd visits > /dev/null && echo kept || echo gone") shouldBe "kept"

        // removing twice removes nothing twice
        Ansible().removeRoles(Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey), listOf(role))
        ssh(vm, "systemctl is-active visits.service || true") shouldBe "inactive"
    }
}
