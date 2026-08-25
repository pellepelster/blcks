package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class DeploymentsRepositoryTest
    @Autowired
    constructor(
        private val repository: DeploymentsRepository,
        private val healthRepository: EntityHealthRepository,
        val statusRepository: EntityStatusRepository,
    ) {
        @Test
        fun `create persists a deployment retrievable by id with its breadcrumbs`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val created =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            created.service.id shouldBe fixture.service.id
            created.environment.id shouldBe fixture.environment.id
            created.server.shouldBeNull()
            created.version shouldBe 0
            created.supersededBy.shouldBeNull()

            repository.get(created.id, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `create rejects a deployment for a deleted service`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            modelTestbed.servicesRepository.markDeleted(fixture.service.id, adminPermissions()) shouldBe true

            shouldThrow<IllegalStateException> {
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            }
        }

        @Test
        fun `create persists the pinned configuration version`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            // versions 1..3; the composite foreign key only lets a deployment pin one that exists
            repeat(3) {
                modelTestbed.servicesRepository.update(fixture.service.id, mapOf("round" to it), adminPermissions())
            }

            val created =
                repository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 3,
                )

            created.version shouldBe 3

            repository.get(created.id, adminPermissions())!!.version shouldBe 3
        }

        /** The composite foreign key, not application code, is what rejects an unknown version. */
        @Test
        fun `create refuses to pin a configuration version that does not exist`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            shouldThrow<DataIntegrityViolationException> {
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 7)
            }
        }

        @Test
        fun `creating a new deployment supersedes the previous active one`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val first = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val second =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.activeDeployments(fixture.environment.id, adminPermissions()).let {
                it shouldHaveSize 1
                it.single().id shouldBe second.id
            }
            repository.isActive(first.id, adminPermissions()) shouldBe false
            repository.isActive(second.id, adminPermissions()) shouldBe true
            repository.previousDeployment(second.id, adminPermissions())?.id shouldBe first.id
            repository.previousDeployment(second.id, ResourcePermissions()).shouldBeNull()
        }

        @Test
        fun `the active deployment is listable for the environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            val active = repository.activeDeployments(fixture.environment.id, adminPermissions())

            active shouldHaveSize 1
            active.single().id shouldBe deployment.id
        }

        @Test
        fun `a deployment carries service, resource group and tenant references from the list joins`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val created =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            created.service.id shouldBe fixture.service.id
            created.service.name shouldBe fixture.service.name
            created.service.type shouldBe fixture.service.type
            created.service.resourceGroup.id shouldBe fixture.resourceGroup.id
            created.service.resourceGroup.tenant.id shouldBe fixture.tenant.id
            created.environment.tenant.id shouldBe fixture.tenant.id
        }

        @Test
        fun `deployments are retrievable by resource id and listable by service, environment and tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.get(deployment.resourceId, adminPermissions())?.id shouldBe deployment.id
            repository.list(fixture.service.id, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
            repository.list(fixture.environment.id, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
            repository.list(fixture.tenant.id, adminPermissions()).map { it.id } shouldBe listOf(deployment.id)
            repository.hasActiveDeployment(fixture.environment.id, fixture.service.id, adminPermissions()) shouldBe true
        }

        @Test
        fun `the active deployment is reachable by service, tenant and globally`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val first = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val second =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository
                .activeDeployment(
                    fixture.environment.id,
                    fixture.service.id,
                    adminPermissions(),
                )?.id shouldBe second.id
            repository.activeDeployments(fixture.service.id, adminPermissions()).map { it.id } shouldBe listOf(second.id)
            repository.activeDeployments(fixture.tenant.id, adminPermissions()).map { it.id } shouldBe listOf(second.id)
            repository.activeDeployments(adminPermissions()).map { it.id } shouldBe listOf(second.id)
            repository.previousDeployment(second.id, adminPermissions())?.id shouldBe first.id
        }

        @Test
        fun `a resource group scoped permission only exposes that group's deployments`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val groupA = modelTestbed.resourceGroupsRepository.create(tenant.id, "rga", adminPermissions())
            val groupB = modelTestbed.resourceGroupsRepository.create(tenant.id, "rgb", adminPermissions())
            val serviceA =
                modelTestbed.servicesRepository.create(groupA.id, randomName("service"), "docker", adminPermissions())
            val serviceB =
                modelTestbed.servicesRepository.create(groupB.id, randomName("service"), "docker", adminPermissions())

            val environment =
                modelTestbed.environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName("environment"),
                    publicDefault = false,
                    permissions = adminPermissions(),
                )

            val deploymentA = repository.create(serviceA.id, environment.id, adminPermissions(), version = 0)
            repository.create(serviceB.id, environment.id, adminPermissions(), version = 0)

            repository.list(adminPermissions()) shouldHaveSize 2
            repository
                .list("srn:*:${tenant.name.name}:rga:*:*".parsePermissions())
                .map { it.id } shouldBe listOf(deploymentA.id)
        }

        @Test
        fun `a deployment still resolves its service after the service is updated`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            // the service is updated in place, so it keeps its id
            modelTestbed.servicesRepository
                .update(fixture.service.id, mapOf("image" to "nginx"), adminPermissions())
                .shouldNotBeNull()

            repository.get(deployment.id, adminPermissions())!!.service.id shouldBe fixture.service.id
        }

        @Test
        fun `entity status surfaces on the deployment and drives runningDeployments`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.get(deployment.id, adminPermissions())!!.status.status shouldBe DeploymentStatus.unknown
            repository.runningDeployments(fixture.service.id, fixture.environment.id, adminPermissions()) shouldBe 0

            statusRepository.updateStatus(deployment.id, DeploymentStatus.working)

            repository.get(deployment.id, adminPermissions())!!.status.status shouldBe DeploymentStatus.working
            repository.runningDeployments(fixture.service.id, fixture.environment.id, adminPermissions()) shouldBe 1
            repository.runningDeployments(fixture.service.id, fixture.environment.id, ResourcePermissions()) shouldBe 0
        }

        @Test
        fun `create links the deployment to its target server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                repository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            val fetched = repository.get(deployment.id, adminPermissions())!!
            fetched.server.shouldNotBeNull().id shouldBe fixture.server.id
            fetched.server!!.name shouldBe fixture.server.name
        }

        @Test
        fun `a redeployment inherits the superseded deployment's server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val first =
                repository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            val second = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            second.server.shouldNotBeNull().id shouldBe fixture.server.id
            repository
                .get(first.id, adminPermissions())!!
                .server
                .shouldNotBeNull()
                .id shouldBe fixture.server.id
        }

        @Test
        fun `create rejects a server when superseding an active deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            repository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
                server = fixture.server.id,
            )

            shouldThrow<IllegalStateException> {
                repository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )
            }
        }

        @Test
        fun `the active deployment is reachable by its server, superseded ones are not`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            repository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
                server = fixture.server.id,
            )
            // the redeploy inherits the server and supersedes the first deployment
            val second = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            // a serverless deployment elsewhere never surfaces through a server
            val other = modelTestbed.serviceFixture()
            repository.create(other.service.id, other.environment.id, adminPermissions(), version = 0)

            repository.activeDeployments(fixture.server.id, adminPermissions()).map { it.id } shouldBe listOf(second.id)
        }

        @Test
        fun `a server cannot be targeted by two active deployments`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val otherService = modelTestbed.serviceFixture()
            repository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
                server = fixture.server.id,
            )

            shouldThrow<DataIntegrityViolationException> {
                repository.create(
                    otherService.service.id,
                    otherService.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )
            }
        }

        @Test
        fun `a deployment surfaces its latest health via the join, defaulting to unknown`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.get(deployment.id, adminPermissions())!!.health.status shouldBe HealthStatus.unknown

            healthRepository.updateStatus(deployment.id, HealthStatus.unhealthy)
            healthRepository.updateStatus(deployment.id, HealthStatus.healthy)

            repository.get(deployment.id, adminPermissions())!!.health.status shouldBe HealthStatus.healthy
        }

        @Test
        fun `a deployment is visible to its own tenant's permissions`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository
                .list(ResourcePermissions.tenantPermissions(fixture.tenant.name))
                .map { it.id } shouldContainExactly listOf(deployment.id)
        }

        @Test
        fun `create refuses a deployment whose service and environment belong to different tenants`(modelTestbed: ModelTestbed) {
            // the row would name two tenants, and reading it under one of them would hand that
            // tenant the other's half (the service name, its resource group, its tenant)
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.tenantFixture()

            shouldThrow<IllegalStateException> {
                repository.create(fixture.service.id, other.environment.id, adminPermissions(), version = 0)
            }

            repository.list(adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `the schema itself holds a deployment to one tenant`(modelTestbed: ModelTestbed) {
            // the repository check above says why; the composite foreign keys are what make it
            // impossible for anything writing the table directly
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.tenantFixture()

            shouldThrow<DataIntegrityViolationException> {
                modelTestbed.dsl
                    .insertInto(DEPLOYMENTS)
                    .columns(
                        DEPLOYMENTS.ID,
                        DEPLOYMENTS.RESOURCE_ID,
                        DEPLOYMENTS.SERVICE,
                        DEPLOYMENTS.ENVIRONMENT,
                        DEPLOYMENTS.TENANT,
                        DEPLOYMENTS.VERSION,
                        DEPLOYMENTS.CREATED,
                    ).values(
                        newId(),
                        newResourceId(),
                        fixture.service.id.uuid,
                        other.environment.id.uuid,
                        other.tenant.id.uuid,
                        0,
                        modelNow(),
                    ).execute()
            }
        }
    }
