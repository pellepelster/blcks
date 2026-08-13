package de.solidblocks.cloud.backend.takeout

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentName
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.HealthId
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.ServiceResourceId
import de.solidblocks.cloud.model.entities.StatusId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.environments.EnvironmentEntityReference
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceEntityReference
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.TenantEntityReference
import de.solidblocks.core.secret.SecretService
import de.solidblocks.s3.storage.NoSuchBucketException
import de.solidblocks.s3.storage.ObjectListing
import de.solidblocks.s3.storage.ObjectMetadata
import de.solidblocks.s3.storage.S3StorageBackend
import de.solidblocks.s3.storage.StoredObject
import de.solidblocks.s3.storage.StoredObjectInfo
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipFile

/**
 * The pages manager writing a takeout. The storage backend is mocked, so this covers the
 * walk and the archive rather than the filesystem below it.
 */
class PagesServiceTakeoutTest {
    @TempDir
    lateinit var directory: Path

    private val storage = mock(S3StorageBackend::class.java)

    private val service =
        PagesService(
            mock(DeploymentService::class.java),
            mock(CaddyProxyManager::class.java),
            mock(ServicesService::class.java),
            mock(EnvironmentService::class.java),
            mock(TenantsService::class.java),
            mock(SecretService::class.java),
            mock(DomainsService::class.java),
            storage,
        )

    private val target get() = directory.resolve("takeout.zip")

    private fun objectInfo(key: String) = StoredObjectInfo(key, "etag-$key", 1, Instant.parse("2026-08-13T10:00:00Z"), ObjectMetadata())

    private fun storedObject(content: String) = StoredObject(objectInfo("x")) { content.byteInputStream() }

    private fun takeOut() = service.createTakeout(deployment(), target, adminPermissions())

    private fun entries() = ZipFile(target.toFile()).use { zip -> zip.entries().toList().map { it.name } }

    private fun read(name: String) =
        ZipFile(target.toFile()).use { zip ->
            zip.getInputStream(zip.getEntry(name)).readBytes().toString(Charsets.UTF_8)
        }

    @Test
    fun `every object of the page lands in the archive beside a manifest`() {
        `when`(storage.listObjects(anyString(), isNull(), isNull(), isNull(), anyInt()))
            .thenReturn(ObjectListing(listOf(objectInfo("index.html"), objectInfo("css/main.css")), emptyList(), false, null))
        `when`(storage.getObject(anyString(), anyString())).thenReturn(storedObject("hello"))

        takeOut()

        entries() shouldContainExactlyInAnyOrder listOf("data/index.html", "data/css/main.css", "takeout.json")
        read("data/index.html") shouldBe "hello"

        val manifest = jacksonObjectMapper().readValue<Map<String, Any>>(read("takeout.json"))
        manifest["page"] shouldBe "blog"
        manifest["tenant"] shouldBe "acme"
        manifest["objects"] shouldBe 2
    }

    @Test
    fun `a page with more objects than one listing returns is walked to the end`() {
        // the backend paginates, so a takeout that stopped at the first page would
        // silently export a fraction of the data
        `when`(storage.listObjects(anyString(), isNull(), isNull(), isNull(), anyInt()))
            .thenReturn(ObjectListing(listOf(objectInfo("a.html")), emptyList(), true, encoded("a.html")))
        `when`(storage.listObjects(anyString(), isNull(), isNull(), eq("a.html"), anyInt()))
            .thenReturn(ObjectListing(listOf(objectInfo("b.html")), emptyList(), false, null))
        `when`(storage.getObject(anyString(), anyString())).thenReturn(storedObject("page"))

        takeOut()

        entries() shouldContainExactlyInAnyOrder listOf("data/a.html", "data/b.html", "takeout.json")
    }

    @Test
    fun `a page that was never published takes out an empty archive rather than failing`() {
        `when`(storage.listObjects(anyString(), isNull(), isNull(), isNull(), anyInt()))
            .thenThrow(NoSuchBucketException("acme-blog"))

        takeOut()

        entries() shouldBe listOf("takeout.json")
    }

    @Test
    fun `an object deleted mid walk is skipped instead of failing the takeout`() {
        `when`(storage.listObjects(anyString(), isNull(), isNull(), isNull(), anyInt()))
            .thenReturn(ObjectListing(listOf(objectInfo("gone.html")), emptyList(), false, null))
        `when`(storage.getObject(anyString(), anyString())).thenReturn(null)

        takeOut()

        entries() shouldBe listOf("takeout.json")
    }

    private fun encoded(key: String) =
        de.solidblocks.s3.storage.FilesystemStorageBackend
            .encodeToken(key)

    private fun <T> eq(value: T): T = org.mockito.ArgumentMatchers.eq(value)

    private fun deployment(): DeploymentEntity {
        val now = Instant.parse("2026-08-13T09:00:00Z")
        val tenant = TenantEntityReference(TenantId(UUID.randomUUID()), TenantResourceId("tenant000001"), TenantName("acme"))
        val resourceGroup =
            ResourceGroupEntityReference(
                ResourceGroupId(UUID.randomUUID()),
                ResourceGroupResourceId("group0000001"),
                ResourceGroupName("default"),
                tenant,
            )
        return DeploymentEntity(
            id = DeploymentId(UUID.randomUUID()),
            resourceId = DeploymentResourceId("deploy000001"),
            name = DeploymentName("deploy000001"),
            service =
                ServiceEntityReference(
                    ServiceId(UUID.randomUUID()),
                    ServiceResourceId("service00001"),
                    ServiceName("blog"),
                    PagesService.TYPE,
                    resourceGroup,
                ),
            servers = emptyList(),
            version = 1,
            supersededBy = null,
            environment =
                EnvironmentEntityReference(
                    EnvironmentId(UUID.randomUUID()),
                    EnvironmentResourceId("environment1"),
                    EnvironmentName("default"),
                    tenant,
                ),
            created = now,
            health = HealthEntity(HealthId(UUID.randomUUID()), UUID.randomUUID(), HealthStatus.healthy, now),
            status = StatusEntity(StatusId(UUID.randomUUID()), UUID.randomUUID(), DeploymentStatus.ok, now),
        )
    }
}
