package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class StorageRoleTest {
    @Test
    fun `passes the device and the roots it is given`() {
        val vars =
            StorageRole(
                volumeDevice = "/dev/disk/by-id/scsi-0HC_Volume_1",
                volumeDir = "/storage/volume",
                localDir = "/storage/local",
            ).vars

        vars shouldContain ("storage_volume_device" to "/dev/disk/by-id/scsi-0HC_Volume_1")
        vars shouldContain ("storage_volume_dir" to "/storage/volume")
        vars shouldContain ("storage_local_dir" to "/storage/local")
        StorageRole(volumeDevice = "/dev/sdb").name shouldBe "blcks.cloud.storage"
    }

    @Test
    fun `the roots default to the storage layout's, and are always passed`() {
        // the role declares no default for either, so the layout is spelled once - here,
        // from the same constants every path below a root is derived from
        StorageRole(volumeDevice = "/dev/sdb").vars shouldBe
            mapOf(
                "storage_volume_device" to "/dev/sdb",
                "storage_volume_dir" to StorageConstants.storageRoot(StorageType.VOLUME),
                "storage_local_dir" to StorageConstants.storageRoot(StorageType.LOCAL),
            )
    }

    @Test
    fun `a root that is not an absolute path is refused`() {
        shouldThrow<IllegalArgumentException> { StorageRole(volumeDevice = "/dev/sdb", volumeDir = "storage/volume") }
        shouldThrow<IllegalArgumentException> { StorageRole(volumeDevice = "/dev/sdb", localDir = "storage/local") }
    }

    @Test
    fun `the snapshot switch is only passed when it is set`() {
        StorageRole(volumeDevice = "/dev/sdb").vars.shouldNotContainKey("storage_local_snapshot")
        StorageRole(volumeDevice = "/dev/sdb", localSnapshot = true).vars shouldContain
            ("storage_local_snapshot" to "true")
    }
}
