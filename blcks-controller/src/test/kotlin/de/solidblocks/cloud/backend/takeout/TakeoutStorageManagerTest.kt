package de.solidblocks.cloud.backend.takeout

import de.solidblocks.cloud.backend.s3.PageStorageManager
import de.solidblocks.cloud.model.entities.TakeoutId
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.s3.S3Properties
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class TakeoutStorageManagerTest {
    @TempDir
    lateinit var dataDir: Path

    private fun manager() = TakeoutStorageManager(S3Properties(dataDir = dataDir.toString()))

    private val tenant = TenantResourceId("tenant000001")
    private val id = TakeoutId(UUID.fromString("0192f3a1-0000-7000-8000-000000000001"))

    private fun write(
        manager: TakeoutStorageManager,
        content: String = "archive",
    ): String {
        val work = manager.prepare(tenant, id)
        Files.writeString(work, content)
        return manager.publish(work, tenant, id)
    }

    @Test
    fun `an archive is filed under its tenant, beside the service data and not inside it`() {
        val relative = write(manager())

        relative shouldBe "tenants/tenant000001/takeouts/${id.uuid}.zip"
        Files.exists(dataDir.resolve(relative)).shouldBeTrue()
        // outside the s3-data tree caddy serves, so it is only reachable through the api
        relative shouldStartWith "tenants/tenant000001/takeouts/"
    }

    @Test
    fun `publishing leaves no work file behind`() {
        val manager = manager()
        val work = manager.prepare(tenant, id)
        Files.writeString(work, "archive")

        manager.publish(work, tenant, id)

        Files.exists(work).shouldBeFalse()
    }

    @Test
    fun `size and checksum describe the stored archive`() {
        val manager = manager()
        val relative = write(manager, "hello")

        manager.size(relative) shouldBe 5
        // sha256 of "hello"
        manager.sha256(relative) shouldBe "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    }

    @Test
    fun `a path that climbs out of the storage root is refused`() {
        val manager = manager()

        shouldThrow<IllegalArgumentException> { manager.prepare(TenantResourceId("../../etc"), id) }
        // the stored path is read back from the database, so it is guarded on the way out too
        shouldThrow<IllegalArgumentException> { manager.resolve("../outside.zip") }
    }

    @Test
    fun `deleting removes the archive and tolerates it being gone already`() {
        val manager = manager()
        val relative = write(manager)

        manager.delete(relative)
        manager.exists(relative).shouldBeFalse()
        manager.delete(relative)
    }

    @Test
    fun `wiping the tenant takes its takeouts with it`() {
        val relative = write(manager())
        val other = TenantResourceId("tenant000002")
        val otherRelative =
            manager().let {
                val work = it.prepare(other, id)
                Files.writeString(work, "other")
                it.publish(work, other, id)
            }

        // the archives live inside the tenant subtree precisely so this one call reaches
        // them; nothing takeout-specific runs on a tenant wipe
        PageStorageManager(S3Properties(dataDir = dataDir.toString())).deleteTenantData(tenant).shouldBeTrue()

        Files.exists(dataDir.resolve(relative)).shouldBeFalse()
        Files.exists(dataDir.resolve(otherRelative)).shouldBeTrue()
    }
}
