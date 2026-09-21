package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.executableJarBytes
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.controller.testsupport.jobKeyFor
import de.solidblocks.cloud.controller.testsupport.seedBackupRepository
import de.solidblocks.cloud.controller.utils.EntityNotFoundException
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.core.artifact.ArtifactService
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
// The scheduler stays stopped: these tests assert which jobs were scheduled, never their
// effect, and letting a diff and its apply run against the entities under test made this
// class fail intermittently.
@DisableJobs
class DeploymentServiceTest
    @Autowired
    constructor(
        private val deploymentService: DeploymentService,
        private val servicesRepository: ServicesRepository,
        private val serviceService: ServiceService,
        private val artifactService: ArtifactService,
        private val scheduler: Scheduler,
        private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
        private val secretService: SecretService,
        private val activityLogService: ActivityLogService,
    ) {
        data class Fixture(
            val tenant: TenantId,
            val service: ServiceId,
            val environment: EnvironmentId,
        )

        private fun fixture(
            modelTestbed: ModelTestbed,
            withServiceConfig: Boolean = true,
        ): Fixture {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    "pages",
                    adminPermissions(),
                    if (withServiceConfig) mapOf("image" to "nginx") else null,
                )
            return Fixture(fixture.tenant.id, service.id, fixture.environment.id)
        }

        /** Real jar bytes, because selecting one goes through JavaSpringService's content check. */
        private fun storeJar(
            service: ServiceId,
            marker: String,
        ) = artifactService.store(
            ArtifactType.JavaSpringJar,
            service,
            filename = "app.jar",
            contentType = "application/java-archive",
            permissions = adminPermissions(),
        ) { executableJarBytes(marker).inputStream() }

        /**
         * A java-spring service with an application selected. The type runs on a server of its own,
         * so its first deployment names a server type. It keeps the artifact, because every version
         * it is deployed at carries one.
         */
        private data class Deployable(
            val service: ServiceId,
            val environment: EnvironmentId,
            val serverType: ServerTypeId,
            val artifact: String,
        )

        private fun deployable(modelTestbed: ModelTestbed): Deployable {
            val (service, environment) = javaSpringService(modelTestbed)
            val artifact = storeJar(service, "first").id.uuid.toString()
            writeConfiguration(service, artifact, "bar")
            return Deployable(service, environment, modelTestbed.serverTypeFixture().serverType.id, artifact)
        }

        /** A version of its own to deploy, still carrying the application the type insists on. */
        private fun Deployable.bump(marker: String) = writeConfiguration(service, artifact, marker)

        private fun javaSpringService(modelTestbed: ModelTestbed): Pair<ServiceId, EnvironmentId> {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    JavaSpringService.TYPE,
                    adminPermissions(),
                )
            return service.id to fixture.environment.id
        }

        /**
         * Goes through ServiceService, not the repository: writing the configuration and linking
         * the artifacts it references is one transaction there. Returns the version it wrote, so
         * no test hard-codes the sequence.
         */
        private fun writeConfiguration(
            service: ServiceId,
            artifact: String,
            foo: String,
        ): Int {
            serviceService.update(
                service,
                mapOf(JavaSpringServiceConfig.ARTIFACT to artifact, "foo" to foo),
                adminPermissions(),
            )
            return servicesRepository.latestConfigurationVersion(service)!!
        }

        /**
         * A new configuration version straight through the repository. The tests below need the
         * version to differ, not the managers' update hooks: PagesService deploys from its own,
         * which would be the redeployment under test.
         */
        private fun bumpVersion(service: ServiceId): Int {
            servicesRepository.update(service, mapOf("image" to randomName("nginx")), adminPermissions())
            return servicesRepository.latestConfigurationVersion(service)!!
        }

        @Test
        fun `create without a pinned version deploys the latest configuration version`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deployment.environment.id shouldBe fixture.environment
            deployment.server.shouldBeNull()
            deployment.version shouldBe 0
        }

        @Test
        fun `requestDeletion records the request and logs it`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            val requested = deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull()

            requested.deletionRequested.shouldNotBeNull()
            requested.deleted.shouldBeNull()
            // a second request is not an error: the row says the request stands
            deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull().deletionRequested shouldBe
                requested.deletionRequested
            deploymentService.requestDeletion(DeploymentId(UUID.randomUUID()), adminPermissions()).shouldBeNull()
        }

        /** From the request on, the destroy is what reconciles the deployment; nothing else may. */
        @Test
        fun `requestDeletion hands the deployment from its diff job to the destroy job`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            scheduler.hasJob("DeploymentDiffJob", deployment) shouldBe true

            deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull()

            scheduler.hasJob("DeploymentDiffJob", deployment) shouldBe false
            scheduler.hasJob("DeploymentHealthCheckJob", deployment) shouldBe false
            scheduler.hasJob("DeploymentDestroyJob", deployment) shouldBe true
        }

        /** The request survives a restart, so the destroy has to come back with it. */
        @Test
        fun `createJobs gives a deployment being deleted its destroy job back, not its diff`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull()
            scheduler.clear()

            deploymentService.createJobs()

            scheduler.hasJob("DeploymentDestroyJob", deployment) shouldBe true
            scheduler.hasJob("DeploymentDiffJob", deployment) shouldBe false
        }

        @Test
        fun `markDeleted closes the delete and records it, once`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val requested = deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull()

            deploymentService.markDeleted(requested, emptyList())

            val deleted = deploymentService.get(deployment.id, adminPermissions()).shouldNotBeNull()
            deleted.deleted.shouldNotBeNull()
            deleted.isActive shouldBe false
            // the environment is free again: a new deployment is a first one, not a supersede
            deploymentService.listActive(fixture.service, adminPermissions()).shouldBeEmpty()
            val deletedLine = "${deleted.logText()} deleted"
            activityLogService
                .logs(adminPermissions(), deployment.id)
                .items
                .map { it.line }
                .count { it == deletedLine } shouldBe 1

            // a second run of the destroy after the first went through moves nothing
            deploymentService.markDeleted(deleted, emptyList())
            deploymentService.get(deployment.id, adminPermissions()).shouldNotBeNull().deleted shouldBe deleted.deleted
            activityLogService
                .logs(adminPermissions(), deployment.id)
                .items
                .map { it.line }
                .count { it == deletedLine } shouldBe 1
        }

        /**
         * The machine is made for a deployment and named after it, so the delete takes it with it:
         * a service deleted from an environment leaves none behind to pay for.
         */
        @Test
        fun `markDeleted asks for the machine of the pair to be destroyed`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)
            val deployment = deployed(deployable)
            val requested = deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull()

            deploymentService.markDeleted(requested, emptyList())

            modelTestbed.serversRepository
                .get(deployment.server.shouldNotBeNull().id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldNotBeNull()
        }

        /**
         * The slot waits for the machine of the next deployment, and the name of the machine is
         * only free once it is destroyed, so the tenant waits for the destroy rather than for a
         * deployment that could not be provisioned.
         */
        @Test
        fun `a deployment while the machine of the pair is being destroyed is refused`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)
            val deployment = deployed(deployable)
            deploymentService.markDeleted(
                deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull(),
                emptyList(),
            )

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(
                        deployable.service,
                        deployable.environment,
                        null,
                        adminPermissions(),
                        deployable.serverType,
                    )
                }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.SERVER_DELETING)
        }

        /**
         * A deployment after a delete is a first deployment again: it names a server type and
         * brings a machine, which takes the slot of the destroyed one over - so the wireguard
         * identity the pair's connect devices trust stays, and the name of the machine is made
         * again.
         */
        @Test
        fun `a deployment after the delete brings a new machine into the slot the pair kept`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)
            val first = deployed(deployable)
            val slot =
                serviceEnvironmentsRepository
                    .get(deployable.service, deployable.environment, adminPermissions())
                    .shouldNotBeNull()
                    .servers
                    .single()
            val identity = secretService.get(SecretType.ServerWireguardPublicKey, slot.id).shouldNotBeNull()
            destroy(modelTestbed, first)

            val second =
                deploymentService.create(
                    deployable.service,
                    deployable.environment,
                    null,
                    adminPermissions(),
                    deployable.serverType,
                )

            val machine = second.server.shouldNotBeNull()
            machine.id shouldNotBe first.server!!.id
            machine.name shouldBe first.server!!.name
            val filled =
                serviceEnvironmentsRepository
                    .get(deployable.service, deployable.environment, adminPermissions())
                    .shouldNotBeNull()
                    .servers
                    .single()
            filled.id shouldBe slot.id
            filled.server.id shouldBe machine.id
            secretService.get(SecretType.ServerWireguardPublicKey, slot.id) shouldBe identity
        }

        /** The first deployment of the pair, on a machine of the named type. */
        private fun deployed(deployable: Deployable) =
            deploymentService.create(
                deployable.service,
                deployable.environment,
                null,
                adminPermissions(),
                deployable.serverType,
            )

        /** Deletes the deployment and destroys its machine, the way the two destroy jobs record it. */
        private fun destroy(
            modelTestbed: ModelTestbed,
            deployment: DeploymentEntity,
        ) {
            deploymentService.markDeleted(
                deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull(),
                emptyList(),
            )
            modelTestbed.serversRepository.markDeleted(deployment.server.shouldNotBeNull().id) shouldBe true
        }

        @Test
        fun `markDeleted does nothing for a deployment nobody asked to delete`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deploymentService.markDeleted(deployment, emptyList())

            deploymentService
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deleted
                .shouldBeNull()
        }

        @Test
        fun `requestDeletion refuses a superseded deployment with its own code`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)
            val first =
                deploymentService.create(
                    deployable.service,
                    deployable.environment,
                    null,
                    adminPermissions(),
                    deployable.serverType,
                )
            deployable.bump("baz")
            deploymentService.create(deployable.service, deployable.environment, null, adminPermissions())

            val exception = shouldThrow<ValidationErrorsException> { deploymentService.requestDeletion(first.id, adminPermissions()) }
            exception.errors.single().code shouldBe ErrorCodes.DEPLOYMENT_NOT_ACTIVE
        }

        /** An export reads the very data the removal would take; the two must not run together. */
        @Test
        fun `requestDeletion refuses while a takeout is pending, and again while it runs`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val takeout = modelTestbed.takeoutsRepository.create(deployment.id, adminPermissions())

            shouldThrow<ValidationErrorsException> {
                deploymentService.requestDeletion(deployment.id, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.TAKEOUT_PENDING

            modelTestbed.takeoutsRepository.markRunning(takeout.id) shouldBe true

            shouldThrow<ValidationErrorsException> {
                deploymentService.requestDeletion(deployment.id, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.TAKEOUT_PENDING

            // a finished export holds nothing any more
            modelTestbed.takeoutsRepository.markFinished(takeout.id, sizeBytes = 1, sha256 = "a".repeat(64)) shouldBe true

            deploymentService
                .requestDeletion(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldNotBeNull()
        }

        /** A second service of the deployed service's own group whose version 0 links to it. */
        private fun linkingService(
            modelTestbed: ModelTestbed,
            fixture: Fixture,
        ): ServiceEntity {
            val source =
                servicesRepository.create(
                    servicesRepository.get(fixture.service, adminPermissions())!!.resourceGroup.id,
                    randomName("source"),
                    "pages",
                    adminPermissions(),
                )
            modelTestbed.serviceLinksRepository.link(source.id, fixture.tenant, 0, listOf(fixture.service))
            return source
        }

        /** The linking service runs beside this one and reads its variables from it; the refusal names it. */
        @Test
        fun `requestDeletion refuses while a service that links to the service runs beside it`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val source = linkingService(modelTestbed, fixture)
            modelTestbed.serviceEnvironmentsRepository.create(source.id, fixture.environment, adminPermissions())
            modelTestbed.deploymentsRepository.create(source.id, fixture.environment, adminPermissions(), version = 0)

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.requestDeletion(deployment.id, adminPermissions())
                }.errors.single()
            error.code shouldBe ErrorCodes.SERVICE_LINKED
            error.message shouldContain source.name.name

            deploymentService
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldBeNull()
        }

        /** A link that runs nowhere in the environment reads nothing from this deployment. */
        @Test
        fun `requestDeletion allows an undeploy while the linking service does not run beside it`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            linkingService(modelTestbed, fixture)

            deploymentService
                .requestDeletion(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .deletionRequested
                .shouldNotBeNull()
        }

        /** Superseding it would strand the request on a row nothing reconciles. */
        @Test
        fun `deploying over a deployment whose undeploy was requested is refused`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            deploymentService.requestDeletion(deployment.id, adminPermissions()).shouldNotBeNull()
            bumpVersion(fixture.service)

            shouldThrow<ValidationErrorsException> {
                deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.DEPLOYMENT_UNDEPLOYING

            deploymentService
                .get(deployment.id, adminPermissions())
                .shouldNotBeNull()
                .supersededBy
                .shouldBeNull()
        }

        @Test
        fun `create with a server type creates the server and links the deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val serverType = modelTestbed.serverTypeFixture()
            val service =
                servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    JavaSpringService.TYPE,
                    adminPermissions(),
                )
            val artifact = storeJar(service.id, "first")
            writeConfiguration(service.id, artifact.id.uuid.toString(), "bar")

            val deployment =
                deploymentService.create(
                    service.id,
                    fixture.environment.id,
                    null,
                    adminPermissions(),
                    serverType.serverType.id,
                )

            val serverReference = deployment.server.shouldNotBeNull()
            serverReference.name.name shouldBe
                "${fixture.tenant.name.name}-${fixture.environment.name.name}-${service.name.name}-default-0"

            val server =
                modelTestbed.environmentServersRepository
                    .get(serverReference.id, adminPermissions())
                    .shouldNotBeNull()
            server.environment.id shouldBe fixture.environment.id
            modelTestbed.secretsRepository.get(SecretType.ServerSshPrivateKey, server.id).shouldNotBeNull()
        }

        @Test
        fun `create rejects a server type when an active deployment exists`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)
            deploymentService.create(deployable.service, deployable.environment, null, adminPermissions(), deployable.serverType)
            deployable.bump("baz")

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(
                        deployable.service,
                        deployable.environment,
                        null,
                        adminPermissions(),
                        deployable.serverType,
                    )
                }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.ALREADY_DEPLOYED)
            error.errors.map { it.field } shouldBe listOf("serverType")
        }

        /**
         * The type answers whether a deployment of it runs on a machine, and a type that serves
         * through shared infrastructure would have one booted, billed and never used.
         */
        @Test
        fun `create refuses a server type for a service that runs on shared infrastructure`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val serverType = modelTestbed.serverTypeFixture()

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(
                        fixture.service,
                        fixture.environment,
                        null,
                        adminPermissions(),
                        serverType.serverType.id,
                    )
                }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.REJECTED)
            error.errors.map { it.field } shouldBe listOf("serverType")
            deploymentService.list(fixture.service, adminPermissions()).shouldBeEmpty()
        }

        /**
         * Without one the deployment would provision nothing and report that it went well, which
         * is the one outcome nobody can see.
         */
        @Test
        fun `create refuses the first deployment of a service that needs a server without one`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(deployable.service, deployable.environment, null, adminPermissions())
                }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.REQUIRED)
            error.errors.map { it.field } shouldBe listOf("serverType")
            deploymentService.list(deployable.service, adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `a service on shared infrastructure deploys with no server at all`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deployment.server.shouldBeNull()
        }

        /**
         * The server belongs to the pair, so a redeployment reads it back rather than inheriting it
         * from the deployment it supersedes.
         */
        @Test
        fun `a redeployment lands on the machine the pair is pinned to`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)
            val first =
                deploymentService.create(
                    deployable.service,
                    deployable.environment,
                    null,
                    adminPermissions(),
                    deployable.serverType,
                )

            deployable.bump("baz")
            val second = deploymentService.create(deployable.service, deployable.environment, null, adminPermissions())

            second.server.shouldNotBeNull().id shouldBe first.server!!.id
            serviceEnvironmentsRepository
                .get(deployable.service, deployable.environment, adminPermissions())!!
                .server
                .shouldNotBeNull()
                .id shouldBe first.server!!.id
        }

        /** The first deployment that needs a machine is the one that chooses it, and it pins the pair. */
        @Test
        fun `the first deployment pins the pair to the machine it created`(modelTestbed: ModelTestbed) {
            val deployable = deployable(modelTestbed)

            val deployment =
                deploymentService.create(
                    deployable.service,
                    deployable.environment,
                    null,
                    adminPermissions(),
                    deployable.serverType,
                )

            serviceEnvironmentsRepository
                .get(deployable.service, deployable.environment, adminPermissions())!!
                .server
                .shouldNotBeNull()
                .id shouldBe deployment.server!!.id
        }

        /** A type that serves through shared infrastructure never pins one. */
        @Test
        fun `a service on shared infrastructure leaves its pair unpinned`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            serviceEnvironmentsRepository
                .get(fixture.service, fixture.environment, adminPermissions())!!
                .server
                .shouldBeNull()
        }

        @Test
        fun `create schedules the recurring deployment diff job`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            scheduler.hasJob("DeploymentDiffJob", deployment) shouldBe true
        }

        @Test
        fun `create hands the diff job over from the deployment it supersedes`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val superseded = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            bumpVersion(fixture.service)

            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            // One job per service/environment pair, so the handover is visible in the entity the
            // job carries rather than in a second job key.
            scheduler.hasJob("DeploymentDiffJob", deployment) shouldBe true
            scheduler
                .getJobDetail(jobKeyFor("DeploymentDiffJob", deployment))
                .jobDataMap
                .getString(JOB_DATA_ENTITY_ID_KEY) shouldBe deployment.id.uuid.toString()
            superseded.id shouldNotBe deployment.id
        }

        @Test
        fun `create leaves the diff job of the same service in another environment alone`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val other =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = fixture.tenant,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            val elsewhere = deploymentService.create(fixture.service, other.id, null, adminPermissions())

            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            scheduler.hasJob("DeploymentDiffJob", elsewhere) shouldBe true
        }

        /** A service is born at version 0, so even one created without configuration can deploy. */
        @Test
        fun `create deploys a service that was created without configuration at version 0`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed, withServiceConfig = false)

            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deployment.version shouldBe 0
        }

        @Test
        fun `create pins a valid configuration version`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.environment, 0, adminPermissions())

            deployment.version shouldBe 0
        }

        /**
         * The version is all a deployment says: version 1 was saved with one jar and setting,
         * version 2 with another, and deploying version 1 resolves to version 1's pair. The
         * deployment row names no artifact.
         */
        @Test
        fun `the version a deployment pins determines the artifact it runs`(modelTestbed: ModelTestbed) {
            val (service, environment) = javaSpringService(modelTestbed)

            val first = storeJar(service, "abc")
            val second = storeJar(service, "def")
            val firstVersion = writeConfiguration(service, first.id.uuid.toString(), "bar")
            writeConfiguration(service, second.id.uuid.toString(), "yolo")

            val deployment =
                deploymentService.create(
                    service,
                    environment,
                    firstVersion,
                    adminPermissions(),
                    modelTestbed.serverTypeFixture().serverType.id,
                )

            deployment.version shouldBe firstVersion
            val configuration = serviceService.getConfiguration(service, adminPermissions(), deployment.version)!!
            configuration[JavaSpringServiceConfig.ARTIFACT] shouldBe first.id.uuid.toString()
            configuration["foo"] shouldBe "bar"
        }

        /**
         * Saving a version protects its jar, not deploying one, so both saved jars survive here
         * while one that was only uploaded stays free to go.
         */
        @Test
        fun `a jar a saved version references cannot be deleted`(modelTestbed: ModelTestbed) {
            val (service, _) = javaSpringService(modelTestbed)

            val first = storeJar(service, "abc")
            val second = storeJar(service, "def")
            val neverSelected = storeJar(service, "ghi")
            writeConfiguration(service, first.id.uuid.toString(), "bar")
            writeConfiguration(service, second.id.uuid.toString(), "yolo")

            artifactService.isReferenced(first) shouldBe true
            artifactService.isReferenced(second) shouldBe true
            shouldThrow<IllegalStateException> { artifactService.delete(first) }

            artifactService.isReferenced(neverSelected) shouldBe false
            artifactService.delete(neverSelected) shouldBe true
        }

        @Test
        fun `the configuration read for a pinned version is that version's`(modelTestbed: ModelTestbed) {
            val (service, _) = javaSpringService(modelTestbed)

            val firstVersion = writeConfiguration(service, storeJar(service, "abc").id.uuid.toString(), "bar")
            val secondVersion = writeConfiguration(service, storeJar(service, "def").id.uuid.toString(), "yolo")

            serviceService.getConfiguration(service, adminPermissions(), firstVersion)!!["foo"] shouldBe "bar"
            serviceService.getConfiguration(service, adminPermissions(), secondVersion)!!["foo"] shouldBe "yolo"
            serviceService.getConfiguration(service, adminPermissions())!!["foo"] shouldBe "yolo"
        }

        @Test
        fun `create answers an unknown environment as a not found`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<EntityNotFoundException> {
                deploymentService.create(fixture.service, EnvironmentId(UUID.randomUUID()), null, adminPermissions())
            }
        }

        @Test
        fun `create rejects an unknown configuration version as invalid input`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(fixture.service, fixture.environment, 99, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.INVALID_VALUE
            error.errors.single().field shouldBe "version"
        }

        @Test
        fun `create answers an unknown service as a not found`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<EntityNotFoundException> {
                deploymentService.create(ServiceId(UUID.randomUUID()), fixture.environment, null, adminPermissions())
            }
        }

        @Test
        fun `create rejects a service type no manager is registered for`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    "no-such-type",
                    adminPermissions(),
                )

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(service.id, fixture.environment.id, null, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.UNKNOWN_TYPE

            // Refused before anything is made, so no row is left for an apply that could not run.
            serviceEnvironmentsRepository.get(service.id, fixture.environment.id, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `create rejects an unknown server type as invalid input`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            // refused before anything is made, rather than by the machine create it would reach
            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(
                        fixture.service,
                        fixture.environment,
                        null,
                        adminPermissions(),
                        ServerTypeId(UUID.randomUUID()),
                    )
                }

            error.errors.single().code shouldBe ErrorCodes.INVALID_VALUE
            error.errors.single().field shouldBe "serverType"
        }

        @Test
        fun `deploying the version an environment already runs is refused`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.ALREADY_DEPLOYED
        }

        @Test
        fun `a new configuration version can be deployed over the running one`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            val version = bumpVersion(fixture.service)

            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions()).version shouldBe version
        }

        @Test
        fun `the same version can be deployed to another environment`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val other =
                modelTestbed.environmentsRepository.create(fixture.tenant, randomName("env"), false, adminPermissions()).created()
            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deploymentService.create(fixture.service, other.id, null, adminPermissions()).version shouldBe 0
        }

        @Test
        fun `a java-spring service without a selected application cannot be deployed`(modelTestbed: ModelTestbed) {
            val (service, environment) = javaSpringService(modelTestbed)

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(service, environment, null, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.REQUIRED
        }

        @Test
        fun `a java-spring service with a selected application can be deployed`(modelTestbed: ModelTestbed) {
            val (service, environment) = javaSpringService(modelTestbed)
            val artifact = storeJar(service, "first")
            val version = writeConfiguration(service, artifact.id.uuid.toString(), "bar")

            deploymentService
                .create(service, environment, null, adminPermissions(), modelTestbed.serverTypeFixture().serverType.id)
                .version shouldBe version
        }

        @Test
        fun `a java-spring version that had no application yet cannot be deployed by pinning it`(modelTestbed: ModelTestbed) {
            val (service, environment) = javaSpringService(modelTestbed)
            val artifact = storeJar(service, "first")
            writeConfiguration(service, artifact.id.uuid.toString(), "bar")

            // version 0 is the service as created: no application selected
            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(service, environment, 0, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.REQUIRED
        }

        @Test
        fun `scheduleApplies applies the server's active deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            deploymentService.scheduleApplies(fixture.server.id)

            scheduler.hasJob("DeploymentApplyJob", deployment) shouldBe true
        }

        @Test
        fun `scheduleApplies applies nothing for a server no deployment runs on`(modelTestbed: ModelTestbed) {
            // the pair is unpinned, so the deployment runs on no machine and the server has none
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            deploymentService.scheduleApplies(fixture.server.id)

            scheduler.hasJob("DeploymentApplyJob", deployment) shouldBe false
        }

        /**
         * A postgres instance in the same resource group, which a java-spring service may link to.
         * Deployed only when [serverType] is given, so a target can exist and run nowhere.
         */
        private fun linkTarget(
            resourceGroup: ResourceGroupId,
            environment: EnvironmentId,
            serverType: ServerTypeId? = null,
        ): ServiceId {
            val service =
                servicesRepository.create(
                    resourceGroup,
                    randomName("database"),
                    PostgresqlStandaloneService.TYPE,
                    adminPermissions(),
                    mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"),
                )
            serverType?.let {
                // a postgres deployment refuses an environment with no object storage to back up to
                seedBackupRepository(secretService, environment)
                deploymentService.create(service.id, environment, null, adminPermissions(), it)
            }
            return service.id
        }

        /** The linking service's next version, carrying the artifact its type insists on and one link. */
        private fun linkTo(
            service: ServiceId,
            artifact: String,
            target: ServiceId,
        ): Int {
            serviceService.update(
                service,
                mapOf(
                    JavaSpringServiceConfig.ARTIFACT to artifact,
                    JavaSpringServiceConfig.LINKS to
                        listOf(mapOf("service" to target.uuid.toString(), "groups" to listOf("connection"))),
                ),
                adminPermissions(),
            )
            return servicesRepository.get(service, adminPermissions())!!.version
        }

        @Test
        fun `a deployment is refused when a linked service does not run in the environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val serverType = modelTestbed.serverTypeFixture()
            val service =
                servicesRepository
                    .create(fixture.resourceGroup.id, randomName("service"), JavaSpringService.TYPE, adminPermissions())
                    .id
            val artifact = storeJar(service, "first").id.uuid.toString()
            val target = linkTarget(fixture.resourceGroup.id, fixture.environment.id)
            linkTo(service, artifact, target)

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(service, fixture.environment.id, null, adminPermissions(), serverType.serverType.id)
                }

            error.errors.single().code shouldBe ErrorCodes.LINK_NOT_IN_ENVIRONMENT
            error.errors.single().message shouldContain "does not run in environment"
            // the refusal comes before the pair and its machine are made
            serviceEnvironmentsRepository.get(service, fixture.environment.id, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `a deployment is refused when a linked service runs at another provider`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val here = modelTestbed.serverTypeFixture()
            val elsewhere = modelTestbed.serverTypeFixture()
            val service =
                servicesRepository
                    .create(fixture.resourceGroup.id, randomName("service"), JavaSpringService.TYPE, adminPermissions())
                    .id
            val artifact = storeJar(service, "first").id.uuid.toString()
            val target =
                linkTarget(fixture.resourceGroup.id, fixture.environment.id, elsewhere.serverType.id)
            linkTo(service, artifact, target)

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(service, fixture.environment.id, null, adminPermissions(), here.serverType.id)
                }

            error.errors.single().code shouldBe ErrorCodes.LINK_PROVIDER_MISMATCH
            error.errors.single().message shouldContain "the same provider"
        }

        @Test
        fun `a deployment is allowed when the linked service runs in the environment at the same provider`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val serverType = modelTestbed.serverTypeFixture()
            val service =
                servicesRepository
                    .create(fixture.resourceGroup.id, randomName("service"), JavaSpringService.TYPE, adminPermissions())
                    .id
            val artifact = storeJar(service, "first").id.uuid.toString()
            val target =
                linkTarget(fixture.resourceGroup.id, fixture.environment.id, serverType.serverType.id)
            val version = linkTo(service, artifact, target)

            deploymentService
                .create(service, fixture.environment.id, null, adminPermissions(), serverType.serverType.id)
                .version shouldBe version
        }

        /**
         * The provider of a redeployment comes from the machine the pair is pinned to, because that
         * is where it lands - the request names no server type at all.
         */
        @Test
        fun `a redeployment reads the provider from the machine the pair already has`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val here = modelTestbed.serverTypeFixture()
            val elsewhere = modelTestbed.serverTypeFixture()
            val service =
                servicesRepository
                    .create(fixture.resourceGroup.id, randomName("service"), JavaSpringService.TYPE, adminPermissions())
                    .id
            val artifact = storeJar(service, "first").id.uuid.toString()
            serviceService.update(service, mapOf(JavaSpringServiceConfig.ARTIFACT to artifact), adminPermissions())
            deploymentService.create(service, fixture.environment.id, null, adminPermissions(), here.serverType.id)

            val target =
                linkTarget(fixture.resourceGroup.id, fixture.environment.id, elsewhere.serverType.id)
            linkTo(service, artifact, target)

            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(service, fixture.environment.id, null, adminPermissions())
                }

            error.errors.single().code shouldBe ErrorCodes.LINK_PROVIDER_MISMATCH
        }
    }
