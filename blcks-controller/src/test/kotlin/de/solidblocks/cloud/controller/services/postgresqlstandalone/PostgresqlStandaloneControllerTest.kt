package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.CreatePostgresqlStandaloneRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseUserRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.UpdatePostgresqlStandaloneRequest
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
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@BackendServiceTest
@DisableJobs
class PostgresqlStandaloneControllerTest
    @Autowired
    constructor(
        private val controller: PostgresqlStandaloneController,
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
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

        /** What a client needs to connect, reported from the moment the service exists. */
        @Test
        fun `a new service reports its credentials and where they are used`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("creds", null))

            response.superuser shouldBe PostgresqlStandaloneService.SUPERUSER
            response.password.shouldNotBeBlank()
            response.port shouldBe PostgresqlStandaloneService.PORT
            // nothing deployed yet, so there is no machine to name
            response.connections.shouldBeEmpty()
        }

        @Test
        fun `get reads the service back`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("readback", 16))

            val read = controller.get(tenantPrincipal(tenant), UUID.fromString(created.id))

            read.name shouldBe "readback"
            read.version shouldBe 16
            read.password shouldBe created.password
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
        fun `list returns only the tenant's postgresql services`() {
            val tenant = provisionTenant()
            controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("first", null))
            serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            controller.list(tenantPrincipal(tenant)).map { it.name } shouldBe listOf("first")
        }

        @Test
        fun `a new service holds nothing yet`() {
            val tenant = provisionTenant()

            val response = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("empty", null))

            response.databases.shouldBeEmpty()
        }

        /** Each database is reported with the credentials a client connects to it with. */
        @Test
        fun `update adds a database and reports what it is reached with`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            val updated = update(tenant, created.id, PostgresqlDatabaseRequest("orders"))

            val database = updated.databases.single()
            database.name shouldBe "orders"
            // the database's owner carries its name, and has a password of its own
            database.owner shouldBe "orders"
            database.password.shouldNotBeBlank()
            (database.password == updated.password) shouldBe false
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
            user.password.shouldNotBeBlank()
        }

        /** One role, so the password reported under each database is the same one. */
        @Test
        fun `a user two databases share is reported under both with one password`() {
            val tenant = provisionTenant()
            val created = controller.create(tenantPrincipal(tenant), CreatePostgresqlStandaloneRequest("shop", null))

            val updated =
                update(
                    tenant,
                    created.id,
                    PostgresqlDatabaseRequest("orders", listOf(PostgresqlDatabaseUserRequest("reporting", read = true))),
                    PostgresqlDatabaseRequest("invoices", listOf(PostgresqlDatabaseUserRequest("reporting", admin = true))),
                )

            val passwords = updated.databases.flatMap { it.users }.map { it.password }
            passwords shouldHaveSize 2
            passwords.distinct() shouldHaveSize 1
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
        fun `update refuses a service of another type`() {
            val tenant = provisionTenant()
            val page = serviceService.create(tenant.id, "pages", "a-page", emptyMap(), tenant.permissions)

            shouldThrow<ResponseStatusException> {
                controller.update(tenantPrincipal(tenant), page.id.uuid, UpdatePostgresqlStandaloneRequest(emptyList()))
            }.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
