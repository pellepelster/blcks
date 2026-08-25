package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.StorageType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class StorageRoleTest {
    @Test
    fun `passes the type the mount point follows from, and the device`() {
        val vars = StorageRole(StorageType.VOLUME, "/dev/disk/by-id/scsi-0HC_Volume_1").vars

        vars shouldContain ("storage_type" to "volume")
        vars shouldContain ("storage_device" to "/dev/disk/by-id/scsi-0HC_Volume_1")
        StorageRole(StorageType.VOLUME, "/dev/sdb").name shouldBe "blcks.cloud.storage"
    }

    @Test
    fun `local storage may have no device, and then names none`() {
        val vars = StorageRole(StorageType.LOCAL).vars

        vars shouldContain ("storage_type" to "local")
        vars shouldNotContainKey "storage_device"
    }

    @Test
    fun `a volume must name the device it is mounted from`() {
        // storage attached over the network that is not a device is not a volume;
        // without this the root would silently be a directory on the local disk
        shouldThrow<IllegalArgumentException> { StorageRole(StorageType.VOLUME) }
        shouldThrow<IllegalArgumentException> { StorageRole(StorageType.VOLUME, " ") }
    }

    @Test
    fun `the mount point is never passed, it follows from the type`() {
        // the role is the one place /storage/<type> is spelled, so no caller can
        // put a machine's storage somewhere the layout does not describe
        StorageRole(StorageType.LOCAL).vars.keys shouldBe setOf("storage_type")
    }
}
