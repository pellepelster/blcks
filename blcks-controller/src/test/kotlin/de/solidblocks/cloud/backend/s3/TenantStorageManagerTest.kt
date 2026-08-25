package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.storage.BlobPath
import de.solidblocks.storage.FilesystemBinaryStorage
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class TenantStorageManagerTest {
    @TempDir
    lateinit var dataDir: Path

    private val storage by lazy { FilesystemBinaryStorage(dataDir) }

    private fun manager() = TenantStorageManager(storage)

    private fun storedBlob(tenantResourceId: TenantResourceId): BlobPath {
        val path =
            BlobPath(
                tenantResourceId,
                listOf(ServiceResourceId("service1")),
                listOf("s3", "data", "index.html"),
            )
        storage.write(path, "<h1>hello</h1>".byteInputStream())
        return path
    }

    @Test
    fun `deleteTenantData removes everything stored below the tenant`() {
        val blob = storedBlob(TenantResourceId("tenant1"))
        val other = storedBlob(TenantResourceId("tenant2"))

        manager().deleteTenantData(TenantResourceId("tenant1")).shouldBeTrue()

        storage.stat(blob).shouldBeNull()
        // another tenant's data is untouched
        storage.stat(other).shouldNotBeNull()
    }

    @Test
    fun `deleteTenantData succeeds when there is nothing stored`() {
        manager().deleteTenantData(TenantResourceId("never-used")).shouldBeTrue()
    }

    /** Rejected by [BlobPath] itself, which is why nothing here checks the root. */
    @Test
    fun `deleteTenantData refuses a resource id escaping the storage root`() {
        shouldThrow<IllegalArgumentException> { manager().deleteTenantData(TenantResourceId("../../etc")) }
    }

    @Test
    fun `a tenant name has nothing stored under it`() {
        val blob = storedBlob(TenantResourceId("tenant1"))

        manager().deleteTenantData(TenantName("tenant1")).shouldBeTrue()

        // the name is not a key here, so the id-keyed data stays
        storage.stat(blob).shouldNotBeNull()
    }
}
