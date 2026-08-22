package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.anyArg
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean

/**
 * What happens to a supersede when the old deployment's jobs refuse to die. The job manager is
 * mocked so the drain's answer can be dictated; the drain itself is covered in JobManagerTest.
 */
@BackendServiceTest
class DeploymentSupersedeBusyTest
    @Autowired
    constructor(
        private val deploymentService: DeploymentService,
        private val servicesRepository: ServicesRepository,
    ) {
        @MockitoBean
        val jobManager: JobManager = mock()

        @Test
        fun `a supersede whose drain fails is rolled back and reported busy`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(fixture.resourceGroup.id, randomName("service"), "pages", adminPermissions())

            val first = deploymentService.create(service.id, fixture.environment.id, version = 0, adminPermissions())
            // an environment refuses the version it already runs, so the supersede is of a newer one
            servicesRepository.update(service.id, mapOf("image" to "nginx:1.27"), adminPermissions())

            // the run of the first deployment refuses to stop within the drain
            `when`(jobManager.stopAndDeleteAllJobsForEntity(anyArg<DeploymentEntity>(), anyArg())).thenReturn(false)

            shouldThrow<DeploymentBusyException> {
                deploymentService.create(service.id, fixture.environment.id, version = 1, adminPermissions())
            }

            // rolled back: the first deployment is still the active one, nothing superseded it
            val active = deploymentService.listActive(service.id, adminPermissions()).single()
            active.id shouldBe first.id
            active.supersededBy shouldBe null
        }

        @Test
        fun `a supersede whose drain succeeds goes through`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(fixture.resourceGroup.id, randomName("service"), "pages", adminPermissions())

            val first = deploymentService.create(service.id, fixture.environment.id, version = 0, adminPermissions())
            // an environment refuses the version it already runs, so the supersede is of a newer one
            servicesRepository.update(service.id, mapOf("image" to "nginx:1.27"), adminPermissions())

            `when`(jobManager.stopAndDeleteAllJobsForEntity(anyArg<DeploymentEntity>(), anyArg())).thenReturn(true)

            val second = deploymentService.create(service.id, fixture.environment.id, version = 1, adminPermissions())

            deploymentService
                .listActive(service.id, adminPermissions())
                .single()
                .id shouldBe second.id
        }
    }
