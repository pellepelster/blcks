package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServiceLinksRepositoryTest
    @Autowired
    constructor(
        private val repository: ServiceLinksRepository,
    ) {
        /** A second service of the source's own tenant, which is what a link may name. */
        private fun target(
            modelTestbed: ModelTestbed,
            source: ModelTestbed.ServiceFixture,
            name: String,
        ) = modelTestbed.servicesRepository.create(source.resourceGroup.id, name, "docker", adminPermissions())

        @Test
        fun `link records the services a version links to`(modelTestbed: ModelTestbed) {
            val source = modelTestbed.serviceFixture()
            val first = target(modelTestbed, source, "target-1")
            val second = target(modelTestbed, source, "target-2")

            repository.link(source.service.id, source.tenant.id, 0, listOf(first.id, second.id))

            repository.targets(source.service.id, 0) shouldContainExactlyInAnyOrder listOf(first.id, second.id)
            repository.isReferenced(first.id).shouldBeTrue()
        }

        @Test
        fun `versions keep their own links`(modelTestbed: ModelTestbed) {
            val source = modelTestbed.serviceFixture()
            val first = target(modelTestbed, source, "target-1")
            val second = target(modelTestbed, source, "target-2")
            // links reference configuration versions by composite key, so version 1 has to exist
            modelTestbed.servicesRepository.update(source.service.id, mapOf("round" to 1), adminPermissions())

            repository.link(source.service.id, source.tenant.id, 0, listOf(first.id))
            repository.link(source.service.id, source.tenant.id, 1, listOf(second.id))

            repository.targets(source.service.id, 0) shouldBe listOf(first.id)
            repository.targets(source.service.id, 1) shouldBe listOf(second.id)
        }

        @Test
        fun `a version linking nothing links nothing`(modelTestbed: ModelTestbed) {
            val source = modelTestbed.serviceFixture()

            repository.link(source.service.id, source.tenant.id, 0, emptyList())

            repository.targets(source.service.id, 0).shouldBeEmpty()
            repository.isReferenced(source.service.id).shouldBeFalse()
        }

        @Test
        fun `linking the same service twice at one version keeps a single row`(modelTestbed: ModelTestbed) {
            val source = modelTestbed.serviceFixture()
            val target = target(modelTestbed, source, "target")

            repository.link(source.service.id, source.tenant.id, 0, listOf(target.id, target.id))
            repository.link(source.service.id, source.tenant.id, 0, listOf(target.id))

            repository.targets(source.service.id, 0) shouldBe listOf(target.id)
        }

        /** The foreign key cannot see `deleted`, so this is the check that keeps a link off a deleted service. */
        @Test
        fun `a link to a deleted service is refused`(modelTestbed: ModelTestbed) {
            val source = modelTestbed.serviceFixture()
            val target = target(modelTestbed, source, "target")
            modelTestbed.servicesRepository.markDeleted(target.id, adminPermissions()) shouldBe ServiceDeleteResult.Deleted

            shouldThrow<IllegalStateException> {
                repository.link(source.service.id, source.tenant.id, 0, listOf(target.id))
            }

            repository.targets(source.service.id, 0).shouldBeEmpty()
        }

        /** The (target, tenant) key is what keeps a link inside one tenant, not a check in code. */
        @Test
        fun `a link to another tenant's service is refused`(modelTestbed: ModelTestbed) {
            val source = modelTestbed.serviceFixture()
            val other = modelTestbed.serviceFixture()

            shouldThrow<DataIntegrityViolationException> {
                repository.link(source.service.id, source.tenant.id, 0, listOf(other.service.id))
            }
        }
    }
