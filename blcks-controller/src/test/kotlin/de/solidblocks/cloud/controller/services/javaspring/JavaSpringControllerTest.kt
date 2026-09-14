package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringPortRequest
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringPortResponse
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.services.javaspring.model.UpdateJavaSpringRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@BackendServiceTest
@DisableJobs
class JavaSpringControllerTest
    @Autowired
    constructor(
        private val controller: JavaSpringController,
        private val serviceService: ServiceService,
        private val deploymentService: DeploymentService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        @Test
        fun `create stores a service of the java-spring type`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("checkout"))

            response.name shouldBe "checkout"
            response.type shouldBe JavaSpringService.TYPE
            response.status shouldBe ServiceStatus.unknown
            serviceService
                .get(ServiceId(UUID.fromString(response.id)), tenant.permissions)
                .let { it!!.type shouldBe JavaSpringService.TYPE }
        }

        // unlike a page, a java-spring service is not rolled out on create
        @Test
        fun `create does not deploy the service`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("undeployed"))

            val id = ServiceId(UUID.fromString(response.id))
            deploymentService.listActive(id, tenant.permissions).shouldBeEmpty()
        }

        @Test
        fun `create rejects a malformed name`() {
            val tenant = provisionTenant()

            // the api's name rules, reported against the field, rather than the model's last-resort guard
            val exception =
                shouldThrow<ValidationErrorsException> {
                    controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("Not A Name"))
                }
            exception.errors.map { it.field } shouldBe listOf("name")
        }

        @Test
        fun `list returns only the tenant's java-spring services`() {
            val tenant = provisionTenant()
            controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("first"))
            serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            controller.list(tenantPrincipal(tenant)).items.map { it.name } shouldBe listOf("first")
        }

        @Test
        fun `a new service reports the default port it was seeded with`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("seeded"))

            response.ports shouldBe listOf(JavaSpringPortResponse(8080, "http", public = true))
            controller.get(tenantPrincipal(tenant), UUID.fromString(response.id)).ports shouldBe
                listOf(JavaSpringPortResponse(8080, "http", public = true))
        }

        @Test
        fun `update replaces the port and reads it back`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("ported"))

            val updated =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdateJavaSpringRequest(
                        artifact = null,
                        ports = listOf(JavaSpringPortRequest(9090, "tcp")),
                        structuredLogging = null,
                        metrics = null,
                        environment = null,
                        links = null,
                    ),
                )

            updated.ports shouldBe listOf(JavaSpringPortResponse(9090, "tcp", public = false))
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id)).ports shouldBe updated.ports
        }

        @Test
        fun `update without ports keeps the stored ones`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("kept"))

            val updated =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdateJavaSpringRequest(
                        artifact = null,
                        ports = null,
                        structuredLogging = null,
                        metrics = null,
                        environment = null,
                        links = null,
                    ),
                )

            updated.ports shouldBe listOf(JavaSpringPortResponse(8080, "http", public = true))
        }

        /**
         * The rules the editor declares, reached through the api rather than through the console.
         * The form is one client of the update, not a gate in front of it, so each of these has to
         * be refused by the server on its own (issue #134).
         */
        @Test
        fun `update rejects a port outside the range a port can hold`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("out-of-range"))

            updateErrors(tenant, created.id, listOf(JavaSpringPortRequest(0, "http"))).map { it.code to it.field } shouldBe
                listOf(ErrorCodes.MIN to "ports[0].port")

            updateErrors(tenant, created.id, listOf(JavaSpringPortRequest(70000, "http"))).map { it.code to it.field } shouldBe
                listOf(ErrorCodes.MAX to "ports[0].port")
        }

        @Test
        fun `update rejects a protocol that is not one of the choices`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("odd-protocol"))

            updateErrors(tenant, created.id, listOf(JavaSpringPortRequest(8080, "foo"))).map { it.code to it.field } shouldBe
                listOf(ErrorCodes.INVALID_CHOICE to "ports[0].protocol")
        }

        @Test
        fun `update rejects a service left with no port`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("portless"))

            updateErrors(tenant, created.id, emptyList()).map { it.code to it.field } shouldBe listOf(ErrorCodes.MIN to "ports")

            // a refused update leaves the stored port as it was
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id)).ports shouldBe
                listOf(JavaSpringPortResponse(8080, "http", public = true))
        }

        @Test
        fun `update rejects a second port`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("two-ported"))

            updateErrors(
                tenant,
                created.id,
                listOf(JavaSpringPortRequest(8080, "http"), JavaSpringPortRequest(9090, "tcp")),
            ).map { it.code to it.field } shouldBe listOf(ErrorCodes.MAX to "ports")
        }

        /** Posts [ports] to [id] and hands back what the update refused them with. */
        private fun updateErrors(
            tenant: TenantEntity,
            id: String,
            ports: List<JavaSpringPortRequest>,
        ) = shouldThrow<ValidationErrorsException> {
            controller.update(
                tenantPrincipal(tenant),
                UUID.fromString(id),
                UpdateJavaSpringRequest(
                    artifact = null,
                    ports = ports,
                    structuredLogging = null,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )
        }.errors

        @Test
        fun `update turns structured logging on and reads it back`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("logged"))

            created.structuredLogging shouldBe false

            val updated =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdateJavaSpringRequest(
                        artifact = null,
                        ports = null,
                        structuredLogging = true,
                        metrics = null,
                        environment = null,
                        links = null,
                    ),
                )

            updated.structuredLogging shouldBe true
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id)).structuredLogging shouldBe true
        }

        @Test
        fun `update without the logging switch keeps the stored one`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("still-logged"))
            controller.update(
                tenantPrincipal(tenant),
                UUID.fromString(created.id),
                UpdateJavaSpringRequest(
                    artifact = null,
                    ports = null,
                    structuredLogging = true,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )

            val updated =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdateJavaSpringRequest(
                        artifact = null,
                        ports = null,
                        structuredLogging = null,
                        metrics = null,
                        environment = null,
                        links = null,
                    ),
                )

            updated.structuredLogging shouldBe true
        }

        /**
         * The whole way through: the editor posts what it chose, the service stores it, and a read
         * says it back. A field the request drops never reaches the machine, so this is what says
         * the exporter can be turned on at all.
         */
        @Test
        fun `update turns the exporter on, reads it back, and turns it off again`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("measured"))

            created.metrics shouldBe ""

            val on =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdateJavaSpringRequest(
                        artifact = null,
                        ports = null,
                        structuredLogging = null,
                        metrics = JavaSpringServiceConfig.JMX_EXPORTER,
                        environment = null,
                        links = null,
                    ),
                )

            on.metrics shouldBe JavaSpringServiceConfig.JMX_EXPORTER
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id)).metrics shouldBe JavaSpringServiceConfig.JMX_EXPORTER

            // the empty string is a real answer, not "leave it alone": it has to turn the exporter off
            val off =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdateJavaSpringRequest(
                        artifact = null,
                        ports = null,
                        structuredLogging = null,
                        metrics = "",
                        environment = null,
                        links = null,
                    ),
                )

            off.metrics shouldBe ""
        }

        @Test
        fun `update without the metrics choice keeps the stored one`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("still-measured"))
            controller.update(
                tenantPrincipal(tenant),
                UUID.fromString(created.id),
                UpdateJavaSpringRequest(
                    artifact = null,
                    ports = null,
                    structuredLogging = null,
                    metrics = JavaSpringServiceConfig.JMX_EXPORTER,
                    environment = null,
                    links = null,
                ),
            )

            val updated =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdateJavaSpringRequest(
                        artifact = null,
                        ports = null,
                        structuredLogging = null,
                        metrics = null,
                        environment = null,
                        links = null,
                    ),
                )

            updated.metrics shouldBe JavaSpringServiceConfig.JMX_EXPORTER
        }

        @Test
        fun `update sets the environment variables, reads them back, and clears them again`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("configured"))

            created.environment shouldBe emptyMap()

            val variables = mapOf("SPRING_PROFILES_ACTIVE" to "prod", "JAVA_OPTS" to "-Xmx512m")
            val set = controller.update(tenantPrincipal(tenant), UUID.fromString(created.id), environmentUpdate(variables))

            set.environment shouldBe variables
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id)).environment shouldBe variables

            // an empty map is a real answer, not "leave it alone": it has to take the variables away
            controller.update(tenantPrincipal(tenant), UUID.fromString(created.id), environmentUpdate(emptyMap())).environment shouldBe
                emptyMap()
        }

        @Test
        fun `update without the environment keeps the stored variables`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("still-configured"))
            controller.update(tenantPrincipal(tenant), UUID.fromString(created.id), environmentUpdate(mapOf("A" to "1")))

            val updated = controller.update(tenantPrincipal(tenant), UUID.fromString(created.id), environmentUpdate(null))

            updated.environment shouldBe mapOf("A" to "1")
        }

        /**
         * What the environment file of the unit could not carry, refused by the server on its own
         * and named after the option, so the console shows it beside the editor.
         */
        @Test
        fun `update refuses a variable the unit could not carry`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("misconfigured"))

            fun refused(variables: Map<String, String>) =
                shouldThrow<ValidationErrorsException> {
                    controller.update(tenantPrincipal(tenant), UUID.fromString(created.id), environmentUpdate(variables))
                }.errors.map { it.code to it.field }

            refused(mapOf("1BAD" to "x")) shouldBe listOf(ErrorCodes.PATTERN to JavaSpringServiceConfig.ENVIRONMENT)
            refused(mapOf("WITH-DASH" to "x")) shouldBe listOf(ErrorCodes.PATTERN to JavaSpringServiceConfig.ENVIRONMENT)
            refused(mapOf("KEY" to "a\nb")) shouldBe listOf(ErrorCodes.INVALID_VALUE to JavaSpringServiceConfig.ENVIRONMENT)
            // the role writes this one to attach the exporter
            refused(mapOf("JAVA_TOOL_OPTIONS" to "-Xmx1g")) shouldBe listOf(ErrorCodes.INVALID_VALUE to JavaSpringServiceConfig.ENVIRONMENT)
            // the prefix of what links hand over
            refused(mapOf("BLCKS_DB_HOST" to "10.0.0.1")) shouldBe listOf(ErrorCodes.INVALID_VALUE to JavaSpringServiceConfig.ENVIRONMENT)

            // one error per variable, and the good one is not reported
            refused(mapOf("OK" to "1", "1BAD" to "x", "JAVA_TOOL_OPTIONS" to "y")) shouldBe
                listOf(
                    ErrorCodes.PATTERN to JavaSpringServiceConfig.ENVIRONMENT,
                    ErrorCodes.INVALID_VALUE to JavaSpringServiceConfig.ENVIRONMENT,
                )
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id)).environment shouldBe emptyMap()
        }

        /** An update that posts [environment] and nothing else. */
        private fun environmentUpdate(environment: Map<String, String>?) =
            UpdateJavaSpringRequest(
                artifact = null,
                ports = null,
                structuredLogging = null,
                metrics = null,
                environment = environment,
                links = null,
            )

        @Test
        fun `get returns the configuration stored at the requested version`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("versioned"))

            controller.update(
                tenantPrincipal(tenant),
                UUID.fromString(created.id),
                UpdateJavaSpringRequest(
                    artifact = null,
                    ports = listOf(JavaSpringPortRequest(9090, "tcp")),
                    structuredLogging = null,
                    metrics = null,
                    environment = null,
                    links = null,
                ),
            )

            // version 0 is what create seeded, version 1 what the update wrote
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id), 0).ports shouldBe
                listOf(JavaSpringPortResponse(8080, "http", public = true))
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id), 1).ports shouldBe
                listOf(JavaSpringPortResponse(9090, "tcp", public = false))
            controller.get(tenantPrincipal(tenant), UUID.fromString(created.id)).ports shouldBe
                listOf(JavaSpringPortResponse(9090, "tcp", public = false))
        }

        @Test
        fun `get returns not found for a version that was never written`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreateJavaSpringRequest("unversioned"))

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.get(tenantPrincipal(tenant), UUID.fromString(created.id), 99)
                }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `get refuses a service of another type`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "not-spring", emptyMap(), tenant.permissions)

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.get(tenantPrincipal(tenant), page.id.uuid)
                }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
