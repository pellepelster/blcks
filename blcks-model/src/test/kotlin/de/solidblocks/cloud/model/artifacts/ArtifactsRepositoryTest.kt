package de.solidblocks.cloud.model.artifacts

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceArtifactsRepository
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

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ArtifactsRepositoryTest
    @Autowired
    constructor(
        private val repository: ArtifactsRepository,
        private val serviceArtifactsRepository: ServiceArtifactsRepository,
    ) {
        private fun create(
            modelTestbed: ModelTestbed,
            service: de.solidblocks.base.entities.ServiceId,
            filename: String = "app.jar",
        ) = repository.create(
            ArtifactType.JavaSpringJar,
            service,
            filename = filename,
            contentType = "application/java-archive",
            sizeBytes = 1024,
            sha256 = "a".repeat(64),
            permissions = adminPermissions(),
        )

        @Test
        fun `create records the uploaded file as the first generation`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val artifact = create(modelTestbed, fixture.service.id)

            artifact.id.uuid.version() shouldBe 7
            artifact.type shouldBe ArtifactType.JavaSpringJar
            artifact.scope shouldBe fixture.service.id
            artifact.service.id shouldBe fixture.service.id
            artifact.generation shouldBe 1
            artifact.filename shouldBe "app.jar"
            artifact.sizeBytes shouldBe 1024
        }

        @Test
        fun `create keeps what the upload was inspected as`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val inspection = ArtifactInspection(ArtifactFormat.JAR, "com.example.Application")

            val artifact =
                repository.create(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    filename = "app.jar",
                    contentType = null,
                    sizeBytes = 1024,
                    sha256 = "a".repeat(64),
                    inspection = inspection,
                    permissions = adminPermissions(),
                )

            artifact.inspection shouldBe inspection
            repository.get(artifact.id, adminPermissions())!!.inspection shouldBe inspection
        }

        /** A row stored before inspections were kept is filled once; the bytes did not change, so neither can it. */
        @Test
        fun `recordInspection fills a row stored without one and never a row that has one`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifact = create(modelTestbed, fixture.service.id)
            artifact.inspection.shouldBeNull()

            val first = ArtifactInspection(ArtifactFormat.DIST, "myapp-1.2.3/bin/myapp")
            repository.recordInspection(artifact.id, first).shouldBeTrue()
            repository.get(artifact.id, adminPermissions())!!.inspection shouldBe first

            repository.recordInspection(artifact.id, ArtifactInspection(ArtifactFormat.JAR, "other")).shouldBeFalse()
            repository.get(artifact.id, adminPermissions())!!.inspection shouldBe first
        }

        @Test
        fun `uploading again allocates the next generation instead of replacing the first`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            create(modelTestbed, fixture.service.id, "app.jar")
            val second = create(modelTestbed, fixture.service.id, "app.jar")

            second.generation shouldBe 2
            // the same filename twice is the case that must not collapse into one row
            repository.list(ArtifactType.JavaSpringJar, fixture.service.id, adminPermissions()) shouldHaveSize 2
            repository.latest(ArtifactType.JavaSpringJar, fixture.service.id, adminPermissions())!!.generation shouldBe 2
        }

        @Test
        fun `generations are counted per service`(modelTestbed: ModelTestbed) {
            val first = modelTestbed.serviceFixture()
            val second = modelTestbed.serviceFixture()

            create(modelTestbed, first.service.id)
            val other = create(modelTestbed, second.service.id)

            other.generation shouldBe 1
        }

        @Test
        fun `an artifact is only visible to a permission that covers its tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifact = create(modelTestbed, fixture.service.id)

            repository.get(artifact.id, ResourcePermissions.tenantPermissions(fixture.tenant.name)).shouldNotBeNull()
            repository
                .get(artifact.id, ResourcePermissions.tenantPermissions(modelTestbed.tenantFixture().tenant.name))
                .shouldBeNull()
            repository.get(artifact.id, ResourcePermissions(emptyList())).shouldBeNull()
        }

        @Test
        fun `delete removes an artifact no configuration version references`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifact = create(modelTestbed, fixture.service.id)

            repository.isReferenced(artifact.id).shouldBeFalse()
            repository.delete(artifact.id).shouldBeTrue()

            repository.list(ArtifactType.JavaSpringJar, fixture.service.id, adminPermissions()).shouldBeEmpty()
        }

        @Test
        fun `an artifact a configuration version references cannot be deleted`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifact = create(modelTestbed, fixture.service.id)
            serviceArtifactsRepository.link(fixture.service.id, 0, listOf(artifact.id))

            repository.isReferenced(artifact.id).shouldBeTrue()
            shouldThrow<IllegalStateException> { repository.delete(artifact.id) }
        }

        @Test
        fun `referencedArtifacts answers for a whole service in one call`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val referenced = create(modelTestbed, fixture.service.id)
            val unreferenced = create(modelTestbed, fixture.service.id)
            serviceArtifactsRepository.link(fixture.service.id, 0, listOf(referenced.id))

            repository.referencedArtifacts(fixture.service.id) shouldBe setOf(referenced.id)
            repository.referencedArtifacts(modelTestbed.serviceFixture().service.id).shouldBeEmpty()
            repository.isReferenced(unreferenced.id).shouldBeFalse()
        }
    }
