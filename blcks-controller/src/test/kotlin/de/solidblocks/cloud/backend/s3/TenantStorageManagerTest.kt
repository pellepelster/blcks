package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.core.tenant.TenantDeletionTarget
import de.solidblocks.storage.BlobPath
import de.solidblocks.storage.FilesystemBinaryStorage
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.UUID

class TenantStorageManagerTest {
    @TempDir
    lateinit var dataDir: Path

    private val storage by lazy { FilesystemBinaryStorage(dataDir) }

    private fun manager() = TenantStorageManager(storage)

    /** Only the resource id is a key here; the id and the name are along for the interface. */
    private fun target(resourceId: String) =
        TenantDeletionTarget(TenantId(UUID.randomUUID()), TenantResourceId(resourceId), TenantName("tenant-$resourceId"))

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
    fun `requestDeletion removes everything stored below the tenant`() {
        val blob = storedBlob(TenantResourceId("tenant1"))
        val other = storedBlob(TenantResourceId("tenant2"))

        manager().requestDeletion(target("tenant1")) shouldBe 1

        storage.stat(blob).shouldBeNull()
        manager().isDeleted(target("tenant1")).shouldBeTrue()
        // another tenant's data is untouched
        storage.stat(other).shouldNotBeNull()
        manager().isDeleted(target("tenant2")).shouldBeFalse()
    }

    @Test
    fun `a tenant with nothing stored has nothing to ask for and is done`() {
        manager().requestDeletion(target("never-used")) shouldBe 0
        manager().isDeleted(target("never-used")).shouldBeTrue()
    }

    /** Rejected by [BlobPath] itself, which is why nothing here checks the root. */
    @Test
    fun `requestDeletion refuses a resource id escaping the storage root`() {
        shouldThrow<IllegalArgumentException> { manager().requestDeletion(target("../../etc")) }
    }
}
