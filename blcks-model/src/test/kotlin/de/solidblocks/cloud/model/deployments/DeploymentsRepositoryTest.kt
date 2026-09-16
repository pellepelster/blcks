package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.tenantPermissions
import de.solidblocks.cloud.model.resources.parsePermissions
import de.solidblocks.cloud.model.servers.ServerDeletionResult
import de.solidblocks.cloud.model.services.ServiceDeleteResult
import de.solidblocks.cloud.model.services.ServiceEntity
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
            created.server.shouldNotBeNull().id shouldBe fixture.server.id
            created.version shouldBe 0
            created.supersededBy.shouldBeNull()

            repository.get(created.id, adminPermissions())?.id shouldBe created.id
        }

        @Test
        fun `requestDeletion records the request and keeps the deployment active until it is done`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested

            val requested = repository.get(deployment.id, adminPermissions()).shouldNotBeNull()
            requested.deletionRequested.shouldNotBeNull()
            requested.deleted.shouldBeNull()
            // it still holds its resources, so it is still what the service runs there
            requested.isActive shouldBe true
            repository.activeDeployment(fixture.environment.id, fixture.service.id, adminPermissions())?.id shouldBe deployment.id
            // asking again is not an error; the request stands
            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.AlreadyRequested
        }

        /**
         * The window the server's diff and apply skip their fires for: open from the delete request
         * until the row is marked deleted, which is exactly when the destroy job has work.
         */
        @Test
        fun `destroyingDeployments names the deployments a destroy is taking off the server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val server = fixture.server.id
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            // nothing asked for yet, so nothing is going
            repository.deploymentsToDestroy(server, adminPermissions()).shouldBeEmpty()

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested
            repository.deploymentsToDestroy(server, adminPermissions()).map { it.id } shouldContainExactly listOf(deployment.id)

            repository.markDeleted(deployment.id).marked shouldBe true
            repository.deploymentsToDestroy(server, adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `destroyingDeployments leaves out a deployment of another server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested

            repository.deploymentsToDestroy(other.server.id, adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `requestDeletion refuses a superseded deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val first = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.requestDeletion(first.id, adminPermissions()) shouldBe DeploymentDeletionResult.NotActive
        }

        @Test
        fun `requestDeletion refuses while a takeout is pending`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            modelTestbed.takeoutsRepository.create(deployment.id, adminPermissions())

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.TakeoutPending

            repository
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldBeNull()
        }

        /** A second service of the fixture's group whose version 0 links to the fixture's service. */
        private fun linkingService(
            modelTestbed: ModelTestbed,
            fixture: ModelTestbed.ServiceFixture,
        ): ServiceEntity {
            val source =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("source"),
                    "docker",
                    adminPermissions(),
                )
            modelTestbed.serviceLinksRepository.link(source.id, fixture.tenant.id, 0, listOf(fixture.service.id))
            return source
        }

        /** The linking service reads its variables from this deployment while it runs beside it. */
        @Test
        fun `requestDeletion refuses while a service that links to the service runs in the environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val source = linkingService(modelTestbed, fixture)
            modelTestbed.serviceEnvironmentsRepository.create(source.id, fixture.environment.id, adminPermissions())
            repository.create(source.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Linked(source.name)

            repository
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldBeNull()
        }

        /** A link that runs nowhere reads nothing; the service delete is what holds that one. */
        @Test
        fun `requestDeletion allows an undeploy while the linking service is not deployed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            linkingService(modelTestbed, fixture)

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested
        }

        /** A link resolves in one environment, so a rollout elsewhere does not read this one. */
        @Test
        fun `requestDeletion allows an undeploy while the linking service runs only in another environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val source = linkingService(modelTestbed, fixture)
            val other =
                modelTestbed.environmentsRepository
                    .create(fixture.tenant.id, randomName("staging"), false, adminPermissions())
                    .created()
            modelTestbed.serviceEnvironmentsRepository.create(source.id, other.id, adminPermissions())
            repository.create(source.id, other.id, adminPermissions(), version = 0)

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested
        }

        /** The link belongs to a version; once the rollout that holds it is superseded, it holds nothing. */
        @Test
        fun `requestDeletion allows an undeploy once the linking rollout is superseded by a version without the link`(
            modelTestbed: ModelTestbed,
        ) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val source = linkingService(modelTestbed, fixture)
            modelTestbed.serviceEnvironmentsRepository.create(source.id, fixture.environment.id, adminPermissions())
            repository.create(source.id, fixture.environment.id, adminPermissions(), version = 0)
            val unlinked = modelTestbed.servicesRepository.update(source.id, emptyMap(), adminPermissions()).shouldNotBeNull()
            repository.create(
                source.id,
                fixture.environment.id,
                adminPermissions(),
                version = unlinked.configurationVersion.shouldNotBeNull(),
            )

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested
        }

        /** Superseding it would strand the request on a row nothing reconciles. */
        @Test
        fun `create refuses to supersede a deployment whose undeploy was requested`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested

            shouldThrow<IllegalStateException> {
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            }

            // the request stands, on the deployment that is still the active one
            repository.activeDeployment(fixture.environment.id, fixture.service.id, adminPermissions())?.id shouldBe deployment.id
            repository
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldNotBeNull()
        }

        /** The first deployment makes the pair before its row; `fk_deployments_service_environment` holds it. */
        @Test
        fun `create refuses a service that has no pair in the environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other =
                modelTestbed.environmentsRepository
                    .create(
                        fixture.tenant.id,
                        randomName("environment"),
                        false,
                        adminPermissions(),
                    ).created()

            shouldThrow<IllegalStateException> {
                repository.create(fixture.service.id, other.id, adminPermissions(), version = 0)
            }

            // the check says why; the foreign key holds even for a direct write
            shouldThrow<DataIntegrityViolationException> {
                modelTestbed.dsl
                    .insertInto(DEPLOYMENTS)
                    .columns(
                        DEPLOYMENTS.ID,
                        DEPLOYMENTS.RESOURCE_ID,
                        DEPLOYMENTS.SERVICE,
                        DEPLOYMENTS.ENVIRONMENT,
                        DEPLOYMENTS.VERSION,
                        DEPLOYMENTS.CREATED,
                        DEPLOYMENTS.TENANT,
                    ).values(newId(), newResourceId(), fixture.service.id.uuid, other.id.uuid, 0, modelNow(), fixture.tenant.id.uuid)
                    .execute()
            }

            // with the pair there, an unpinned one deploys onto no machine
            modelTestbed.serviceEnvironmentsRepository.create(fixture.service.id, other.id, adminPermissions())
            repository.create(fixture.service.id, other.id, adminPermissions(), version = 0).server.shouldBeNull()
        }

        /** The deferred foreign key alone would let a row point at itself. */
        @Test
        fun `a deployment cannot supersede itself`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            shouldThrow<DataIntegrityViolationException> {
                modelTestbed.dsl
                    .update(DEPLOYMENTS)
                    .set(DEPLOYMENTS.SUPERSEDED_BY, deployment.id.uuid)
                    .where(DEPLOYMENTS.ID.eq(deployment.id.uuid))
                    .execute()
            }
        }

        @Test
        fun `requestDeletion answers not found outside the permissions`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val other = modelTestbed.tenantFixture().tenant

            repository.requestDeletion(deployment.id, tenantPermissions(other.name)) shouldBe DeploymentDeletionResult.NotFound
        }

        /**
         * `deleted` is what the reconcile loop will set once the destroy is done; until it exists
         * the column is written directly. A deleted deployment is history: it frees the pair for a
         * first deployment, and it no longer counts as what the service runs.
         */
        @Test
        fun `markDeleted closes a requested delete once, and only a requested one`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            // nobody asked: a destroy that fires on a deployment not being deleted marks nothing
            repository.markDeleted(deployment.id).marked shouldBe false
            repository
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deleted
                .shouldBeNull()

            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested
            repository.markDeleted(deployment.id).marked shouldBe true
            val deleted =
                repository
                    .get(deployment.id, adminPermissions())
                    .shouldNotBeNull()
                    .deleted
                    .shouldNotBeNull()

            // a second run after the first went through leaves the timestamp where it is
            repository.markDeleted(deployment.id).marked shouldBe false
            repository.get(deployment.id, adminPermissions()).shouldNotBeNull().deleted shouldBe deleted
        }

        @Test
        fun `a deleted deployment frees its pair and is not active`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested
            repository.markDeleted(deployment.id).marked shouldBe true

            repository.get(deployment.id, adminPermissions()).shouldNotBeNull().isActive shouldBe false
            repository.activeDeployment(fixture.environment.id, fixture.service.id, adminPermissions()).shouldBeNull()
            repository.requestDeletion(deployment.id, adminPermissions()) shouldBe DeploymentDeletionResult.NotActive
            // the service can be deleted once its machine is gone: nothing runs it any more
            modelTestbed.servicesRepository.markDeleted(fixture.service.id, adminPermissions()) shouldBe
                ServiceDeleteResult.ServerDeleting
            modelTestbed.serversRepository.markDeleted(fixture.server.id) shouldBe true
            modelTestbed.servicesRepository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted
        }

        @Test
        fun `a deployment after a deleted one is a first deployment, not a supersede`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            repository.requestDeletion(deployment.id, adminPermissions())

            // the machine goes with the deployment it was the last one on
            repository.markDeleted(deployment.id).servers shouldContainExactly listOf(fixture.server.id)

            // and the pair takes nothing while that machine is being destroyed
            shouldThrow<IllegalStateException> {
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            }

            modelTestbed.serversRepository.markDeleted(fixture.server.id) shouldBe true

            val next = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            // the deleted one is not superseded, and the slot the machine left is vacant, so the
            // rollout after the undeploy runs on none until a machine is placed in it again
            repository
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .supersededBy
                .shouldBeNull()
            next.server.shouldBeNull()
            repository.activeDeployment(fixture.environment.id, fixture.service.id, adminPermissions())?.id shouldBe next.id
        }

        /** The undeploy is over when the machine is gone, not when the deployment says deleted. */
        @Test
        fun `create refuses while a machine of the pair is being destroyed`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            modelTestbed.serversRepository.requestDeletion(fixture.server.id, adminPermissions()) shouldBe
                ServerDeletionResult.Requested

            shouldThrow<IllegalStateException> {
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            }

            repository.activeDeployment(fixture.environment.id, fixture.service.id, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `create rejects a deployment for a deleted service`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            modelTestbed.servicesRepository.markDeleted(fixture.service.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted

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
                modelTestbed.environmentsRepository
                    .create(
                        tenant = tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            modelTestbed.serviceEnvironmentsRepository.create(serviceA.id, environment.id, adminPermissions())
            modelTestbed.serviceEnvironmentsRepository.create(serviceB.id, environment.id, adminPermissions())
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

        /** The machine is the pair's; the deployment records the one it was pinned to. */
        @Test
        fun `create puts the deployment on the machine its pair is pinned to`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                repository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            val fetched = repository.get(deployment.id, adminPermissions())!!
            fetched.server.shouldNotBeNull().id shouldBe fixture.server.id
            fetched.server!!.name shouldBe fixture.server.name
        }

        /** A service stays on its server in an environment, which is what the pin says. */
        @Test
        fun `a redeployment lands on the machine the pair is pinned to`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val first =
                repository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            val second = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            second.server.shouldNotBeNull().id shouldBe fixture.server.id
            repository
                .get(first.id, adminPermissions())!!
                .server
                .shouldNotBeNull()
                .id shouldBe fixture.server.id
        }

        /** Nothing is pinned, so there is no machine to land on - a page deploys like this. */
        @Test
        fun `a deployment of an unpinned pair runs on no machine`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            val deployment =
                repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            deployment.server.shouldBeNull()
        }

        @Test
        fun `the active deployment is reachable by its server, superseded ones are not`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            repository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )
            // the redeploy lands on the same machine and supersedes the first deployment
            val second = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            // a serverless deployment elsewhere never surfaces through a server
            val other = modelTestbed.serviceFixture()
            repository.create(other.service.id, other.environment.id, adminPermissions(), version = 0)

            repository.activeDeployments(fixture.server.id, adminPermissions()).map { it.id } shouldBe listOf(second.id)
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
        fun `hasInstanceOn holds only for the servers the deployment runs on`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.serviceFixture()
            val deployment = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.hasInstanceOn(deployment.resourceId, fixture.server.id) shouldBe true
            // the machine of another tenant runs no instance of this deployment
            repository.hasInstanceOn(deployment.resourceId, other.server.id) shouldBe false
        }

        @Test
        fun `hasInstanceOn is false for a deployment that does not exist`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            repository.hasInstanceOn(DeploymentResourceId(newResourceId()), fixture.server.id) shouldBe false
        }

        @Test
        fun `hasInstanceOn holds for a superseded deployment`(modelTestbed: ModelTestbed) {
            // a run that reports after its deployment was superseded still reports for its own
            // machine, and a destroy job provisions the deployment it removes
            val fixture = modelTestbed.serviceFixture()
            val first = repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            repository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            repository.hasInstanceOn(first.resourceId, fixture.server.id) shouldBe true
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
