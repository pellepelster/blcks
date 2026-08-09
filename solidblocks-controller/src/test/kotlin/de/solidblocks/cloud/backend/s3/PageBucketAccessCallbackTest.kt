package de.solidblocks.cloud.backend.s3

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class PageBucketAccessCallbackTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val tenantsService: TenantsService,
        private val tenantProvisioner: TenantProvisioner,
        private val pagesService: PagesService,
        private val callback: PageBucketAccessCallback,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun createPage(
            tenant: TenantEntity,
            name: String,
        ): ServiceEntity =
            servicesService.createFromWizard(
                tenant.id,
                PagesService.TYPE,
                name,
                emptyMap(),
                ResourcePermissions.tenantPermissions(tenant.name),
            )

        @Test
        fun `creating a page stores a random access and secret key`() {
            val tenant = provisionTenant()
            val page = createPage(tenant, "my-page")
            val otherPage = createPage(tenant, "other-page")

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
            val page = createPage(tenant, "my-page")
            val credentials = pagesService.credentials(page.id).shouldNotBeNull()
            val bucket = PagesService.bucket(tenant.name.name, "my-page")

            callback.resolveSecretKey(credentials.accessKey, bucket) shouldBe credentials.secretKey
            callback.resolveSecretKey("wrong-key-id", bucket).shouldBeNull()
            callback.resolveSecretKey(credentials.accessKey, "unknown-bucket").shouldBeNull()
            callback.resolveSecretKey(credentials.accessKey, null).shouldBeNull()
        }

        @Test
        fun `checkAccess grants a page's own key and rejects foreign keys and unknown buckets`() {
            val tenant = provisionTenant()
            val page = createPage(tenant, "my-page")
            createPage(tenant, "other-page")
            val credentials = pagesService.credentials(page.id).shouldNotBeNull()
            val bucket = PagesService.bucket(tenant.name.name, "my-page")
            val otherBucket = PagesService.bucket(tenant.name.name, "other-page")

            callback.checkAccess(credentials.accessKey, bucket, S3Operation.PUT_OBJECT, "index.html") shouldBe
                S3AccessResult.GRANTED
            callback.checkAccess(credentials.accessKey, otherBucket, S3Operation.PUT_OBJECT, "index.html") shouldBe
                S3AccessResult.DENIED
            callback.checkAccess(credentials.accessKey, "unknown-bucket", S3Operation.PUT_OBJECT, null) shouldBe
                S3AccessResult.NO_SUCH_BUCKET
        }
    }
