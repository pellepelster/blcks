package de.solidblocks.cloud.controller.services.postgresqlstandalone

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.ansible.roles.PgbackrestRetention
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.CreatePostgresqlStandaloneRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseUserRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.UpdatePostgresqlStandaloneRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID
import kotlin.reflect.full.memberProperties

@BackendServiceTest
@DisableJobs
class PostgresqlStandaloneControllerTest
    @Autowired
    constructor(
        private val controller: PostgresqlStandaloneController,
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val servicesRepository: ServicesRepository,
        private val manager: PostgresqlStandaloneService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        @Test
        fun `create stores a service of the postgresql-standalone type`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("orders", 17))

            response.name shouldBe "orders"
            response.type shouldBe PostgresqlStandaloneService.TYPE
            response.status shouldBe ServiceStatus.unknown
            response.version shouldBe 17
            serviceService
                .get(ServiceId(UUID.fromString(response.id)), tenant.permissions)
                .let { it!!.type shouldBe PostgresqlStandaloneService.TYPE }
        }

        @Test
        fun `a create that named no version gets the newest supported one`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("seeded", null))

            response.version shouldBe PostgresqlStandaloneService.DEFAULT_VERSION
        }

        @Test
        fun `create rejects a version we do not install`() {
            val tenant = provisionTenant()

            shouldThrow<ValidationErrorsException> {
                controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("ancient", 9))
            }
        }

        @Test
        fun `create rejects a malformed name`() {
            val tenant = provisionTenant()

            // the api's name rules, reported against the field, rather than the model's last-resort guard
            val exception =
                shouldThrow<ValidationErrorsException> {
                    controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("Not A Name", null))
                }
            exception.errors.map { it.field } shouldBe listOf("name")
        }

        /**
         * What a client needs to connect, apart from the passwords: those belong to one
         * environment's cluster and come from the credentials endpoint, once there is one.
         */
        @Test
        fun `a new service reports what it is reached as, and nowhere it is reached yet`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("creds", null))

            response.superuser shouldBe PostgresqlStandaloneService.SUPERUSER
            response.port shouldBe PostgresqlStandaloneService.PORT
            // nothing deployed yet, so there is no machine to name and no password to report
            response.endpoints.shouldBeEmpty()
        }

        /**
         * The endpoints tab names the address a link hands over: the private one, since a client
         * runs in the same environment and the instance is not opened to the public interface.
         */
        @Test
        fun `an endpoint names the private address of its machine, not the public one`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val server =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "database-server",
                    fixture.environment.id,
                    adminPermissions(),
                    privateIp = "10.0.1.7",
                )
            modelTestbed.serversRepository.updateIpAddresses(server.id, "203.0.113.5", null, adminPermissions())
            val service =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    "reached",
                    PostgresqlStandaloneService.TYPE,
                    adminPermissions(),
                    mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"),
                )
            modelTestbed.serviceEnvironmentsRepository.create(service.id, fixture.environment.id, adminPermissions(), server.id)
            modelTestbed.deploymentsRepository.create(service.id, fixture.environment.id, adminPermissions(), version = 0)

            val response = controller.get(tenantPrincipal(fixture.tenant), service.id.uuid)

            response.endpoints.map { it.host } shouldBe listOf("10.0.1.7")
        }

        /**
         * The passwords are for the credentials endpoint alone: the single-service read carries no
         * secret, checked on the wire format so a field added later cannot bring one back.
         */
        @Test
        fun `get of a deployed service carries no password fields`(modelTestbed: ModelTestbed) {
            val (tenant, service) = deployedService(modelTestbed)

            val json =
                jacksonObjectMapper().findAndRegisterModules().writeValueAsString(
                    controller.get(tenantPrincipal(tenant), service.uuid),
                )

            json shouldContain "\"endpoints\""
            json shouldNotContain "\"password\""
            json shouldNotContain "\"adminPassword\""
        }

        /** One entry per environment the service runs in, each with the roles of the configured databases. */
        @Test
        fun `credentials answers the roles of every environment the service runs in`(modelTestbed: ModelTestbed) {
            val (tenant, service) = deployedService(modelTestbed)

            val credentials = controller.credentials(tenantPrincipal(tenant), service.uuid).single()

            val database = credentials.databases.single()
            database.name shouldBe "orders"
            database.adminUser shouldBe PostgresqlStandaloneServiceConfig.adminUser("orders")
            database.users.map { it.name } shouldBe listOf("reporting")
        }

        @Test
        fun `credentials of one environment answers that environment alone`(modelTestbed: ModelTestbed) {
            val (tenant, service, environment) = deployedService(modelTestbed)

            controller.credentials(tenantPrincipal(tenant), service.uuid, environment.uuid).map { it.environmentId } shouldBe
                listOf(environment.uuid.toString())
            controller.credentials(tenantPrincipal(tenant), service.uuid, UUID.randomUUID()).shouldBeEmpty()
        }

        @Test
        fun `credentials of a service deployed nowhere are empty`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("nowhere", null))

            controller.credentials(tenantPrincipal(tenant), UUID.fromString(created.id)).shouldBeEmpty()
        }

        @Test
        fun `credentials refuses a service of another type`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            shouldThrow<ResponseStatusException> {
                controller.credentials(tenantPrincipal(tenant), page.id.uuid)
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `credentials refuses a service of another tenant`(modelTestbed: ModelTestbed) {
            val (_, service) = deployedService(modelTestbed)
            val other = provisionTenant()

            shouldThrow<ResponseStatusException> {
                controller.credentials(tenantPrincipal(other), service.uuid)
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        /** A service with one database, deployed into the fixture's environment. */
        private fun deployedService(modelTestbed: ModelTestbed): Triple<TenantEntity, ServiceId, EnvironmentId> {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val service =
                modelTestbed.servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("deployed"),
                    PostgresqlStandaloneService.TYPE,
                    adminPermissions(),
                    mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"),
                )
            controller.update(
                tenantPrincipal(fixture.tenant),
                service.id.uuid,
                UpdatePostgresqlStandaloneRequest(
                    listOf(PostgresqlDatabaseRequest("orders", listOf(PostgresqlDatabaseUserRequest("reporting", read = true)))),
                ),
            )
            modelTestbed.serviceEnvironmentsRepository.create(service.id, fixture.environment.id, adminPermissions())
            modelTestbed.deploymentsRepository.create(service.id, fixture.environment.id, adminPermissions(), version = 0)
            return Triple(fixture.tenant, service.id, fixture.environment.id)
        }

        @Test
        fun `get reads the service back`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("readback", 16))

            val read = controller.get(tenantPrincipal(tenant), UUID.fromString(created.id))

            read.name shouldBe "readback"
            read.version shouldBe 16
        }

        @Test
        fun `get refuses a service of another type`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            shouldThrow<ResponseStatusException> {
                controller.get(tenantPrincipal(tenant), page.id.uuid)
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `list returns only the tenant's postgresql services, with their version`() {
            val tenant = provisionTenant()
            controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("first", 16))
            serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            val listed = controller.list(tenantPrincipal(tenant)).items.single()

            listed.name shouldBe "first"
            listed.version shouldBe 16
        }

        /**
         * The passwords are for the credentials endpoint alone: a list never carries a secret,
         * checked on the wire format so a field added later cannot bring one back. A deployment
         * needs a provider this context has none of, so the check is on the field names.
         */
        @Test
        fun `list carries no password fields`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("secretive", null))
            update(tenant, created.id, PostgresqlDatabaseRequest("orders", listOf(PostgresqlDatabaseUserRequest("reporting", read = true))))

            val json = jacksonObjectMapper().findAndRegisterModules().writeValueAsString(controller.list(tenantPrincipal(tenant)))

            json shouldNotContain "\"password\""
            json shouldNotContain "\"adminPassword\""
            json shouldNotContain "\"endpoints\""
        }

        @Test
        fun `a new service holds nothing yet`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("empty", null))

            response.databases.shouldBeEmpty()
        }

        /** Each database is reported with the roles a client connects as; the passwords are per environment. */
        @Test
        fun `update adds a database and reports what it is reached with`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            val updated = update(tenant, created.id, PostgresqlDatabaseRequest("orders"))

            val database = updated.databases.single()
            database.name shouldBe "orders"
            // the database's owner carries its name
            database.owner shouldBe "orders"
            database.adminUser shouldBe PostgresqlStandaloneServiceConfig.adminUser("orders")
            database.users.shouldBeEmpty()
        }

        @Test
        fun `update adds a user under the database it may reach`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            val updated =
                update(
                    tenant,
                    created.id,
                    PostgresqlDatabaseRequest("orders", listOf(PostgresqlDatabaseUserRequest("reporting", read = true))),
                )

            val user =
                updated.databases
                    .single()
                    .users
                    .single()
            user.name shouldBe "reporting"
            user.read shouldBe true
            user.write shouldBe false
            user.admin shouldBe false
        }

        /** One name under two databases is one role, reported under both - with its own permissions in each. */
        @Test
        fun `a user two databases share is reported under both`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            val updated =
                update(
                    tenant,
                    created.id,
                    PostgresqlDatabaseRequest("orders", listOf(PostgresqlDatabaseUserRequest("reporting", read = true))),
                    PostgresqlDatabaseRequest("invoices", listOf(PostgresqlDatabaseUserRequest("reporting", admin = true))),
                )

            updated.databases.flatMap { it.users }.map { it.name } shouldBe listOf("reporting", "reporting")
            // the permissions are the grant's, so they differ per database
            updated.databases
                .single { it.name == "invoices" }
                .users
                .single()
                .admin shouldBe true
            updated.databases
                .single { it.name == "orders" }
                .users
                .single()
                .read shouldBe true
        }

        /** A posted list replaces the stored one whole, so a removed database is gone from it. */
        @Test
        fun `an update replaces the databases it was given`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))
            update(tenant, created.id, PostgresqlDatabaseRequest("orders"), PostgresqlDatabaseRequest("invoices"))

            val updated = update(tenant, created.id, PostgresqlDatabaseRequest("orders"))

            updated.databases.map { it.name } shouldBe listOf("orders")
        }

        private fun update(
            tenant: TenantEntity,
            id: String,
            vararg databases: PostgresqlDatabaseRequest,
        ) = controller.update(
            tenantPrincipal(tenant),
            UUID.fromString(id),
            UpdatePostgresqlStandaloneRequest(databases.toList()),
        )

        @Test
        fun `a service nobody chose a recovery window for keeps a week`() {
            val tenant = provisionTenant()

            controller
                .create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))
                .backupRetentionDays shouldBe PgbackrestRetention.DEFAULT_RECOVERY_WINDOW_DAYS
        }

        @Test
        fun `an update sets the recovery window`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            val updated =
                controller.update(
                    tenantPrincipal(tenant),
                    UUID.fromString(created.id),
                    UpdatePostgresqlStandaloneRequest(databases = null, backupRetentionDays = 21),
                )

            updated.backupRetentionDays shouldBe 21
        }

        /** A null field leaves the stored one alone, like the databases beside it. */
        @Test
        fun `an update that names no window keeps the stored one`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))
            controller.update(
                tenantPrincipal(tenant),
                UUID.fromString(created.id),
                UpdatePostgresqlStandaloneRequest(databases = null, backupRetentionDays = 30),
            )

            update(tenant, created.id, PostgresqlDatabaseRequest("orders")).backupRetentionDays shouldBe 30
        }

        @Test
        fun `an update refuses a window outside the bounds`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            listOf(PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS - 1, PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS + 1)
                .forEach { window ->
                    shouldThrow<ValidationErrorsException> {
                        controller.update(
                            tenantPrincipal(tenant),
                            UUID.fromString(created.id),
                            UpdatePostgresqlStandaloneRequest(databases = null, backupRetentionDays = window),
                        )
                    }
                }
        }

        /**
         * A service created before the recovery window existed has no such key in its document, and
         * the defaults are only applied on create. Its updates must not be refused over a setting
         * nobody could have set.
         */
        @Test
        fun `a service whose document predates the recovery window can still be updated`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))
            val id = ServiceId(UUID.fromString(created.id))

            val withoutWindow =
                serviceService.getConfiguration(id, tenant.permissions).orEmpty() -
                    PostgresqlStandaloneServiceConfig.BACKUP_RETENTION_DAYS
            servicesRepository.update(id, withoutWindow, tenant.permissions)

            val updated = update(tenant, created.id, PostgresqlDatabaseRequest("orders"))

            updated.databases.map { it.name } shouldBe listOf("orders")
            updated.backupRetentionDays shouldBe PgbackrestRetention.DEFAULT_RECOVERY_WINDOW_DAYS
        }

        /** No deployment, no server, so there is no repository anywhere to ask. */
        @Test
        fun `backups of a service that is deployed nowhere are empty`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            controller.backups(tenantPrincipal(tenant), UUID.fromString(created.id)).items.shouldBeEmpty()
        }

        @Test
        fun `backups refuses a service of another type`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            shouldThrow<ResponseStatusException> {
                controller.backups(tenantPrincipal(tenant), page.id.uuid)
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `update refuses a service of another type`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            shouldThrow<ResponseStatusException> {
                controller.update(tenantPrincipal(tenant), page.id.uuid, UpdatePostgresqlStandaloneRequest(emptyList()))
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        /**
         * The console builds its form from the editor the controller serves and fills it from this
         * response, looking each option up by its attribute. An option the response carries under
         * no such name renders empty, whatever the service stores, and a required one then leaves
         * the form invalid and the whole editor unsaveable.
         */
        @Test
        fun `every option the editor declares is a field of the response`() {
            val attributes =
                manager.frontendConfiguration.editor.sections
                    .flatMap { listOf(it) + it.children }
                    .flatMap { it.options }
                    .map { it.attribute }

            val fields = PostgresqlStandaloneResponse::class.memberProperties.map { it.name }.toSet()

            attributes.filterNot { it in fields }.shouldBeEmpty()
        }
    }
