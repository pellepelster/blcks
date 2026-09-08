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
            Ansible.Host(vm.ip, vm.user, vm.sshPrivateKeyFile, vm.sshHostPublicKey),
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

    @Test
    fun `mounts the volume device at the volume dir`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)

        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))

        ssh(vm, "findmnt --noheadings --output FSTYPE --mountpoint /storage/volume") shouldBe "ext4"
    }

    @Test
    fun `creates data and backup below both roots`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)

        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))

        // `lost+found` is mkfs's, not the role's: it sits at the root of every ext4
        // filesystem, and the volume root is one
        ssh(vm, "sudo find /storage -mindepth 2 -maxdepth 2 -type d ! -name lost+found | sort") shouldBe
            listOf(
                "/storage/local/backup",
                "/storage/local/data",
                "/storage/volume/backup",
                "/storage/volume/data",
            ).joinToString("\n")
    }

    @Test
    fun `re-applying keeps what a root already holds`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))
        ssh(vm, "echo data | sudo tee /storage/volume/data/file.txt > /dev/null")

        // the filesystem is not recreated and the directories are not replaced
        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))

        ssh(vm, "sudo cat /storage/volume/data/file.txt") shouldBe "data"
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

    // path, type, permissions, ownership, size, symlink target and mtime of
    // everything below the dir, plus a checksum per regular file - proves a
    // copy kept the data byte for byte along with its attributes
    private fun fingerprint(
        vm: LibvirtWrapper.LibVirtVm,
        dir: String,
    ): String =
        ssh(
            vm,
            "sudo find $dir -mindepth 1 -printf '%P %y %m %u %g %s %l %TY-%Tm-%TdT%TH:%TM:%.2TS\\n' | sort && " +
                "cd $dir && sudo find . -type f -exec md5sum {} + | sort -k 2",
        )

    @Test
    fun `snapshots the local storage and restores it into an empty local dir`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)

        // A first run, so the local root holds the skeleton the role keeps there before the
        // service's own data lands beside it - which is the state a snapshot is taken of. The
        // restore below puts the skeleton back with the rest, and the role's own `data` and
        // `backup` tasks then find what they ensure already in place.
        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))

        ssh(
            vm,
            "sudo mkdir -p /storage/local/sub && " +
                "echo data | sudo tee /storage/local/sub/file.txt > /dev/null && " +
                "sudo chown nobody:nogroup /storage/local/sub/file.txt && " +
                "sudo chmod 640 /storage/local/sub/file.txt && " +
                "sudo ln -s sub/file.txt /storage/local/link",
        )
        val localBefore = fingerprint(vm, "/storage/local")

        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE, localSnapshot = true))
        fingerprint(vm, "/storage/volume/snapshot") shouldBe localBefore

        // a run without the flag must not restore over a local dir that holds data
        ssh(vm, "echo changed | sudo tee /storage/local/sub/file.txt > /dev/null")
        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))
        ssh(vm, "sudo cat /storage/local/sub/file.txt") shouldBe "changed"

        // the ephemeral local disk is gone on the replacement host
        ssh(vm, "sudo rm -rf /storage/local")
        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE))

        fingerprint(vm, "/storage/local") shouldBe localBefore
    }

    @Test
    fun `refuses to snapshot when the volume already holds a snapshot`(testbed: LibVirtVmTestbed) {
        val vm = testbed.createVM(dataDisk = 1)
        ssh(vm, "sudo mkdir -p /storage/local")
        apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE, localSnapshot = true))

        wiremock.resetRequests()
        shouldThrow<IllegalStateException> {
            apply(vm, StorageRole(LibvirtWrapper.DATA_DISK_DEVICE, localSnapshot = true))
        }
        singleFailure().msg.shouldNotBeNull() shouldContain "already exists"
    }
}
