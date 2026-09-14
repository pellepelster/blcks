package de.solidblocks.cloud.backend.artifact

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.distributionZipBytes
import de.solidblocks.cloud.controller.service.executableJarBytes
import de.solidblocks.cloud.controller.service.zipBytes
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringController
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.services.javaspring.model.UpdateJavaSpringRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockMultipartFile
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@BackendServiceTest
@DisableJobs
class ArtifactsControllerTest
    @Autowired
    constructor(
        private val controller: ArtifactsController,
        private val javaSpringController: JavaSpringController,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val activityLogService: ActivityLogService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun jar(content: String = "jar bytes") =
            MockMultipartFile("file", "app.jar", "application/java-archive", content.toByteArray())

        /** Real jar bytes: what a service is set to run has to have an entry point. */
        private fun executableJar(marker: String = "bytecode") =
            MockMultipartFile("file", "app.jar", "application/java-archive", executableJarBytes(marker))

        private fun distribution() = MockMultipartFile("file", "app.zip", "application/zip", distributionZipBytes())

        private fun service(tenant: TenantEntity) =
            javaSpringController.create(tenantPrincipal(tenant), CreateJavaSpringRequest(randomName("checkout")))

        @Test
        fun `upload stores the jar as a generation of the service`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val artifact =
                controller.upload(
                    tenantPrincipal(tenant),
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

            controller.upload(tenantPrincipal(tenant), id, name, jar("first"))
            controller.upload(tenantPrincipal(tenant), id, name, jar("second"))

            val listed = controller.list(tenantPrincipal(tenant), id, name)
            listed.items shouldHaveSize 2
            listed.total shouldBe 2
            listed.items.map { it.generation } shouldBe listOf(2, 1)
        }

        @Test
        fun `an artifact the service type does not declare is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.upload(tenantPrincipal(tenant), UUID.fromString(service.id), "container-image", jar())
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
                        tenantPrincipal(tenant),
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
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(),
                )

            val other = provisionTenant()
            val error =
                shouldThrow<ResponseStatusException> {
                    controller.download(tenantPrincipal(other), UUID.fromString(artifact.id), null)
                }

            error.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `download streams back what was uploaded`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("the actual bytes"),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), null)

            response.statusCode shouldBe HttpStatus.OK
            response.body!!.inputStream.use { String(it.readBytes()) } shouldBe "the actual bytes"
        }

        @Test
        fun `a ranged download resumes mid file with the requested slice`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("0123456789"),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), "bytes=4-")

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
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("0123456789"),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), "bytes=100-")

            response.statusCode shouldBe HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE
            response.headers.getFirst(HttpHeaders.CONTENT_RANGE) shouldBe "bytes */10"
        }

        @Test
        fun `a malformed range falls back to the whole file`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.upload(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar("0123456789"),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), "bytes=nonsense")

            response.statusCode shouldBe HttpStatus.OK
            response.body!!.inputStream.use { String(it.readBytes()) } shouldBe "0123456789"
        }

        @Test
        fun `delete removes an unselected generation`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName
            val artifact = controller.upload(tenantPrincipal(tenant), id, name, jar())

            controller.delete(tenantPrincipal(tenant), UUID.fromString(artifact.id))

            controller.list(tenantPrincipal(tenant), id, name).items.shouldBeEmpty()
        }

        @Test
        fun `an upload and a delete are both logged under the service`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName
            val artifact = controller.upload(tenantPrincipal(tenant), id, name, jar())

            artifactLines(id) shouldBe
                listOf("artifact '$name' uploaded for service '${service.name}' (generation 1, ${artifact.sizeBytes} bytes)")

            controller.delete(tenantPrincipal(tenant), UUID.fromString(artifact.id))

            // the row is gone, but the entry stays: it hangs off the service, not the artifact
            artifactLines(id) shouldContain "artifact '$name' deleted from service '${service.name}' (generation 1)"
        }

        private fun artifactLines(service: UUID) =
            activityLogService
                .logs(adminPermissions(), ServiceId(service))
                .items
                .map { it.line }
                .filter { it.startsWith("artifact") }

        /** The whole point of generations: selecting one and uploading a newer one both work. */
        @Test
        fun `the service runs the generation its update selected`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName

            val first = controller.upload(tenantPrincipal(tenant), id, name, executableJar("first"))
            javaSpringController.update(
                tenantPrincipal(tenant),
                id,
                UpdateJavaSpringRequest(first.id, ports = null, structuredLogging = null, metrics = null, environment = null, links = null),
            )

            // a newer upload does not change what the service is set to run
            controller.upload(tenantPrincipal(tenant), id, name, executableJar("second"))
            javaSpringController.get(tenantPrincipal(tenant), id).artifact shouldBe first.id
        }

        @Test
        fun `an update without an artifact keeps the selected generation`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = controller.upload(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, executableJar())
            javaSpringController.update(
                tenantPrincipal(tenant),
                id,
                UpdateJavaSpringRequest(
                    artifact.id,
                    ports = null,
                    structuredLogging = null,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )

            javaSpringController.update(
                tenantPrincipal(tenant),
                id,
                UpdateJavaSpringRequest(
                    artifact = null,
                    ports = null,
                    structuredLogging = null,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )

            javaSpringController.get(tenantPrincipal(tenant), id).artifact shouldBe artifact.id
        }

        @Test
        fun `an empty artifact clears the selection`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = controller.upload(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, executableJar())
            javaSpringController.update(
                tenantPrincipal(tenant),
                id,
                UpdateJavaSpringRequest(
                    artifact.id,
                    ports = null,
                    structuredLogging = null,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )

            javaSpringController.update(
                tenantPrincipal(tenant),
                id,
                UpdateJavaSpringRequest(
                    artifact = "",
                    ports = null,
                    structuredLogging = null,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )

            javaSpringController.get(tenantPrincipal(tenant), id).artifact shouldBe null
        }

        @Test
        fun `selecting a generation that is not an archive is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = controller.upload(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, jar())

            val error =
                shouldThrow<ValidationErrorsException> {
                    javaSpringController.update(
                        tenantPrincipal(tenant),
                        id,
                        UpdateJavaSpringRequest(
                            artifact.id,
                            ports = null,
                            structuredLogging = null,
                            metrics = null,
                            environment = null,
                            links = null,
                        ),
                    )
                }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.INVALID_ARTIFACT)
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

            val artifact = controller.upload(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, library)

            val error =
                shouldThrow<ValidationErrorsException> {
                    javaSpringController.update(
                        tenantPrincipal(tenant),
                        id,
                        UpdateJavaSpringRequest(
                            artifact.id,
                            ports = null,
                            structuredLogging = null,
                            metrics = null,
                            environment = null,
                            links = null,
                        ),
                    )
                }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.UNRUNNABLE_ARTIFACT)
        }

        @Test
        fun `a gradle distribution archive can be selected just like a jar`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact =
                controller.upload(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, distribution())
            javaSpringController.update(
                tenantPrincipal(tenant),
                id,
                UpdateJavaSpringRequest(
                    artifact.id,
                    ports = null,
                    structuredLogging = null,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )

            javaSpringController.get(tenantPrincipal(tenant), id).artifact shouldBe artifact.id
        }

        @Test
        fun `selecting a jar that belongs to another service is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val other = service(tenant)

            val artifact =
                controller.upload(
                    tenantPrincipal(tenant),
                    UUID.fromString(other.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(),
                )

            shouldThrow<Exception> {
                javaSpringController.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    UpdateJavaSpringRequest(
                        artifact.id,
                        ports = null,
                        structuredLogging = null,
                        metrics = null,
                        environment = null,
                        links = null,
                    ),
                )
            }
        }

        @Test
        fun `an unknown service id is not found`() {
            val tenant = provisionTenant()

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.upload(
                        tenantPrincipal(tenant),
                        UUID.randomUUID(),
                        ArtifactType.JavaSpringJar.artifactName,
                        jar(),
                    )
                }

            error.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
