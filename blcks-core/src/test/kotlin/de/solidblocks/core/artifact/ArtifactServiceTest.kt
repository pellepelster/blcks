package de.solidblocks.core.artifact

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.artifacts.ArtifactFormat
import de.solidblocks.cloud.model.artifacts.ArtifactInspection
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.artifacts.ArtifactsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.storage.FilesystemBinaryStorage
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ArtifactServiceTest
    @Autowired
    constructor(
        private val repository: ArtifactsRepository,
    ) {
        @TempDir
        lateinit var root: Path

        private fun service() = ArtifactService(repository, FilesystemBinaryStorage(root))

        private fun store(
            artifacts: ArtifactService,
            scope: ServiceId,
            content: String,
            filename: String = "app.jar",
        ) = artifacts.store(
            ArtifactType.JavaSpringJar,
            scope,
            filename,
            contentType = "application/java-archive",
            permissions = adminPermissions(),
            open = { content.byteInputStream() },
        )

        @Test
        fun `store writes the blob below the owning tenant and records what it wrote`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()

            val artifact = store(artifacts, fixture.service.id, "hello")

            artifact.sizeBytes shouldBe 5L
            artifact.sha256 shouldBe "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"

            val blob =
                root.resolve(
                    "tenants/${fixture.tenant.resourceId.id}/services/${fixture.service.resourceId.id}" +
                        "/artifacts/application-jar/1/app.jar",
                )
            blob.isRegularFile() shouldBe true
            blob.readText() shouldBe "hello"
        }

        @Test
        fun `store hands the content to the inspector once and keeps what it found`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()
            val inspection = ArtifactInspection(ArtifactFormat.JAR, "com.example.Application")
            val seen = mutableListOf<String>()

            val artifact =
                artifacts.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    contentType = null,
                    permissions = adminPermissions(),
                    inspect = {
                        seen += String(it.readBytes())
                        inspection
                    },
                    open = { "hello".byteInputStream() },
                )

            seen shouldBe listOf("hello")
            artifact.inspection shouldBe inspection
            repository.get(artifact.id, adminPermissions())!!.inspection shouldBe inspection
            // the inspector read its own copy: the size and digest still cover the whole content
            artifact.sizeBytes shouldBe 5L
        }

        /** The inspector runs first, so a refusal costs nothing: no generation, no bytes. */
        @Test
        fun `an inspector that refuses the content leaves no row and no blob`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()

            shouldThrow<IllegalArgumentException> {
                artifacts.store(
                    ArtifactType.JavaSpringJar,
                    fixture.service.id,
                    "app.jar",
                    contentType = null,
                    permissions = adminPermissions(),
                    inspect = { throw IllegalArgumentException("is not a jar") },
                    open = { "hello".byteInputStream() },
                )
            }

            repository.list(ArtifactType.JavaSpringJar, fixture.service.id, adminPermissions()).shouldBeEmpty()
            root
                .resolve(
                    "tenants/${fixture.tenant.resourceId.id}/services/${fixture.service.resourceId.id}" +
                        "/artifacts/application-jar/1/app.jar",
                ).isRegularFile() shouldBe false
        }

        /**
         * The case a single stored path would get wrong: the same filename uploaded twice has
         * to leave both versions readable, because a deployment may have pinned the first.
         */
        @Test
        fun `uploading the same filename again stores a second generation beside the first`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()

            val first = store(artifacts, fixture.service.id, "version one")
            val second = store(artifacts, fixture.service.id, "version two")

            first.generation shouldBe 1
            second.generation shouldBe 2
            artifacts.open(first)!!.use { String(it.readBytes()) } shouldBe "version one"
            artifacts.open(second)!!.use { String(it.readBytes()) } shouldBe "version two"
            artifacts.list(ArtifactType.JavaSpringJar, fixture.service.id, adminPermissions()) shouldHaveSize 2
        }

        @Test
        fun `latest hands out the newest generation`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()

            store(artifacts, fixture.service.id, "old")
            store(artifacts, fixture.service.id, "new")

            artifacts.latest(ArtifactType.JavaSpringJar, fixture.service.id, adminPermissions())!!.generation shouldBe 2
        }

        @Test
        fun `a filename carrying a path is reduced to its last segment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()

            val artifact = store(artifacts, fixture.service.id, "hello", "../../etc/passwd")

            artifact.filename shouldBe "passwd"
            root
                .resolve(
                    "tenants/${fixture.tenant.resourceId.id}/services/${fixture.service.resourceId.id}" +
                        "/artifacts/application-jar/1/passwd",
                ).isRegularFile() shouldBe true
        }

        @Test
        fun `a filename that is not a usable path segment is refused`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()

            shouldThrow<IllegalArgumentException> { store(artifacts, fixture.service.id, "hello", "..") }
            shouldThrow<IllegalArgumentException> { store(artifacts, fixture.service.id, "hello", "") }
        }

        @Test
        fun `delete removes the row and the blob`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val artifacts = service()
            val artifact = store(artifacts, fixture.service.id, "hello")

            artifacts.delete(artifact) shouldBe true

            artifacts.open(artifact).shouldBeNull()
            repository.get(artifact.id, adminPermissions()).shouldBeNull()
            root
                .resolve(
                    "tenants/${fixture.tenant.resourceId.id}/services/${fixture.service.resourceId.id}" +
                        "/artifacts/application-jar/1/app.jar",
                ).isRegularFile()
                .shouldBeFalse()
        }
    }
