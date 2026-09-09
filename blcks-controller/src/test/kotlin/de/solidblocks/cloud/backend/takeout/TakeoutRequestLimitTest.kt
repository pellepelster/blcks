package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.utils.RateLimitedException
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import java.util.UUID

/**
 * How the brake on takeout requests meets the service. `TakeoutRateLimiterTest` covers the bucket
 * itself; what matters here is where `TakeoutService` spends from it, which the bucket cannot see.
 *
 * The test profile raises the capacity so that every other takeout test can export one deployment
 * as often as it likes, so this class pins the production number back.
 */
@BackendServiceTest
@DisableJobs
@TestPropertySource(properties = ["solidblocks.takeout.request-limit.capacity=1"])
class TakeoutRequestLimitTest
    @Autowired
    constructor(
        private val takeoutService: TakeoutService,
        private val repository: TakeoutsRepository,
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val deploymentService: DeploymentService,
        private val environmentService: EnvironmentService,
    ) {
        /** A pages deployment, which is the only service type that can be taken out. */
        private fun pagesDeployment(): DeploymentEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)
            val page = serviceService.create(tenant.id, PagesService.TYPE, randomName("page"), emptyMap(), permissions)
            val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
            return deploymentService.create(page.id, environment.id, null, permissions)
        }

        /**
         * Frees the deployment's pending slot without running the export, which is what separates
         * the two things that stop a second takeout: the slot is the index, the wait is the bucket.
         */
        private fun finish(deployment: DeploymentEntity) {
            val takeout = repository.pending(deployment.id, adminPermissions())!!
            repository.markRunning(takeout.id)
            repository.markFailed(takeout.id, "ended by the test")
        }

        @Test
        fun `a deployment whose export ended is not exported again straight away`() {
            val deployment = pagesDeployment()
            takeoutService.request(deployment.id, adminPermissions())
            finish(deployment)

            // the pending slot is free, so only the brake is left to refuse this
            shouldThrow<RateLimitedException> { takeoutService.request(deployment.id, adminPermissions()) }

            repository.list(deployment.id, adminPermissions()).size shouldBe 1
        }

        /**
         * The check sits after the short-circuit that hands back the export in flight. Were it
         * before, a console polling a running export would spend the allowance for the next one.
         */
        @Test
        fun `a request handed the export already in flight is never refused`() {
            val deployment = pagesDeployment()
            val first = takeoutService.request(deployment.id, adminPermissions())

            val second = takeoutService.request(deployment.id, adminPermissions())

            second.id shouldBe first.id
            repository.list(deployment.id, adminPermissions()).size shouldBe 1
        }

        /** A service in two environments is two deployments, and each holds data of its own. */
        @Test
        fun `a deployment in another environment is exported while the first one waits`() {
            val deployment = pagesDeployment()
            val tenant = deployment.environment.tenant
            val permissions = ResourcePermissions.tenantPermissions(tenant.name)
            val other = environmentService.create(tenant.id, "staging", false, permissions)
            val otherDeployment = deploymentService.create(deployment.service.id, other.id, null, permissions)

            takeoutService.request(deployment.id, adminPermissions())
            finish(deployment)

            shouldNotThrowAny { takeoutService.request(otherDeployment.id, adminPermissions()) }
            shouldThrow<RateLimitedException> { takeoutService.request(deployment.id, adminPermissions()) }
        }
    }
