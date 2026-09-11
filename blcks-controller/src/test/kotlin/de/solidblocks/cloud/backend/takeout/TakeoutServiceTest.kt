package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.StorageConstants
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import de.solidblocks.s3.storage.ObjectListing
import de.solidblocks.s3.storage.S3StorageBackend
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.BlobPath
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.reset
import org.mockito.Mockito.`when`
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

@BackendServiceTest
@DisableJobs
class TakeoutServiceTest
    @Autowired
    constructor(
        private val takeoutService: TakeoutService,
        private val takeoutJob: TakeoutJob,
        private val repository: TakeoutsRepository,
        private val storage: BinaryStorage,
        private val serviceService: ServiceService,
        private val tenantProvisioner: de.solidblocks.cloud.controller.tenant.register.TenantProvisioner,
        private val tenantService: de.solidblocks.cloud.controller.tenant.TenantService,
        private val deploymentService: DeploymentService,
        private val environmentService: EnvironmentService,
        private val s3StorageBackend: S3StorageBackend,
        private val activityLogService: ActivityLogService,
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
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)
            val page =
                serviceService.create(
                    tenant.id,
                    PagesService.TYPE,
                    randomName("page"),
                    emptyMap(),
                    permissions,
                )
            // a takeout is of a deployment, so the page is rolled out first
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            return deploymentService.create(page.id, environment.id, null, permissions)
        }

        /** The same page rolled out into a new environment of its tenant as well. */
        private fun deployAlsoInto(
            deployment: DeploymentEntity,
            environmentName: String,
        ): DeploymentEntity {
            val tenant = deployment.environment.tenant
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)
            val environment = environmentService.create(tenant.id, environmentName, false, permissions)
            return deploymentService.create(deployment.service.id, environment.id, null, permissions)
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

            val takeout = takeoutService.request(service, null, adminPermissions())

            takeout.deployment.id shouldBe deployment.id
            // the same dedupe as the deployment-scoped path, reached from either side
            takeoutService.request(deployment.id, adminPermissions()).id shouldBe takeout.id
            takeoutService.list(service, adminPermissions()).map { it.id } shouldBe listOf(takeout.id)
        }

        /** Each environment holds data of its own, so which one to export is not guessed (#142). */
        @Test
        fun `requesting by service names the environments when it runs in more than one`() {
            val deployment = pagesDeployment()
            val staging = deployAlsoInto(deployment, "staging")

            val error =
                shouldThrow<ValidationErrorsException> {
                    takeoutService.request(deployment.service.id, null, adminPermissions())
                }.errors.single()

            error.code shouldBe ErrorCodes.ENVIRONMENT_AMBIGUOUS
            error.message shouldContain "staging"
            takeoutService.list(deployment.service.id, adminPermissions()).shouldBeEmpty()

            takeoutService.request(deployment.service.id, "staging", adminPermissions()).deployment.id shouldBe staging.id
            takeoutService
                .request(deployment.service.id, deployment.environment.name.name, adminPermissions())
                .deployment.id shouldBe deployment.id
        }

        /**
         * The exports tab reads one environment at a time, so the page is narrowed by the
         * environment rather than by its current deployment: every deployment the service had
         * there counts, so a redeploy hides no earlier export.
         */
        @Test
        fun `a page of a service narrows to one environment across its deployments`() {
            val deployment = pagesDeployment()
            val service = deployment.service.id
            val staging = deployAlsoInto(deployment, "staging")

            val inDefault = takeoutService.request(deployment.id, adminPermissions())
            val inStaging = takeoutService.request(staging.id, adminPermissions())

            fun idsIn(environment: de.solidblocks.base.entities.EnvironmentId?) =
                takeoutService
                    .page(adminPermissions(), page = 0, pageSize = 50, service = service, environment = environment)
                    .items
                    .map { it.id }

            idsIn(null) shouldContainExactlyInAnyOrder listOf(inDefault.id, inStaging.id)
            idsIn(deployment.environment.id) shouldBe listOf(inDefault.id)
            idsIn(staging.environment.id) shouldBe listOf(inStaging.id)
        }

        @Test
        fun `requesting by service refuses an environment it does not run in`() {
            val deployment = pagesDeployment()

            val error =
                shouldThrow<ValidationErrorsException> {
                    takeoutService.request(deployment.service.id, "staging", adminPermissions())
                }.errors.single()

            error.code shouldBe ErrorCodes.SERVICE_NOT_IN_ENVIRONMENT
            error.message shouldContain deployment.environment.name.name
            takeoutService.list(deployment.service.id, adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `a service without an active deployment cannot be taken out`(modelTestbed: ModelTestbed) {
            val deployment = pagesDeployment()
            val stranger = ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name)

            // an invisible service looks the same as one that was never deployed, which is
            // what keeps a stranger from learning that it exists
            shouldThrow<ValidationErrorsException> { takeoutService.request(deployment.service.id, null, stranger) }
            shouldThrow<ValidationErrorsException> { takeoutService.request(ServiceId(UUID.randomUUID()), null, adminPermissions()) }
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

        /** The export would read what the undeploy is removing. */
        @Test
        fun `a deployment being undeployed cannot be taken out`() {
            val deployment = pagesDeployment()
            deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull()

            shouldThrow<ValidationErrorsException> {
                takeoutService.request(deployment.id, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.DEPLOYMENT_UNDEPLOYING
            // by service too: what it has deployed is the deployment being undeployed
            shouldThrow<ValidationErrorsException> {
                takeoutService.request(deployment.service.id, null, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.DEPLOYMENT_UNDEPLOYING
        }

        private fun sha256Of(takeout: TakeoutEntity): String {
            val digest = MessageDigest.getInstance("SHA-256")
            storage.open(takeoutBlobPath(takeout))!!.use { DigestInputStream(it, digest).use { s -> s.readBytes() } }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun entryNames(content: InputStream): List<String> =
            ZipInputStream(content).use { zip ->
                generateSequence { zip.nextEntry }.map { it.name }.toList()
            }

        @Test
        fun `running a takeout writes the archive and records where it went`() {
            val deployment = pagesDeployment()
            val takeout = takeoutService.request(deployment.id, adminPermissions())

            takeoutJob.executeForEntity(takeout, JobDataMap())

            val finished = repository.get(takeout.id, adminPermissions()).shouldNotBeNull()
            finished.status.status shouldBe TakeoutStatus.finished
            finished.sizeBytes.shouldNotBeNull()
            // the checksum is what lets a caller verify a download that may be large
            finished.sha256.shouldNotBeNull().length shouldBe 64
            sha256Of(finished) shouldBe finished.sha256

            val download = takeoutService.download(takeout.id, adminPermissions()).shouldNotBeNull()
            entryNames(takeoutService.open(download)!!) shouldContain "takeout.json"
        }

        @Test
        fun `a takeout that failed leaves no archive behind and says why`() {
            val deployment = pagesDeployment()
            val takeout = takeoutService.request(deployment.id, adminPermissions())

            `when`(s3StorageBackend.listObjects(anyString(), isNull(), isNull(), isNull(), anyInt()))
                .thenThrow(RuntimeException("the storage is on fire"))

            takeoutJob.executeForEntity(takeout, JobDataMap())

            val failed = repository.get(takeout.id, adminPermissions()).shouldNotBeNull()
            failed.status.status shouldBe TakeoutStatus.failed
            failed.error.shouldNotBeNull() shouldContain "on fire"
            // the partial archive is gone, so a retry starts clean
            storage
                .list(
                    BlobPath(
                        deployment.service.resourceGroup.tenant.resourceId,
                        emptyList(),
                        listOf(StorageConstants.TAKEOUTS_DIRECTORY),
                    ),
                ).shouldBeEmpty()
        }

        @Test
        fun `a finished takeout frees the deployment for another one`() {
            val deployment = pagesDeployment()
            val first = takeoutService.request(deployment.id, adminPermissions())
            takeoutJob.executeForEntity(first, JobDataMap())

            val second = takeoutService.request(deployment.id, adminPermissions())

            second.id shouldNotBe first.id
            second.status.status shouldBe TakeoutStatus.created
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
            val finished = repository.get(takeout.id, adminPermissions())!!

            // nothing is old enough yet
            takeoutService.sweep()
            storage.stat(takeoutBlobPath(finished)).shouldNotBeNull()

            // sweeping to a cutoff in the future is the same as everything being old
            takeoutService.sweep(expireBefore = modelNow().plusDays(1), staleBefore = modelNow().plusDays(1))

            storage.stat(takeoutBlobPath(finished)).shouldBeNull()
            repository.get(takeout.id, adminPermissions())!!.status.status shouldBe TakeoutStatus.expired

            // an abandoned run is failed, so its deployment is not blocked forever
            val stranded = takeoutService.request(deployment.id, adminPermissions())
            repository.markRunning(stranded.id)
            takeoutService.sweep(expireBefore = modelNow().plusDays(1), staleBefore = modelNow().plusDays(1))

            repository.get(stranded.id, adminPermissions())!!.status.status shouldBe TakeoutStatus.failed
            // and the freed slot can be used again
            takeoutService.request(deployment.id, adminPermissions()).status.status shouldBe TakeoutStatus.created
        }

        @Test
        fun `a request is logged once, and so is the expiry of its archive`() {
            val deployment = pagesDeployment()
            val takeout = takeoutService.request(deployment.id, adminPermissions())
            // the second request hands back the takeout in flight, so it adds no entry
            takeoutService.request(deployment.id, adminPermissions())

            val service = takeout.service.name.name
            val environment = takeout.environment.logText()
            takeoutLines(takeout) shouldBe listOf("takeout requested for service '$service' in $environment")

            takeoutJob.executeForEntity(takeout, JobDataMap())
            takeoutService.sweep(expireBefore = modelNow().plusDays(1), staleBefore = modelNow().plusDays(1))

            takeoutLines(takeout) shouldContain "takeout for service '$service' expired, the archive was removed"
        }

        @Test
        fun `an abandoned run is logged as an error`() {
            val deployment = pagesDeployment()
            val stranded = takeoutService.request(deployment.id, adminPermissions())
            repository.markRunning(stranded.id)

            takeoutService.sweep(expireBefore = modelNow().plusDays(1), staleBefore = modelNow().plusDays(1))

            val abandoned = "takeout for service '${stranded.service.name.name}' was aborted, the export gave no result"
            takeoutLines(stranded) shouldContain abandoned
            activityLogService
                .logs(adminPermissions(), stranded.service.id)
                .items
                .single { it.line == abandoned }
                .severity shouldBe ActivityLogSeverity.error
        }

        /**
         * A takeout has no scope of its own; its entries are filed under the service, together
         * with everything else that service did. Every takeout line opens with the word, which
         * is what separates them again.
         */
        private fun takeoutLines(takeout: TakeoutEntity) =
            activityLogService
                .logs(adminPermissions(), takeout.service.id)
                .items
                .map { it.line }
                .filter { it.startsWith("takeout") }
    }
