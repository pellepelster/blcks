package de.solidblocks.cloud.ansible

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlMatching
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import de.solidblocks.base.StorageType
import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.ansible.events.AnsibleEventParser
import de.solidblocks.cloud.ansible.extension.LibVirtVmExtension
import de.solidblocks.cloud.ansible.extension.LibVirtVmTestbed
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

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

    private fun volumeRole() = StorageRole(StorageType.VOLUME, LibvirtWrapper.DATA_DISK_DEVICE)

    @Test
    fun `mounts the volume at its own root and creates data and backup below it`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)

        apply(vm, volumeRole())

        ssh(vm, "findmnt --noheadings --output FSTYPE --mountpoint /storage/volume") shouldBe "ext4"
        ssh(vm, "test -d /storage/volume/data && test -d /storage/volume/backup && echo both") shouldBe "both"
    }

    @Test
    fun `local storage without a device is a directory on the machine's own disk`(vm: LibvirtWrapper.LibVirtVm) {
        apply(vm, StorageRole(StorageType.LOCAL))

        ssh(vm, "test -d /storage/local/data && test -d /storage/local/backup && echo both") shouldBe "both"
        // nothing is mounted there: the root disk is the storage
        ssh(vm, "findmnt --noheadings --mountpoint /storage/local > /dev/null; echo $?") shouldBe "1"
    }

    @Test
    fun `fails when a foreign filesystem shadows the storage root`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, volumeRole())

        // with the fstab entry unchanged and something mounted at the root, the
        // mount module reports ok without touching the tmpfs - only the role's
        // final check can catch that the volume is not what is mounted there
        ssh(vm, "sudo umount /storage/volume && sudo mount -t tmpfs tmpfs /storage/volume")

        wiremock.resetRequests()
        shouldThrow<IllegalStateException> {
            apply(vm, volumeRole())
        }
        singleFailure().msg.shouldNotBeNull() shouldContain "is not a mounted filesystem"
    }

    @Test
    fun `re-applying keeps what the storage root already holds`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, volumeRole())
        ssh(vm, "echo data | sudo tee /storage/volume/data/file.txt > /dev/null")

        // the filesystem is not recreated and the directories are not replaced,
        // so a machine whose storage already holds data keeps it
        apply(vm, volumeRole())

        ssh(vm, "sudo cat /storage/volume/data/file.txt") shouldBe "data"
    }

    @Test
    fun `fails when the device is not a block device`(vm: LibvirtWrapper.LibVirtVm) {
        shouldThrow<IllegalStateException> {
            apply(vm, StorageRole(StorageType.VOLUME, "/dev/vdz"))
        }
        singleFailure().msg.shouldNotBeNull() shouldContain "is not a block device"
    }
}
