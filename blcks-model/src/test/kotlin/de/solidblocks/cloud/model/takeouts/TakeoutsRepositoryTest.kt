package de.solidblocks.cloud.model.takeouts

import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.deployments.DeploymentDeletionResult
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DuplicateKeyException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class TakeoutsRepositoryTest
    @Autowired
    constructor(
        private val repository: TakeoutsRepository,
        private val deploymentsRepository: DeploymentsRepository,
        private val entityStatusRepository: EntityStatusRepository,
        private val purgeRepository: TenantPurgeRepository,
    ) {
        private fun deployment(modelTestbed: ModelTestbed) =
            modelTestbed.serviceFixture().let { fixture ->
                fixture to
                    deploymentsRepository.create(
                        fixture.service.id,
                        fixture.environment.id,
                        adminPermissions(),
                        version = 0,
                    )
            }

        @Test
        fun `create records a takeout waiting to run`(modelTestbed: ModelTestbed) {
            val (fixture, deployment) = deployment(modelTestbed)

            val takeout = repository.create(deployment.id, adminPermissions())

            takeout.id.uuid.version() shouldBe 7
            takeout.status.status shouldBe TakeoutStatus.created
            takeout.deployment.id shouldBe deployment.id
            takeout.service.id shouldBe fixture.service.id
            takeout.tenant.resourceId shouldBe fixture.tenant.resourceId
            // nothing has been written yet
            takeout.sha256.shouldBeNull()
            takeout.isPending.shouldBeTrue()
        }

        @Test
        fun `a takeout is only visible to a permission that covers its tenant`(modelTestbed: ModelTestbed) {
            val (fixture, deployment) = deployment(modelTestbed)
            val takeout = repository.create(deployment.id, adminPermissions())

            repository.get(takeout.id, ResourcePermissions.tenantPermissions(fixture.tenant.name)).shouldNotBeNull()
            repository.get(takeout.id, ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name)).shouldBeNull()
            // deny by default, the same rule every other repository follows
            repository.get(takeout.id, ResourcePermissions(emptyList())).shouldBeNull()
        }

        @Test
        fun `a service sees its takeouts across all of its deployments`(modelTestbed: ModelTestbed) {
            val (fixture, first) = deployment(modelTestbed)
            val older = repository.create(first.id, adminPermissions())
            val second =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            val newer = repository.create(second.id, adminPermissions())

            // a redeploy must not hide what the previous deployment exported
            repository.list(fixture.service.id, adminPermissions()).map { it.id }.toSet() shouldBe setOf(older.id, newer.id)

            // another service's takeouts stay out of it, and so does another tenant's view
            val (other, otherDeployment) = deployment(modelTestbed)
            repository.create(otherDeployment.id, adminPermissions())
            repository.list(fixture.service.id, adminPermissions()) shouldHaveSize 2
            repository.list(other.service.id, adminPermissions()) shouldHaveSize 1
            repository
                .list(fixture.service.id, ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name))
                .shouldBeEmpty()
        }

        /** Only the active deployment holds data; one being undeployed is about to lose it (ADR 0001). */
        @Test
        fun `create refuses a deployment that is not active or being undeployed`(modelTestbed: ModelTestbed) {
            val (fixture, first) = deployment(modelTestbed)
            val second =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            // superseded
            shouldThrow<IllegalStateException> { repository.create(first.id, adminPermissions()) }

            deploymentsRepository.requestDeletion(second.id, adminPermissions()) shouldBe DeploymentDeletionResult.Requested
            shouldThrow<IllegalStateException> { repository.create(second.id, adminPermissions()) }

            modelTestbed.dsl
                .update(DEPLOYMENTS)
                .set(DEPLOYMENTS.DELETED, modelNow())
                .where(DEPLOYMENTS.ID.eq(second.id.uuid))
                .execute()
            shouldThrow<IllegalStateException> { repository.create(second.id, adminPermissions()) }

            repository.list(fixture.service.id, adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `a deployment can only have one unfinished takeout`(modelTestbed: ModelTestbed) {
            val (_, deployment) = deployment(modelTestbed)
            val first = repository.create(deployment.id, adminPermissions())

            // the partial unique index is what enforces the dedupe, so a racing second
            // request cannot slip past a read of the first
            shouldThrow<DuplicateKeyException> { repository.create(deployment.id, adminPermissions()) }

            repository.markRunning(first.id).shouldBeTrue()
            repository.markFinished(first.id, 10, "abc").shouldBeTrue()

            // once it is done the slot is free again
            repository.create(deployment.id, adminPermissions()).status.status shouldBe TakeoutStatus.created
        }

        @Test
        fun `pending sees the unfinished takeout only`(modelTestbed: ModelTestbed) {
            val (_, deployment) = deployment(modelTestbed)
            val takeout = repository.create(deployment.id, adminPermissions())

            repository.pending(deployment.id, adminPermissions())?.id shouldBe takeout.id
            repository.markRunning(takeout.id)
            repository.pending(deployment.id, adminPermissions())?.id shouldBe takeout.id

            repository.markFailed(takeout.id, "nope")
            repository.pending(deployment.id, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `a transition only applies from the status it expects`(modelTestbed: ModelTestbed) {
            val (_, deployment) = deployment(modelTestbed)
            val takeout = repository.create(deployment.id, adminPermissions())

            // still `created`, so there is nothing to finish yet
            repository.markFinished(takeout.id, 1, "abc").shouldBeFalse()

            repository.markRunning(takeout.id).shouldBeTrue()
            // and only one runner can claim it
            repository.markRunning(takeout.id).shouldBeFalse()

            repository.markFinished(takeout.id, 42, "abc").shouldBeTrue()
            val finished = repository.get(takeout.id, adminPermissions()).shouldNotBeNull()
            finished.status.status shouldBe TakeoutStatus.finished
            finished.sizeBytes shouldBe 42
            finished.sha256 shouldBe "abc"
            finished.started.shouldNotBeNull()
            finished.finished.shouldNotBeNull()
        }

        @Test
        fun `expiring keeps the record and drops what described the file`(modelTestbed: ModelTestbed) {
            val (_, deployment) = deployment(modelTestbed)
            val takeout = repository.create(deployment.id, adminPermissions())
            repository.markRunning(takeout.id)
            repository.markFinished(takeout.id, 42, "abc")

            repository.markExpired(takeout.id).shouldBeTrue()

            val expired = repository.get(takeout.id, adminPermissions()).shouldNotBeNull()
            expired.status.status shouldBe TakeoutStatus.expired
            expired.sizeBytes.shouldBeNull()
            expired.sha256.shouldBeNull()
        }

        @Test
        fun `the sweeps find only what is old enough`(modelTestbed: ModelTestbed) {
            val (_, deployment) = deployment(modelTestbed)
            val takeout = repository.create(deployment.id, adminPermissions())
            repository.markRunning(takeout.id)

            repository.listStaleRunning(modelNow().minusMinutes(1), adminPermissions()).shouldBeEmpty()
            repository.listStaleRunning(modelNow().plusMinutes(1), adminPermissions()) shouldHaveSize 1

            repository.markFinished(takeout.id, 1, "abc")
            repository.listExpirable(modelNow().minusDays(1), adminPermissions()).shouldBeEmpty()
            repository.listExpirable(modelNow().plusDays(1), adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `purging a tenant removes its takeouts`(modelTestbed: ModelTestbed) {
            val (fixture, deployment) = deployment(modelTestbed)
            val takeout = repository.create(deployment.id, adminPermissions())

            // takeouts reference deployments, so a purge that missed them would fail here
            purgeRepository.purge(fixture.tenant.id)

            repository.list(adminPermissions()).shouldBeEmpty()
            // the status rows go with the takeout: nothing keys them to a tenant afterwards
            entityStatusRepository.latest(takeout.id.uuid).shouldBeNull()
        }

        @Test
        fun `the boot wipe of the status table leaves a takeout's status in place`(modelTestbed: ModelTestbed) {
            val (fixture, deployment) = deployment(modelTestbed)
            val takeout = repository.create(deployment.id, adminPermissions())
            entityStatusRepository.updateStatus(fixture.service.id, ServiceStatus.ok)

            // A takeout's status is the outcome of one export, which no job re-records; the
            // service's is an observation its next diff writes again.
            entityStatusRepository.cleanupEphemeralData()

            repository.get(takeout.id, adminPermissions())!!.status.status shouldBe TakeoutStatus.created
            entityStatusRepository.latest(fixture.service.id.uuid).shouldBeNull()
        }
    }
