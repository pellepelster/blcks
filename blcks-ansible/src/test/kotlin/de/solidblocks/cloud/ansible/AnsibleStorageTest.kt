package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.ansible.events.AnsibleEventParser
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.utils.runProcess
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.io.path.absolutePathString

@ExtendWith(LibVirtVmExtension::class)
@Tag("integration")
class AnsibleStorageTest {
    private val wiremock = WireMockServer(options().dynamicPort())

    private val notifyUrl get() = "http://localhost:${wiremock.port()}/ansible/events"

    @BeforeEach
    fun startNotifyEndpoint() {
        wiremock.start()
        wiremock.stubFor(post(urlMatching(".*")).willReturn(aResponse().withStatus(200)))
    }

    @AfterEach
    fun stopNotifyEndpoint() {
        wiremock.stop()
    }

    private fun apply(
        vm: LibvirtWrapper.LibVirtVm,
        role: StorageRole,
    ) {
        Ansible().applyRoles(
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile),
            listOf(role),
            notifyUrl,
        )
    }

    private fun singleFailure(): AnsibleEvent.Failed =
        wiremock
            .findAll(postRequestedFor(urlMatching(".*")))
            .map { AnsibleEventParser.parse(it.bodyAsString).event }
            .filterIsInstance<AnsibleEvent.Failed>()
            .single()

    private fun ssh(
        vm: LibvirtWrapper.LibVirtVm,
        command: String,
    ): String {
        val result =
            runProcess(
                listOf(
                    "ssh",
                    "-i",
                    vm.sshPrivateKeyFile.absolutePathString(),
                    "-o",
                    "BatchMode=yes",
                    "-o",
                    "StrictHostKeyChecking=no",
                    "-o",
                    "UserKnownHostsFile=/dev/null",
                    "${vm.user}@${vm.ip}",
                    command,
                ),
            )
        result.exitCode shouldBe 0
        return result.stdout.trim()
    }

    @Test
    fun `mounts the volume device at the volume dir`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)

        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))

        ssh(vm, "findmnt --noheadings --output FSTYPE --mountpoint /storage/volume") shouldBe "ext4"
    }

    @Test
    fun `fails when a foreign filesystem shadows the volume dir`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))

        // with the fstab entry unchanged and something mounted at the dir, the
        // mount module reports ok without touching the tmpfs - only the role's
        // final check can catch that the volume is not what is mounted there
        ssh(vm, "sudo umount /storage/volume && sudo mount -t tmpfs tmpfs /storage/volume")

        wiremock.resetRequests()
        shouldThrow<IllegalStateException> {
            apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))
        }
        singleFailure().msg.shouldNotBeNull() shouldContain "is not a mounted filesystem"
    }

    @Test
    fun `refuses local and volume directories that lie inside each other`(vm: LibvirtWrapper.LibVirtVm) {
        shouldThrow<IllegalStateException> {
            apply(vm, StorageRole("/dev/vdz", volumeDir = "/storage/volume", localDir = "/storage/volume/local"))
        }
        singleFailure().msg.shouldNotBeNull() shouldContain "must not lie inside each other"

        wiremock.resetRequests()
        shouldThrow<IllegalStateException> {
            apply(vm, StorageRole("/dev/vdz", volumeDir = "/storage/local/volume", localDir = "/storage/local"))
        }
        singleFailure().msg.shouldNotBeNull() shouldContain "must not lie inside each other"

        // a shared name prefix is not nesting: the run must get past the check
        // and only fail later on the device this VM does not have
        wiremock.resetRequests()
        shouldThrow<IllegalStateException> {
            apply(vm, StorageRole("/dev/vdz", volumeDir = "/storage/volume", localDir = "/storage/volume-local"))
        }
        singleFailure().msg.shouldNotBeNull() shouldContain "is not a block device"
    }
}
