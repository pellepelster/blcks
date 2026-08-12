package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.s3.S3Properties
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class PageStorageManagerTest {
    @TempDir
    lateinit var dataDir: Path

    private fun manager() = PageStorageManager(S3Properties(dataDir = dataDir.toString()))

    private fun storedFile(tenantResourceId: String): Path {
        val file = dataDir.resolve("tenants/$tenantResourceId/services/service1/s3-data/data/index.html")
        Files.createDirectories(file.parent)
        Files.writeString(file, "<h1>hello</h1>")
        return file
    }

    @Test
    fun `deleteTenantData removes everything stored below the tenant`() {
        val file = storedFile("tenant1")
        val other = storedFile("tenant2")

        manager().deleteTenantData(TenantResourceId("tenant1")).shouldBeTrue()

        Files.exists(file).shouldBeFalse()
        Files.exists(dataDir.resolve("tenants/tenant1")).shouldBeFalse()
        // another tenant's data is untouched
        Files.exists(other).shouldBeTrue()
    }

    @Test
    fun `deleteTenantData succeeds when there is nothing stored`() {
        manager().deleteTenantData(TenantResourceId("never-used")).shouldBeTrue()
    }

    @Test
    fun `deleteTenantData refuses a resource id escaping the storage root`() {
        shouldThrow<IllegalArgumentException> { manager().deleteTenantData(TenantResourceId("../../etc")) }
    }

    @Test
    fun `a tenant name has nothing stored under it`() {
        val file = storedFile("tenant1")

        manager().deleteTenantData(TenantName("tenant1")).shouldBeTrue()

        // the name is not a key here, so the id-keyed data stays
        Files.exists(file).shouldBeTrue()
    }
}
