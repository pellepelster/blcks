package de.solidblocks.cloud.backend.artifact

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.distributionZipBytes
import de.solidblocks.cloud.controller.service.executableJarBytes
import de.solidblocks.cloud.controller.service.zipBytes
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringController
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService.Companion.MAX_JAR_SIZE_BYTES
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.services.javaspring.model.UpdateJavaSpringRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.RateLimitedException
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.artifacts.ArtifactFormat
import de.solidblocks.cloud.model.artifacts.ArtifactInspection
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.core.artifact.ArtifactService
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockMultipartFile
import org.springframework.web.server.ResponseStatusException
import java.io.ByteArrayInputStream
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
        private val artifactService: ArtifactService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        /** Real jar bytes: an upload is read on the way in, and one the service cannot run is refused. */
        private fun jar(marker: String = "bytecode") = jar(executableJarBytes(marker))

        private fun jar(bytes: ByteArray) = MockMultipartFile("file", "app.jar", "application/java-archive", bytes)

        /**
         * A generation stored before uploads were inspected: the row says nothing about the bytes,
         * so a reader has to look at them once.
         */
        private fun storeUninspected(
            service: UUID,
            bytes: ByteArray,
        ) = artifactService.store(
            ArtifactType.JavaSpringJar,
            ServiceId(service),
            "app.jar",
            "application/java-archive",
            adminPermissions(),
        ) { ByteArrayInputStream(bytes) }

        private fun inspectionOf(artifact: String) =
            artifactService.get(ArtifactId(UUID.fromString(artifact)), adminPermissions())!!.inspection

        private fun select(
            tenant: TenantEntity,
            service: UUID,
            artifact: String?,
        ) = javaSpringController.update(
            tenantPrincipal(tenant),
            service,
            UpdateJavaSpringRequest(artifact, ports = null, structuredLogging = null, metrics = null, environment = null, links = null),
        )

        private fun distribution() = MockMultipartFile("file", "app.zip", "application/zip", distributionZipBytes())

        private fun service(tenant: TenantEntity) =
            javaSpringController.create(tenantPrincipal(tenant), CreateJavaSpringRequest(randomName("checkout")))

        @Test
        fun `upload stores the jar as a generation of the service`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val bytes = executableJarBytes()

            val artifact =
                controller.create(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(bytes),
                )

            artifact.generation shouldBe 1
            artifact.filename shouldBe "app.jar"
            artifact.service shouldBe service.id
            artifact.sizeBytes shouldBe bytes.size.toLong()
            artifact.referenced shouldBe false
            // read once, on the way in, so nothing has to open the blob for it later
            inspectionOf(artifact.id) shouldBe ArtifactInspection(ArtifactFormat.JAR, "com.example.Application")
        }

        @Test
        fun `uploading again lists both generations, newest first`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName

            controller.create(tenantPrincipal(tenant), id, name, jar("first"))
            controller.create(tenantPrincipal(tenant), id, name, jar("second"))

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
                    controller.create(tenantPrincipal(tenant), UUID.fromString(service.id), "container-image", jar())
                }

            error.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `an empty upload is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.create(
                        tenantPrincipal(tenant),
                        UUID.fromString(service.id),
                        ArtifactType.JavaSpringJar.artifactName,
                        MockMultipartFile("file", "app.jar", "application/java-archive", ByteArray(0)),
                    )
                }

            error.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `an upload declared larger than the artifact allows is refused from its headers`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.checkUploadRequest(
                        tenantPrincipal(tenant),
                        UUID.fromString(service.id),
                        ArtifactType.JavaSpringJar.artifactName,
                        MAX_JAR_SIZE_BYTES + ArtifactsController.MULTIPART_OVERHEAD_BYTES + 1,
                    )
                }

            error.statusCode shouldBe HttpStatus.PAYLOAD_TOO_LARGE
        }

        @Test
        fun `an upload up to the limit and its multipart framing passes the header check`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            shouldNotThrowAny {
                controller.checkUploadRequest(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    MAX_JAR_SIZE_BYTES + ArtifactsController.MULTIPART_OVERHEAD_BYTES,
                )
            }
        }

        @Test
        fun `an upload without a declared length is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.checkUploadRequest(
                        tenantPrincipal(tenant),
                        UUID.fromString(service.id),
                        ArtifactType.JavaSpringJar.artifactName,
                        -1,
                    )
                }

            error.statusCode shouldBe HttpStatus.LENGTH_REQUIRED
        }

        @Test
        fun `the header check of another tenant's service is not found`() {
            val owner = provisionTenant()
            val service = service(owner)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.checkUploadRequest(
                        tenantPrincipal(provisionTenant()),
                        UUID.fromString(service.id),
                        ArtifactType.JavaSpringJar.artifactName,
                        1,
                    )
                }

            error.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `a tenant that uploads too often is refused`() {
            val tenant = provisionTenant()
            val id = UUID.fromString(service(tenant).id)
            val name = ArtifactType.JavaSpringJar.artifactName

            repeat(ArtifactUploadRateLimiter.DEFAULT_LIMIT.capacity) {
                controller.checkUploadRequest(tenantPrincipal(tenant), id, name, 1)
            }

            shouldThrow<RateLimitedException> {
                controller.checkUploadRequest(tenantPrincipal(tenant), id, name, 1)
            }
        }

        @Test
        fun `another tenant cannot see or download the artifact`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val artifact =
                controller.create(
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
            val bytes = executableJarBytes("the actual bytes")
            val artifact =
                controller.create(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(bytes),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), null)

            response.statusCode shouldBe HttpStatus.OK
            response.body!!.inputStream.use { it.readBytes() } shouldBe bytes
        }

        @Test
        fun `a ranged download resumes mid file with the requested slice`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val bytes = executableJarBytes()
            val artifact =
                controller.create(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(bytes),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), "bytes=4-")

            response.statusCode shouldBe HttpStatus.PARTIAL_CONTENT
            response.headers.getFirst(HttpHeaders.CONTENT_RANGE) shouldBe "bytes 4-${bytes.size - 1}/${bytes.size}"
            response.body!!.inputStream.use { it.readBytes() } shouldBe bytes.copyOfRange(4, bytes.size)
        }

        @Test
        fun `a range past the end is unsatisfiable rather than empty`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val bytes = executableJarBytes()
            val artifact =
                controller.create(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(bytes),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), "bytes=${bytes.size + 100}-")

            response.statusCode shouldBe HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE
            response.headers.getFirst(HttpHeaders.CONTENT_RANGE) shouldBe "bytes */${bytes.size}"
        }

        @Test
        fun `a malformed range falls back to the whole file`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val bytes = executableJarBytes()
            val artifact =
                controller.create(
                    tenantPrincipal(tenant),
                    UUID.fromString(service.id),
                    ArtifactType.JavaSpringJar.artifactName,
                    jar(bytes),
                )

            val response = controller.download(tenantPrincipal(tenant), UUID.fromString(artifact.id), "bytes=nonsense")

            response.statusCode shouldBe HttpStatus.OK
            response.body!!.inputStream.use { it.readBytes() } shouldBe bytes
        }

        @Test
        fun `delete removes an unselected generation`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName
            val artifact = controller.create(tenantPrincipal(tenant), id, name, jar())

            controller.delete(tenantPrincipal(tenant), UUID.fromString(artifact.id))

            controller.list(tenantPrincipal(tenant), id, name).items.shouldBeEmpty()
        }

        @Test
        fun `an upload and a delete are both logged under the service`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)
            val name = ArtifactType.JavaSpringJar.artifactName
            val artifact = controller.create(tenantPrincipal(tenant), id, name, jar())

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

            val first = controller.create(tenantPrincipal(tenant), id, name, jar("first"))
            javaSpringController.update(
                tenantPrincipal(tenant),
                id,
                UpdateJavaSpringRequest(first.id, ports = null, structuredLogging = null, metrics = null, environment = null, links = null),
            )

            // a newer upload does not change what the service is set to run
            controller.create(tenantPrincipal(tenant), id, name, jar("second"))
            javaSpringController.get(tenantPrincipal(tenant), id).artifact shouldBe first.id
        }

        @Test
        fun `an update without an artifact keeps the selected generation`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = controller.create(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, jar())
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

            val artifact = controller.create(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, jar())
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

        /** Refused on the way in, with the reason, rather than stored and refused when selected. */
        @Test
        fun `uploading something that is not an archive is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.create(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, jar("jar bytes".toByteArray()))
                }

            error.statusCode shouldBe HttpStatus.BAD_REQUEST
            error.reason shouldBe "'app.jar' is not a jar or zip archive"
            controller.list(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName).items.shouldBeEmpty()
        }

        @Test
        fun `uploading a jar without a main class is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val error =
                shouldThrow<ResponseStatusException> {
                    controller.create(
                        tenantPrincipal(tenant),
                        id,
                        ArtifactType.JavaSpringJar.artifactName,
                        jar(zipBytes("com/example/Library.class" to "bytecode")),
                    )
                }

            error.statusCode shouldBe HttpStatus.BAD_REQUEST
            error.reason shouldBe "'app.jar' names no Main-Class in its manifest and is not a distribution archive"
        }

        /** A generation stored before uploads were inspected is read when it is selected, as before. */
        @Test
        fun `selecting an uninspected generation that is not an archive is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = storeUninspected(id, "jar bytes".toByteArray())
            artifact.inspection.shouldBeNull()

            val error = shouldThrow<ValidationErrorsException> { select(tenant, id, artifact.id.uuid.toString()) }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.INVALID_ARTIFACT)
        }

        @Test
        fun `selecting an uninspected jar without a main class is refused`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = storeUninspected(id, zipBytes("com/example/Library.class" to "bytecode"))

            val error = shouldThrow<ValidationErrorsException> { select(tenant, id, artifact.id.uuid.toString()) }

            error.errors.map { it.code } shouldBe listOf(ErrorCodes.UNRUNNABLE_ARTIFACT)
            // nothing usable to record: the row stays as it was
            inspectionOf(artifact.id.uuid.toString()).shouldBeNull()
        }

        /** Read once, on selection, and kept: the next reader finds it on the row. */
        @Test
        fun `selecting an uninspected generation records what it is`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact = storeUninspected(id, executableJarBytes())
            artifact.inspection.shouldBeNull()

            select(tenant, id, artifact.id.uuid.toString())

            inspectionOf(artifact.id.uuid.toString()) shouldBe ArtifactInspection(ArtifactFormat.JAR, "com.example.Application")
        }

        @Test
        fun `a gradle distribution archive can be selected just like a jar`() {
            val tenant = provisionTenant()
            val service = service(tenant)
            val id = UUID.fromString(service.id)

            val artifact =
                controller.create(tenantPrincipal(tenant), id, ArtifactType.JavaSpringJar.artifactName, distribution())
            inspectionOf(artifact.id) shouldBe ArtifactInspection(ArtifactFormat.DIST, "myapp-1.2.3/bin/myapp")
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
                controller.create(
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
                    controller.create(
                        tenantPrincipal(tenant),
                        UUID.randomUUID(),
                        ArtifactType.JavaSpringJar.artifactName,
                        jar(),
                    )
                }

            error.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
