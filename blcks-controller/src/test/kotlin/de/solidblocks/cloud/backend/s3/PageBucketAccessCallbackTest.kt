package de.solidblocks.cloud.backend.s3

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.createPage
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
class PageBucketAccessCallbackTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val tenantService: TenantService,
        private val tenantProvisioner: TenantProvisioner,
        private val pagesService: PagesService,
        private val callback: PageBucketAccessCallback,
        private val environmentService: EnvironmentService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun environmentName(tenant: TenantEntity) = environmentService.getDefault(tenant.id, adminPermissions())!!.name.name

        @Test
        fun `creating a page stores a random access and secret key`() {
            val tenant = provisionTenant()
            val page = createPage(serviceService, tenant, "my-page")
            val otherPage = createPage(serviceService, tenant, "other-page")

            val credentials = pagesService.credentials(page.id).shouldNotBeNull()
            credentials.accessKey.shouldNotBeBlank()
            credentials.secretKey.shouldNotBeBlank()
            credentials.accessKey shouldNotBe credentials.secretKey

            val otherCredentials = pagesService.credentials(otherPage.id).shouldNotBeNull()
            otherCredentials.accessKey shouldNotBe credentials.accessKey
            otherCredentials.secretKey shouldNotBe credentials.secretKey
        }

        @Test
        fun `resolveSecretKey returns the page secret key only for its bucket and key id`() {
            val tenant = provisionTenant()
            val page = createPage(serviceService, tenant, "my-page")
            val credentials = pagesService.credentials(page.id).shouldNotBeNull()
            val bucket = PagesService.bucket(tenant.name.name, environmentName(tenant), "my-page")

            callback.resolveSecretKey(credentials.accessKey, bucket) shouldBe credentials.secretKey
            callback.resolveSecretKey("wrong-key-id", bucket).shouldBeNull()
            callback.resolveSecretKey(credentials.accessKey, "unknown-bucket").shouldBeNull()
            callback.resolveSecretKey(credentials.accessKey, null).shouldBeNull()
        }

        @Test
        fun `checkAccess grants a page's own key and rejects foreign keys and unknown buckets`() {
            val tenant = provisionTenant()
            val page = createPage(serviceService, tenant, "my-page")
            createPage(serviceService, tenant, "other-page")
            val credentials = pagesService.credentials(page.id).shouldNotBeNull()
            val environment = environmentName(tenant)
            val bucket = PagesService.bucket(tenant.name.name, environment, "my-page")
            val otherBucket = PagesService.bucket(tenant.name.name, environment, "other-page")

            callback.checkAccess(credentials.accessKey, bucket, S3Operation.PUT_OBJECT, "index.html") shouldBe
                S3AccessResult.GRANTED
            callback.checkAccess(credentials.accessKey, otherBucket, S3Operation.PUT_OBJECT, "index.html") shouldBe
                S3AccessResult.DENIED
            callback.checkAccess(credentials.accessKey, "unknown-bucket", S3Operation.PUT_OBJECT, null) shouldBe
                S3AccessResult.NO_SUCH_BUCKET
        }
    }
