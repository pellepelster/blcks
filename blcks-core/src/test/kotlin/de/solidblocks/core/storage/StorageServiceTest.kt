package de.solidblocks.core.storage

import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.services.ServiceEntityReference
import de.solidblocks.cloud.model.tenants.TenantEntityReference
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class StorageServiceTest {
    @TempDir
    lateinit var rootPath: Path

    private fun serviceReference(
        tenantResourceId: String = "tenant1",
        serviceResourceId: String = "service1",
    ) = ServiceEntityReference(
        ServiceId(UUID.randomUUID()),
        ServiceResourceId(serviceResourceId),
        ServiceName("service1"),
        "test",
        ResourceGroupEntityReference(
            ResourceGroupId(UUID.randomUUID()),
            ResourceGroupResourceId("group1"),
            ResourceGroupName("group1"),
            TenantEntityReference(
                TenantId(UUID.randomUUID()),
                TenantResourceId(tenantResourceId),
                TenantName("tenant1"),
            ),
        ),
    )

    @Test
    fun `store writes the data below the tenant and service directories`() {
        val storageService = StorageService(rootPath)

        storageService.store(serviceReference(), "backups/data.bin", byteArrayOf(1, 2, 3))

        val storedFile = rootPath.resolve("tenants/tenant1/services/service1/backups/data.bin")
        Files.readAllBytes(storedFile) shouldBe byteArrayOf(1, 2, 3)
    }

    @Test
    fun `load returns previously stored data`() {
        val storageService = StorageService(rootPath)
        val reference = serviceReference()

        storageService.store(reference, "data.bin", byteArrayOf(4, 5, 6))

        storageService.load(reference, "data.bin") shouldBe byteArrayOf(4, 5, 6)
    }

    @Test
    fun `store overwrites previously stored data`() {
        val storageService = StorageService(rootPath)
        val reference = serviceReference()

        storageService.store(reference, "data.bin", byteArrayOf(1))
        storageService.store(reference, "data.bin", byteArrayOf(2, 3))

        storageService.load(reference, "data.bin") shouldBe byteArrayOf(2, 3)
    }

    @Test
    fun `store keeps data of different services separate`() {
        val storageService = StorageService(rootPath)

        storageService.store(serviceReference(serviceResourceId = "service1"), "data.bin", byteArrayOf(1))
        storageService.store(serviceReference(serviceResourceId = "service2"), "data.bin", byteArrayOf(2))

        storageService.load(serviceReference(serviceResourceId = "service1"), "data.bin") shouldBe byteArrayOf(1)
        storageService.load(serviceReference(serviceResourceId = "service2"), "data.bin") shouldBe byteArrayOf(2)
    }

    @Test
    fun `load returns null when no data was stored`() {
        val storageService = StorageService(rootPath)

        storageService.load(serviceReference(), "missing.bin").shouldBeNull()
    }

    @Test
    fun `store rejects a store path that escapes the service directory`() {
        val storageService = StorageService(rootPath)

        shouldThrow<IllegalArgumentException> {
            storageService.store(serviceReference(), "../../../escaped.bin", byteArrayOf(1))
        }
    }

    @Test
    fun `load rejects a store path that escapes the service directory`() {
        val storageService = StorageService(rootPath)

        shouldThrow<IllegalArgumentException> {
            storageService.load(serviceReference(), "../other-service/data.bin")
        }
    }
}
