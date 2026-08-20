package de.solidblocks.cloud.backend.takeout

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentName
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.HealthId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServiceService
import de.solidblocks.cloud.backend.tenant.TenantService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.environments.EnvironmentEntityReference
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceEntityReference
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.core.secret.SecretService
import de.solidblocks.s3.storage.NoSuchBucketException
import de.solidblocks.s3.storage.ObjectListing
import de.solidblocks.s3.storage.ObjectMetadata
import de.solidblocks.s3.storage.S3StorageBackend
import de.solidblocks.s3.storage.StoredObject
import de.solidblocks.s3.storage.StoredObjectInfo
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.nio.file.Files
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

    private val serviceService = mock(ServiceService::class.java)

    private val tenantService = mock(TenantService::class.java)

    private val service =
        PagesService(
            mock(DeploymentService::class.java),
            mock(CaddyProxyManager::class.java),
            serviceService,
            mock(EnvironmentService::class.java),
            tenantService,
            mock(SecretService::class.java),
            mock(DomainService::class.java),
            storage,
        )

    private val target get() = directory.resolve("takeout.zip")

    private fun objectInfo(key: String) = StoredObjectInfo(key, "etag-$key", 1, Instant.parse("2026-08-13T10:00:00Z"), ObjectMetadata())

    private fun storedObject(content: String) = StoredObject(objectInfo("x")) { content.byteInputStream() }

    /** The page being taken out; its bucket is `acme-blog`. */
    private val page = page("acme", "blog")

    /**
     * The takeout resolves its bucket back to a page before reading it, so the tenant
     * and its pages have to be there for it to find.
     */
    @BeforeEach
    fun stubBucketResolution() {
        hostPages(page)
    }

    // the manager fills an archive it is handed; the job normally opens that archive on the
    // blob store, this test opens it on a temp file so the entries can be read back
    private fun takeOut() = takeOut(page)

    private fun takeOut(page: Page) =
        Files.newOutputStream(target).use { out ->
            writeTakeoutZip(out) { zip -> service.createTakeout(deployment(page), zip, adminPermissions()) }
        }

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

    @Test
    fun `a bucket a second tenant's page also claims fails the takeout instead of exporting it`() {
        // 'acme-my-site' reads as tenant 'acme' page 'my-site' just as well as tenant
        // 'acme-my' page 'site', and a tenant name is picked at registration - so the
        // second one is an attacker's to choose. Exporting whichever page the name
        // happens to resolve to first would hand one tenant's files to the other.
        val mine = page("acme", "my-site")
        val theirs = page("acme-my", "site")
        hostPages(mine, theirs)

        shouldThrow<IllegalStateException> {
            takeOut(mine)
        }.message shouldContain "does not unambiguously own its bucket 'acme-my-site'"

        verify(storage, never()).listObjects(anyString(), isNull(), isNull(), isNull(), anyInt())
    }

    @Test
    fun `a bucket two pages of one tenant claim fails the takeout as well`() {
        // service names are unique per resource group, not per tenant, so one tenant can
        // hold two pages whose buckets are the same name
        val tenant = tenant("acme")
        hostPages(page(tenant, "blog"), page(tenant, "blog"))

        shouldThrow<IllegalStateException> { takeOut() }
    }

    private fun encoded(key: String) =
        de.solidblocks.s3.storage.BinaryStorageS3Backend
            .encodeToken(key)

    private fun <T> eq(value: T): T = org.mockito.ArgumentMatchers.eq(value)

    /** A page service together with the tenant it belongs to - both sides of its bucket name. */
    private data class Page(
        val tenant: TenantEntity,
        val service: ServiceEntity,
    )

    private fun tenant(name: String) =
        TenantEntity(
            id = TenantId(UUID.randomUUID()),
            name = TenantName(name),
            resourceId = TenantResourceId("tenant-$name"),
            health = health(),
            status = StatusEntity(StatusId(UUID.randomUUID()), UUID.randomUUID(), TenantStatus.ok, NOW),
            resourceGroups = emptyList(),
            environments = emptyList(),
        )

    private fun page(
        tenant: TenantEntity,
        name: String,
    ): Page {
        val id = ServiceId(UUID.randomUUID())
        return Page(
            tenant,
            ServiceEntity(
                id = id,
                name = ServiceName(name),
                resourceId = ServiceResourceId("service-${id.uuid}"),
                health = health(),
                status = StatusEntity(StatusId(UUID.randomUUID()), UUID.randomUUID(), ServiceStatus.ok, NOW),
                type = PagesService.TYPE,
                created = NOW,
                updated = null,
                resourceGroup = resourceGroup(tenant),
            ),
        )
    }

    private fun page(
        tenantName: String,
        pageName: String,
    ) = page(tenant(tenantName), pageName)

    /** Makes [pages] the pages the lookups behind `pageForBucket` find. */
    private fun hostPages(vararg pages: Page) {
        pages.groupBy { it.tenant.name }.forEach { (_, hosted) ->
            val tenant = hosted.first().tenant
            `when`(tenantService.getByName(tenant.name, adminPermissions())).thenReturn(tenant)
            `when`(serviceService.listByType(tenant.id, PagesService.TYPE, tenantPermissions(tenant.name)))
                .thenReturn(hosted.map { it.service })
        }
    }

    private fun health() = HealthEntity(HealthId(UUID.randomUUID()), UUID.randomUUID(), HealthStatus.healthy, NOW)

    private fun resourceGroup(tenant: TenantEntity) =
        ResourceGroupEntityReference(
            ResourceGroupId(UUID.randomUUID()),
            ResourceGroupResourceId("group0000001"),
            ResourceGroupName("default"),
            tenant.toReference(),
        )

    private fun deployment(page: Page): DeploymentEntity {
        val tenant = page.tenant.toReference()
        val resourceGroup = resourceGroup(page.tenant)
        return DeploymentEntity(
            id = DeploymentId(UUID.randomUUID()),
            resourceId = DeploymentResourceId("deploy000001"),
            name = DeploymentName("deploy000001"),
            service =
                ServiceEntityReference(
                    page.service.id,
                    page.service.resourceId,
                    page.service.name,
                    PagesService.TYPE,
                    resourceGroup,
                ),
            servers = emptyList(),
            version = 1,
            supersededBy = null,
            artifact = null,
            environment =
                EnvironmentEntityReference(
                    EnvironmentId(UUID.randomUUID()),
                    EnvironmentResourceId("environment1"),
                    EnvironmentName("default"),
                    tenant,
                ),
            created = NOW,
            health = health(),
            status = StatusEntity(StatusId(UUID.randomUUID()), UUID.randomUUID(), DeploymentStatus.ok, NOW),
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-08-13T09:00:00Z")
    }
}
