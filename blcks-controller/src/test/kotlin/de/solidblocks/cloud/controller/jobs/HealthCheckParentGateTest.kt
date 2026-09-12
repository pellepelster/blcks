package de.solidblocks.cloud.controller.jobs

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.deployment.DeploymentDiffJob
import de.solidblocks.cloud.backend.deployment.DeploymentHealthCheckJob
import de.solidblocks.cloud.backend.domain.DomainHealthCheckJob
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentHealthCheckJob
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerHealthCheckJob
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.JobTurn
import de.solidblocks.cloud.controller.service.ServiceHealthCheckJob
import de.solidblocks.cloud.controller.tenant.TenantHealthCheckJob
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class HealthCheckParentGateTest
    @Autowired
    constructor(
        private val tenantHealthCheckJob: TenantHealthCheckJob,
        private val environmentHealthCheckJob: EnvironmentHealthCheckJob,
        private val serverHealthCheckJob: ServerHealthCheckJob,
        private val serviceHealthCheckJob: ServiceHealthCheckJob,
        private val domainHealthCheckJob: DomainHealthCheckJob,
        private val deploymentDiffJob: DeploymentDiffJob,
        private val deploymentHealthCheckJob: DeploymentHealthCheckJob,
        private val domainService: DomainService,
        private val entityHealthService: EntityHealthService,
        private val entityStatusService: EntityStatusService,
    ) {
        @Test
        fun `every health check waits for the entity above it`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val domain = domainService.create(fixture.tenant.id, "watched.example.com", adminPermissions())

            tenantHealthCheckJob.parentEntity(fixture.tenant).shouldBeNull()

            val environmentParent = environmentHealthCheckJob.parentEntity(fixture.environment).shouldNotBeNull()
            environmentParent.reference.id shouldBe fixture.tenant.id
            // the gate reads the raw status timeline, so the binding to the parent's vocabulary matters
            environmentParent.statusOf("ok") shouldBe TenantStatus.ok

            val serverParent = serverHealthCheckJob.parentEntity(fixture.server).shouldNotBeNull()
            serverParent.reference.id shouldBe fixture.environment.id
            serverParent.statusOf("ok") shouldBe EnvironmentStatus.ok

            serviceHealthCheckJob
                .parentEntity(fixture.service)
                .shouldNotBeNull()
                .reference.id shouldBe fixture.tenant.id
            domainHealthCheckJob
                .parentEntity(domain)
                .shouldNotBeNull()
                .reference.id shouldBe fixture.tenant.id
        }

        @Test
        fun `a health check waits for the parent's first healthy result and keeps running after it`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val parent = serverHealthCheckJob.parentEntity(fixture.server).shouldNotBeNull().reference

            serverHealthCheckJob.parentHealthAllowsRun(fixture.server, parent) shouldBe false

            entityHealthService.updateStatus(fixture.environment.id, HealthStatus.unhealthy)
            serverHealthCheckJob.parentHealthAllowsRun(fixture.server, parent) shouldBe false

            entityHealthService.updateStatus(fixture.environment.id, HealthStatus.healthy)
            serverHealthCheckJob.parentHealthAllowsRun(fixture.server, parent) shouldBe true

            // a parent that fails later says nothing about the entity, so the check goes on
            entityHealthService.updateStatus(fixture.environment.id, HealthStatus.unhealthy)
            serverHealthCheckJob.parentHealthAllowsRun(fixture.server, parent) shouldBe true
        }

        @Test
        fun `the health check of a deployment also waits for its own first rollout`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            // The parent gate is the machine, which answers before the rollout onto it is complete.
            entityHealthService.updateStatus(fixture.server.id, HealthStatus.healthy)
            val parent = deploymentHealthCheckJob.parentEntity(deployment).shouldNotBeNull().reference
            deploymentHealthCheckJob.parentHealthAllowsRun(deployment, parent) shouldBe true

            deploymentHealthCheckJob.turn(deployment).shouldBeInstanceOf<JobTurn.StandAside>()

            entityStatusService.updateStatus(deployment, DeploymentStatus.idle)
            deploymentHealthCheckJob.turn(deployment) shouldBe JobTurn.Run
        }

        @Test
        fun `a job that changes its entity still needs the parent healthy right now`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )
            val parent = deploymentDiffJob.parentEntity(deployment).shouldNotBeNull().reference

            entityHealthService.updateStatus(fixture.server.id, HealthStatus.healthy)
            deploymentDiffJob.parentHealthAllowsRun(deployment, parent) shouldBe true

            entityHealthService.updateStatus(fixture.server.id, HealthStatus.unhealthy)
            deploymentDiffJob.parentHealthAllowsRun(deployment, parent) shouldBe false
        }
    }
