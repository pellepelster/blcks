package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.model.PageBucket
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.TestEntities
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cache.CacheManager
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.util.UUID

@SpringBootTest(classes = [CacheConfiguration::class, PageBucketResolver::class])
class PageBucketResolverTest
    @Autowired
    constructor(
        private val resolver: PageBucketResolver,
        private val cacheManager: CacheManager,
    ) {
        @MockitoBean
        val serviceService: ServiceService = mock()

        @MockitoBean
        val environmentService: EnvironmentService = mock()

        @MockitoBean
        val tenantService: TenantService = mock()

        private val tenant = TestEntities.TENANT
        private val environment = TestEntities.ENVIRONMENT
        private val page = TestEntities.SERVICE.copy(name = ServiceName("web-site"))
        private val bucket = PagesService.bucket("acme", "production", "web-site")

        @BeforeEach
        fun emptyTheCache() {
            cacheManager.getCache(CacheConfiguration.PAGE_BUCKETS)?.clear()
        }

        private fun host(
            tenant: TenantEntity,
            environment: EnvironmentEntity,
            vararg pages: ServiceEntity,
        ) {
            `when`(tenantService.getByName(tenant.name, adminPermissions())).thenReturn(tenant)
            `when`(serviceService.listByType(tenant.id, PagesService.TYPE, tenantPermissions(tenant.name)))
                .thenReturn(pages.toList())
            `when`(environmentService.list(tenant.id, tenantPermissions(tenant.name))).thenReturn(listOf(environment))
        }

        @Test
        fun `asks the database once for a bucket that stands for a page`() {
            host(tenant, environment, page)

            resolver.resolve(bucket) shouldBe PageBucket(page, environment)
            resolver.resolve(bucket) shouldBe PageBucket(page, environment)

            verify(serviceService, times(1)).listByType(tenant.id, PagesService.TYPE, tenantPermissions(tenant.name))
        }

        @Test
        fun `asks the database again for a bucket that stands for no page`() {
            host(tenant, environment, page)
            val unknown = PagesService.bucket("acme", "production", "other-site")

            resolver.resolve(unknown).shouldBeNull()
            resolver.resolve(unknown).shouldBeNull()

            verify(serviceService, times(2)).listByType(tenant.id, PagesService.TYPE, tenantPermissions(tenant.name))
        }

        @Test
        fun `asks the database again for a bucket two pages claim`() {
            host(tenant, environment, page)
            val other = tenant.copy(id = TenantId(UUID.randomUUID()), name = TenantName("acme-production"))
            host(
                other,
                environment.copy(id = EnvironmentId(UUID.randomUUID()), name = EnvironmentName("web"), tenant = other.toReference()),
                page.copy(id = ServiceId(UUID.randomUUID()), name = ServiceName("site"), resourceId = ServiceResourceId("service-other")),
            )

            resolver.resolve(bucket).shouldBeNull()
            resolver.resolve(bucket).shouldBeNull()

            verify(serviceService, times(2)).listByType(tenant.id, PagesService.TYPE, tenantPermissions(tenant.name))
        }

        @Test
        fun `asks the database again once told to forget`() {
            host(tenant, environment, page)

            resolver.resolve(bucket) shouldBe PageBucket(page, environment)
            resolver.forget()
            resolver.resolve(bucket) shouldBe PageBucket(page, environment)

            verify(serviceService, times(2)).listByType(tenant.id, PagesService.TYPE, tenantPermissions(tenant.name))
        }
    }
