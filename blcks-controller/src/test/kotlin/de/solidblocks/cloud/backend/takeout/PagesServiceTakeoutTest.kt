package de.solidblocks.cloud.backend.takeout

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.manifest
import de.solidblocks.cloud.controller.services.pages.PageBucketResolver
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.detachedHealth
import de.solidblocks.cloud.model.detachedStatus
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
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

    private val environmentService = mock(EnvironmentService::class.java)

    private val service =
        PagesService(
            mock(CaddyProxyManager::class.java),
            // no Spring context, so no cache: every resolve walks the stubs
            PageBucketResolver(serviceService, environmentService, tenantService),
            environmentService,
            mock(SecretService::class.java),
            mock(DomainService::class.java),
            storage,
            mock(ServiceEnvironmentsRepository::class.java),
            SolidblocksBaseConfiguration(),
        )

    private val target get() = directory.resolve("takeout.zip")

    private fun objectInfo(key: String) = StoredObjectInfo(key, "etag-$key", 1, Instant.parse("2026-08-13T10:00:00Z"), ObjectMetadata())

    private fun storedObject(content: String) = StoredObject(objectInfo("x")) { content.byteInputStream() }

    /** The page being taken out; its bucket is `acme-default-blog`. */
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
            .thenThrow(NoSuchBucketException("acme-default-blog"))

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
        // 'acme-default-my-site' reads as tenant 'acme' environment 'default' page 'my-site'
        // just as well as tenant 'acme-default' environment 'my' page 'site', and a tenant
        // name is picked at registration - so the second one is an attacker's to choose.
        // Exporting whichever page the name happens to resolve to first would hand one
        // tenant's files to the other.
        val mine = page("acme", "my-site")
        val theirs = page("acme-default", "site", environmentName = "my")
        hostPages(mine, theirs)

        shouldThrow<IllegalStateException> {
            takeOut(mine)
        }.message shouldContain "does not unambiguously own its bucket 'acme-default-my-site'"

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

    /**
     * A page service together with the tenant and the environment it publishes through -
     * the three parts of its bucket name.
     */
    private data class Page(
        val tenant: TenantEntity,
        val environment: EnvironmentEntity,
        val service: ServiceEntity,
    )

    private fun tenant(name: String) =
        TenantEntity(
            id = TenantId(UUID.randomUUID()),
            name = TenantName(name),
            resourceId = TenantResourceId("tenant-$name"),
            logsAccountId = LogsAccountId(1),
            health = health(),
            status = detachedStatus(TenantStatus.idle, timestamp = NOW),
            resourceGroups = emptyList(),
            environments = emptyList(),
        )

    private fun environment(
        tenant: TenantEntity,
        name: String,
    ) = EnvironmentEntity(
        id = EnvironmentId(UUID.randomUUID()),
        name = EnvironmentName(name),
        resourceId = EnvironmentResourceId("environment1"),
        logsProjectId = LogsProjectId(1),
        health = health(),
        status = detachedStatus(EnvironmentStatus.idle, timestamp = NOW),
        tenant = tenant.toReference(),
        publicDefault = true,
        created = NOW,
    )

    private fun page(
        tenant: TenantEntity,
        name: String,
        environmentName: String = "default",
    ): Page {
        val id = ServiceId(UUID.randomUUID())
        return Page(
            tenant,
            environment(tenant, environmentName),
            ServiceEntity(
                id = id,
                name = ServiceName(name),
                resourceId = ServiceResourceId("service-${id.uuid}"),
                health = health(),
                status = detachedStatus(ServiceStatus.idle, timestamp = NOW),
                type = PagesService.TYPE,
                version = 0,
                created = NOW,
                updated = null,
                deleted = null,
                resourceGroup = resourceGroup(tenant),
            ),
        )
    }

    private fun page(
        tenantName: String,
        pageName: String,
        environmentName: String = "default",
    ) = page(tenant(tenantName), pageName, environmentName)

    /** Makes [pages] the pages the lookups behind `pageForBucket` find. */
    private fun hostPages(vararg pages: Page) {
        pages.groupBy { it.tenant.name }.forEach { (_, hosted) ->
            val tenant = hosted.first().tenant
            `when`(tenantService.getByName(tenant.name, adminPermissions())).thenReturn(tenant)
            `when`(serviceService.listByType(tenant.id, PagesService.TYPE, tenantPermissions(tenant.name)))
                .thenReturn(hosted.map { it.service })
            `when`(environmentService.list(tenant.id, tenantPermissions(tenant.name)))
                .thenReturn(hosted.map { it.environment }.distinctBy { it.name })
        }
    }

    private fun health() = detachedHealth(timestamp = NOW)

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
            service =
                ServiceEntityReference(
                    page.service.id,
                    page.service.resourceId,
                    page.service.name,
                    PagesService.TYPE,
                    0,
                    resourceGroup,
                ),
            instances = emptyList(),
            version = 1,
            supersededBy = null,
            environment = page.environment.toReference(),
            created = NOW,
            deletionRequested = null,
            deleted = null,
            health = health(),
            status = detachedStatus(DeploymentStatus.idle, timestamp = NOW),
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-08-13T09:00:00Z")
    }
}
