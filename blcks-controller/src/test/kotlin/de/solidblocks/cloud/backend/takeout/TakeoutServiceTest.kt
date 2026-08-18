package de.solidblocks.cloud.backend.takeout

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import de.solidblocks.s3.storage.ObjectListing
import de.solidblocks.s3.storage.S3StorageBackend
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.reset
import org.mockito.Mockito.`when`
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipFile

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class TakeoutServiceTest
    @Autowired
    constructor(
        private val takeoutService: TakeoutService,
        private val takeoutJob: TakeoutJob,
        private val repository: TakeoutsRepository,
        private val storage: TakeoutStorageManager,
        private val servicesService: ServicesService,
        private val tenantProvisioner: de.solidblocks.cloud.backend.register.TenantProvisioner,
        private val tenantsService: de.solidblocks.cloud.backend.tenant.TenantsService,
        private val deploymentService: DeploymentService,
        private val s3StorageBackend: S3StorageBackend,
    ) {
        @BeforeEach
        fun emptyBucket() {
            // the backend is a mock bean of the shared context, so a stub set by one test
            // would otherwise still be in force in the next one
            reset(s3StorageBackend)
            // the page has no objects unless a test says otherwise; the archive is then
            // just its manifest, which is enough to exercise the whole path
            `when`(s3StorageBackend.listObjects(anyString(), isNull(), isNull(), isNull(), anyInt()))
                .thenReturn(ObjectListing(emptyList(), emptyList(), false, null))
        }

        /** A pages deployment, which is the only service type that can be taken out. */
        private fun pagesDeployment(): DeploymentEntity {
            // provisioned rather than assembled by hand: the wizard needs the default
            // resource group and environment a real tenant is created with
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantsService.getByName(TenantName(name), adminPermissions())!!
            val page =
                servicesService.createFromWizard(
                    tenant.id,
                    PagesService.TYPE,
                    randomName("page"),
                    emptyMap(),
                    ResourcePermissions.tenantPermissions(tenant.name),
                )
            // creating a page deploys it, so its active deployment is the one to take out
            return deploymentService.listActive(adminPermissions()).single { it.service.id == page.id }
        }

        @Test
        fun `requesting twice hands back the takeout already in flight`() {
            val deployment = pagesDeployment()

            val first = takeoutService.request(deployment.id, adminPermissions())
            val second = takeoutService.request(deployment.id, adminPermissions())

            second.id shouldBe first.id
            repository.list(deployment.id, adminPermissions()).size shouldBe 1
        }

        @Test
        fun `requesting by service takes out what it currently has deployed`() {
            val deployment = pagesDeployment()
            val service = deployment.service.id

            val takeout = takeoutService.request(service, adminPermissions())

            takeout.deployment.id shouldBe deployment.id
            // the same dedupe as the deployment-scoped path, reached from either side
            takeoutService.request(deployment.id, adminPermissions()).id shouldBe takeout.id
            takeoutService.list(service, adminPermissions()).map { it.id } shouldBe listOf(takeout.id)
        }

        @Test
        fun `a service without an active deployment cannot be taken out`(modelTestbed: ModelTestbed) {
            val deployment = pagesDeployment()
            val stranger = ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name)

            // an invisible service looks the same as one that was never deployed, which is
            // what keeps a stranger from learning that it exists
            shouldThrow<ValidationErrorsException> { takeoutService.request(deployment.service.id, stranger) }
            shouldThrow<ValidationErrorsException> { takeoutService.request(ServiceId(UUID.randomUUID()), adminPermissions()) }
        }

        @Test
        fun `a deployment that is not visible cannot be taken out`(modelTestbed: ModelTestbed) {
            val deployment = pagesDeployment()
            val stranger = ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name)

            shouldThrow<ValidationErrorsException> { takeoutService.request(deployment.id, stranger) }
            shouldThrow<ValidationErrorsException> {
                takeoutService.request(DeploymentId(UUID.randomUUID()), adminPermissions())
            }
        }

        @Test
        fun `running a takeout writes the archive and records where it went`() {
            val deployment = pagesDeployment()
            val takeout = takeoutService.request(deployment.id, adminPermissions())

            takeoutJob.executeForEntity(takeout, JobDataMap())

            val finished = repository.get(takeout.id, adminPermissions()).shouldNotBeNull()
            finished.status shouldBe TakeoutStatus.finished
            finished.path.shouldNotBeNull()
            finished.sizeBytes.shouldNotBeNull()
            // the checksum is what lets a caller verify a download that may be large
            finished.sha256.shouldNotBeNull().length shouldBe 64
            storage.sha256(finished.path!!) shouldBe finished.sha256

            val download = takeoutService.download(takeout.id, adminPermissions()).shouldNotBeNull()
            ZipFile(download.path.toFile()).use { it.getEntry("takeout.json").shouldNotBeNull() }
        }

        @Test
        fun `a takeout that failed leaves no archive behind and says why`() {
            val deployment = pagesDeployment()
            val takeout = takeoutService.request(deployment.id, adminPermissions())

            `when`(s3StorageBackend.listObjects(anyString(), isNull(), isNull(), isNull(), anyInt()))
                .thenThrow(RuntimeException("the storage is on fire"))

            takeoutJob.executeForEntity(takeout, JobDataMap())

            val failed = repository.get(takeout.id, adminPermissions()).shouldNotBeNull()
            failed.status shouldBe TakeoutStatus.failed
            failed.error.shouldNotBeNull() shouldContain "on fire"
            failed.path.shouldBeNull()
            // the partial archive is gone, so a retry starts clean
            Files.list(storage.resolve("tenants/${deployment.service.resourceGroup.tenant.resourceId.id}/takeouts")).use {
                it.count() shouldBe 0
            }
        }

        @Test
        fun `a finished takeout frees the deployment for another one`() {
            val deployment = pagesDeployment()
            val first = takeoutService.request(deployment.id, adminPermissions())
            takeoutJob.executeForEntity(first, JobDataMap())

            val second = takeoutService.request(deployment.id, adminPermissions())

            second.id shouldNotBe first.id
            second.status shouldBe TakeoutStatus.created
        }

        @Test
        fun `only a finished takeout can be downloaded`(modelTestbed: ModelTestbed) {
            val deployment = pagesDeployment()
            val takeout = takeoutService.request(deployment.id, adminPermissions())

            takeoutService.download(takeout.id, adminPermissions()).shouldBeNull()

            takeoutJob.executeForEntity(takeout, JobDataMap())
            takeoutService.download(takeout.id, adminPermissions()).shouldNotBeNull()

            // and not by someone else's tenant
            val stranger = ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name)
            takeoutService.download(takeout.id, stranger).shouldBeNull()
        }

        @Test
        fun `the sweep deletes archives past their retention and reclaims abandoned runs`() {
            val deployment = pagesDeployment()
            val takeout = takeoutService.request(deployment.id, adminPermissions())
            takeoutJob.executeForEntity(takeout, JobDataMap())
            val path = repository.get(takeout.id, adminPermissions())!!.path!!

            // nothing is old enough yet
            takeoutService.sweep()
            storage.exists(path).shouldBeTrue()

            // sweeping to a cutoff in the future is the same as everything being old
            takeoutService.sweep(expireBefore = modelNow().plusDays(1), staleBefore = modelNow().plusDays(1))

            storage.exists(path).shouldBeFalse()
            repository.get(takeout.id, adminPermissions())!!.status shouldBe TakeoutStatus.expired

            // an abandoned run is failed, so its deployment is not blocked forever
            val stranded = takeoutService.request(deployment.id, adminPermissions())
            repository.markRunning(stranded.id)
            takeoutService.sweep(expireBefore = modelNow().plusDays(1), staleBefore = modelNow().plusDays(1))

            repository.get(stranded.id, adminPermissions())!!.status shouldBe TakeoutStatus.failed
            // and the freed slot can be used again
            takeoutService.request(deployment.id, adminPermissions()).status shouldBe TakeoutStatus.created
        }
    }
