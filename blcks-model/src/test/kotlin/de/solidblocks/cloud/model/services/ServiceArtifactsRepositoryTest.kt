package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.artifacts.ArtifactsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServiceArtifactsRepositoryTest
    @Autowired
    constructor(
        private val repository: ServiceArtifactsRepository,
        private val artifactsRepository: ArtifactsRepository,
    ) {
        private fun artifact(service: ServiceId) =
            artifactsRepository.create(
                ArtifactType.JavaSpringJar,
                service,
                filename = "app.jar",
                contentType = "application/java-archive",
                sizeBytes = 1024,
                sha256 = "a".repeat(64),
                permissions = adminPermissions(),
            )

        @Test
        fun `link records the artifacts a version references`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            val first = artifact(service)
            val second = artifact(service)

            repository.link(service, 0, listOf(first.id, second.id))

            repository.artifacts(service, 0) shouldContainExactlyInAnyOrder listOf(first.id, second.id)
        }

        @Test
        fun `versions keep their own links`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            val first = artifact(service)
            val second = artifact(service)
            // links reference configuration versions by composite key, so version 1 has to exist
            modelTestbed.servicesRepository.update(service, mapOf("round" to 1), adminPermissions())

            repository.link(service, 0, listOf(first.id))
            repository.link(service, 1, listOf(second.id))

            repository.artifacts(service, 0) shouldBe listOf(first.id)
            repository.artifacts(service, 1) shouldBe listOf(second.id)
        }

        @Test
        fun `a version referencing nothing links nothing`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id

            repository.link(service, 0, emptyList())

            repository.artifacts(service, 0).shouldBeEmpty()
        }

        /** The composite key is the uniqueness rule; linking the same pair twice is not an error. */
        @Test
        fun `linking the same artifact twice at one version keeps a single row`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            val stored = artifact(service)

            repository.link(service, 0, listOf(stored.id, stored.id))
            repository.link(service, 0, listOf(stored.id))

            repository.artifacts(service, 0) shouldBe listOf(stored.id)
        }
    }
