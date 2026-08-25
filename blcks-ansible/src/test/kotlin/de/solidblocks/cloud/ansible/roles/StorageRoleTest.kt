package de.solidblocks.cloud.ansible.roles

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
    fun `what is not given is left to the role's defaults`() {
        // /storage/volume and /storage/local are the role's, so a caller that has
        // nothing to say about them cannot spell them differently by accident
        StorageRole(volumeDevice = "/dev/sdb").vars shouldBe mapOf("storage_volume_device" to "/dev/sdb")
    }

    @Test
    fun `the snapshot switch is only passed when it is set`() {
        StorageRole(volumeDevice = "/dev/sdb").vars.shouldNotContainKey("storage_local_snapshot")
        StorageRole(volumeDevice = "/dev/sdb", localSnapshot = true).vars shouldContain
            ("storage_local_snapshot" to "true")
    }
}
