package de.solidblocks.cloud.backend.artifact

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.distributionZipBytes
import de.solidblocks.cloud.backend.service.executableJarBytes
import de.solidblocks.cloud.backend.service.zipBytes
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringController
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.services.javaspring.model.UpdateJavaSpringRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockMultipartFile
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@SpringBootTest(classes = [BackendServiceTestConfiguration::class])
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class ArtifactsControllerTest
    @Autowired
    constructor(
        private val controller: ArtifactsController,
        private val javaSpringController: JavaSpringController,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun principal(tenant: TenantEntity) =
            SolidblocksJwtPrincipal(
                subject = UUID.randomUUID().toString(),
                email = "actor@blcks.local",
                groups = listOf("/${tenant.name.name}"),
                tenant = tenant.id,
                tenantName = tenant.name,
            )

        private fun jar(content: String = "jar bytes") =
            MockMultipartFile("file", "app.jar", "application/java-archive", content.toByteArray())

        /** Real jar bytes: what a service is set to run has to have an entry point. */
        private fun executableJar(marker: String = "bytecode") =
            MockMultipartFile("file", "app.jar", "application/java-archive", executableJarBytes(marker))

        private fun distribution() = MockMultipartFile("file", "app.zip", "application/zip", distributionZipBytes())

        private fun service(tenant: TenantEntity) =
            javaSpringController.create(principal(tenant), CreateJavaSpringRequest(randomName("checkout")))

        @Test
        fun `upload stores the jar as a generation of the service`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val artifact =
                controller.upload(
                    principal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(),
                )

            artifact.generation shouldBe 1
            artifact.filename shouldBe "app.jar"
            artifact.service shouldBe service.id
            artifact.sizeBytes shouldBe "jar bytes".length.toLong()
            artifact.referenced shouldBe false
        }

        @Test
        fun `uploading again lists both generations, newest first`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName

            controller.upload(principal(tenant), id, name, jar("first"))
            controller.upload(principal(tenant), id, name, jar("second"))

            val listed = controller.list(principal(tenant), id, name)
            listed shouldHaveSize 2
            listed.map { it.generation } shouldBe listOf(2, 1)
        }

        @Test
        fun `an artifact the service type does not declare is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.upload(principal(tenant), UUID.fromString(service.id), "container-image", jar())
                }

            error.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `an empty upload is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.upload(
                        principal(tenant),
                        UUID.fromString(service.id),
                        ArtifactType.JavaSpringJar.artifactName,
                        MockMultipartFile("file", "app.jar", "application/java-archive", ByteArray(0)),
                    )
                }

            error.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `another tenant cannot see or download the artifact`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    principal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(),
                )

            val other = provisionTenant()
            val error =
                shouldThrow<ResponseStatusException> {
                    controller.download(principal(other), UUID.fromString(artifact.id), null)
                }

            error.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `download streams back what was uploaded`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    principal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("the actual bytes"),
                )

            val response = controller.download(principal(tenant), UUID.fromString(artifact.id), null)

            response.statusCode shouldBe HttpStatus.OK
            response.body!!.inputStream.use { String(it.readBytes()) } shouldBe "the actual bytes"
        }

        @Test
        fun `a ranged download resumes mid file with the requested slice`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    principal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("0123456789"),
                )

            val response = controller.download(principal(tenant), UUID.fromString(artifact.id), "bytes=4-")

            response.statusCode shouldBe HttpStatus.PARTIAL_CONTENT
            response.headers.getFirst(HttpHeaders.CONTENT_RANGE) shouldBe "bytes 4-9/10"
            response.body!!.inputStream.use { String(it.readBytes()) } shouldBe "456789"
        }

        @Test
        fun `a range past the end is unsatisfiable rather than empty`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    principal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("0123456789"),
                )

            val response = controller.download(principal(tenant), UUID.fromString(artifact.id), "bytes=100-")

            response.statusCode shouldBe HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE
            response.headers.getFirst(HttpHeaders.CONTENT_RANGE) shouldBe "bytes */10"
        }

        @Test
        fun `a malformed range falls back to the whole file`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    principal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("0123456789"),
                )

            val response = controller.download(principal(tenant), UUID.fromString(artifact.id), "bytes=nonsense")

            response.statusCode shouldBe HttpStatus.OK
            response.body!!.inputStream.use { String(it.readBytes()) } shouldBe "0123456789"
        }

        @Test
        fun `delete removes an unselected generation`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName
            val artifact = controller.upload(principal(tenant), id, name, jar())

            controller.delete(principal(tenant), UUID.fromString(artifact.id))

            controller.list(principal(tenant), id, name).shouldBeEmpty()
        }

        /** The whole point of generations: selecting one and uploading a newer one both work. */
        @Test
        fun `the service runs the generation its update selected`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName

            val first = controller.upload(principal(tenant), id, name, executableJar("first"))
            javaSpringController.update(principal(tenant), id, UpdateJavaSpringRequest(first.id))

            // a newer upload does not change what the service is set to run
            controller.upload(principal(tenant), id, name, executableJar("second"))
            javaSpringController.get(principal(tenant), id).artifact shouldBe first.id
        }

        @Test
        fun `selecting a generation that is not an archive is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = controller.upload(principal(tenant), id, ArtifactType.JavaSpringJar.artifactName, jar())

            val error =
                shouldThrow<ValidationErrorsException> {
                    javaSpringController.update(principal(tenant), id, UpdateJavaSpringRequest(artifact.id))
                }

            error.errors.map { it.code } shouldBe listOf("INVALID_ARTIFACT")
        }

        @Test
        fun `selecting a jar without a main class is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val library =
                MockMultipartFile(
                    "file",
                    "app.jar",
                    "application/java-archive",
                    zipBytes("com/example/Library.class" to "bytecode"),
                )

            val artifact = controller.upload(principal(tenant), id, ArtifactType.JavaSpringJar.artifactName, library)

            val error =
                shouldThrow<ValidationErrorsException> {
                    javaSpringController.update(principal(tenant), id, UpdateJavaSpringRequest(artifact.id))
                }

            error.errors.map { it.code } shouldBe listOf("UNRUNNABLE_ARTIFACT")
        }

        @Test
        fun `a gradle distribution archive can be selected just like a jar`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact =
                controller.upload(principal(tenant), id, ArtifactType.JavaSpringJar.artifactName, distribution())
            javaSpringController.update(principal(tenant), id, UpdateJavaSpringRequest(artifact.id))

            javaSpringController.get(principal(tenant), id).artifact shouldBe artifact.id
        }

        @Test
        fun `selecting a jar that belongs to another service is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val other = service(tenant)

            val artifact =
                controller.upload(
                    principal(tenant),
                    UUID.fromString(other.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(),
                )

            shouldThrow<Exception> {
                javaSpringController.update(
                    principal(tenant),
                    UUID.fromString(service.id),
                    UpdateJavaSpringRequest(artifact.id),
                )
            }
        }

        @Test
        fun `an unknown service id is not found`() {
            val tenant = provisionTenant()

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.upload(
                        principal(tenant),
                        UUID.randomUUID(),
                        ArtifactType.JavaSpringJar.artifactName,
                        jar(),
                    )
                }

            error.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
