package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * What a postgresql-standalone service is on create, and what stays that way afterwards: the
 * version is chosen once, and the superuser password exists from the moment the service does.
 */
@BackendServiceTest
@DisableJobs
class PostgresqlStandaloneServiceTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val postgresqlStandaloneService: PostgresqlStandaloneService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun create(
            tenant: TenantEntity,
            configuration: Map<String, Any> = emptyMap(),
        ) = serviceService.create(tenant.id, PostgresqlStandaloneService.TYPE, randomName("db"), configuration, tenant.permissions)

        @Test
        fun `a created service runs the newest supported version unless it asked for another`() {
            val tenant = provisionTenant()

            val service = create(tenant)

            serviceService.getConfiguration(service.id, tenant.permissions)!![PostgresqlStandaloneServiceConfig.VERSION] shouldBe
                "${PostgresqlStandaloneService.DEFAULT_VERSION}"
        }

        @Test
        fun `a create that named a version keeps it`() {
            val tenant = provisionTenant()

            val service = create(tenant, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "16"))

            serviceService.getConfiguration(service.id, tenant.permissions)!![PostgresqlStandaloneServiceConfig.VERSION] shouldBe "16"
        }

        @Test
        fun `a create naming a version we do not install is refused`() {
            val tenant = provisionTenant()

            val errors =
                shouldThrow<ValidationErrorsException> {
                    create(tenant, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "9"))
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.INVALID_CHOICE)
            errors.map { it.field } shouldBe listOf(PostgresqlStandaloneServiceConfig.VERSION)
        }

        @Test
        fun `a create naming a version that is not a number is refused as a choice, not as a broken document`() {
            val tenant = provisionTenant()

            val errors =
                shouldThrow<ValidationErrorsException> {
                    create(tenant, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "seventeen"))
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.INVALID_CHOICE)
        }

        @Test
        fun `an update naming a version that is not a number is refused as a choice, not as a broken document`() {
            val tenant = provisionTenant()
            val service = create(tenant, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"))

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(service.id, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "seventeen"), tenant.permissions)
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.INVALID_CHOICE)
            serviceService.getConfiguration(service.id, tenant.permissions)!![PostgresqlStandaloneServiceConfig.VERSION] shouldBe "17"
        }

        @Test
        fun `the wizard's instance step refuses a version we do not install`() {
            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.validateWizardStep(
                        PostgresqlStandaloneService.TYPE,
                        PostgresqlStandaloneService.INSTANCE_STEP,
                        mapOf(PostgresqlStandaloneServiceConfig.VERSION to "9"),
                    )
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.INVALID_CHOICE)
        }

        @Test
        fun `the wizard's instance step accepts a version we install`() {
            serviceService.validateWizardStep(
                PostgresqlStandaloneService.TYPE,
                PostgresqlStandaloneService.INSTANCE_STEP,
                mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"),
            )
        }

        /**
         * The lock that holds whichever way in a caller found: the typed endpoint carries no
         * version and the editor renders it readonly, but an update merges whatever is posted over
         * the stored document.
         */
        @Test
        fun `an update changing the version is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"))

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(service.id, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "18"), tenant.permissions)
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.IMMUTABLE)
            // and nothing was written: the stored version is still the one it was created with
            serviceService.getConfiguration(service.id, tenant.permissions)!![PostgresqlStandaloneServiceConfig.VERSION] shouldBe "17"
        }

        @Test
        fun `an update repeating the version it already runs goes through`() {
            val tenant = provisionTenant()
            val service = create(tenant, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"))

            serviceService
                .update(service.id, mapOf(PostgresqlStandaloneServiceConfig.VERSION to "17"), tenant.permissions)
                .shouldNotBeNull()
        }

        @Test
        fun `a created service has the superuser password its clients need`() {
            val tenant = provisionTenant()

            val service = create(tenant)

            postgresqlStandaloneService.password(service.id).shouldNotBeNull().shouldNotBeBlank()
        }

        @Test
        fun `two services get passwords of their own`() {
            val tenant = provisionTenant()

            val first = postgresqlStandaloneService.password(create(tenant).id)
            val second = postgresqlStandaloneService.password(create(tenant).id)

            (first == second) shouldBe false
        }

        @Test
        fun `a new service holds no databases and no users`() {
            val tenant = provisionTenant()

            val configuration = serviceService.getConfiguration(create(tenant).id, tenant.permissions)!!

            PostgresqlStandaloneServiceConfig.from(configuration).databases.shouldBeEmpty()
        }

        @Test
        fun `an added database is stored with its attributes rather than as a name`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            serviceService.update(service.id, databases("orders"), tenant.permissions)

            val configuration = serviceService.getConfiguration(service.id, tenant.permissions)!!
            configuration[PostgresqlStandaloneServiceConfig.DATABASES] shouldBe
                listOf(
                    mapOf(PostgresqlStandaloneServiceConfig.NAME to "orders", PostgresqlStandaloneServiceConfig.USERS to emptyList<Any>()),
                )
            PostgresqlStandaloneServiceConfig.from(configuration).databases.map { it.name } shouldBe listOf("orders")
        }

        /** The database's own role, which owns it, and the user that was given a grant on it. */
        @Test
        fun `every role the configuration names gets a password of its own`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            serviceService.update(service.id, databases(database("orders", user("reporting", read = true))), tenant.permissions)

            val owner = postgresqlStandaloneService.rolePassword(service.id, "orders").shouldNotBeNull()
            val reporting = postgresqlStandaloneService.rolePassword(service.id, "reporting").shouldNotBeNull()

            owner.shouldNotBeBlank()
            reporting.shouldNotBeBlank()
            (owner == reporting) shouldBe false
        }

        /** A password is what a client already holds, so a second update must not mint a new one. */
        @Test
        fun `an update leaves the password of a role it already knows alone`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            serviceService.update(service.id, databases("orders"), tenant.permissions)
            val first = postgresqlStandaloneService.rolePassword(service.id, "orders")

            serviceService.update(service.id, databases("orders", "invoices"), tenant.permissions)

            postgresqlStandaloneService.rolePassword(service.id, "orders") shouldBe first
            postgresqlStandaloneService.rolePassword(service.id, "invoices").shouldNotBeNull()
        }

        /** One role with a grant on each, which is what a cluster-wide role can be. */
        @Test
        fun `the same user under two databases is accepted`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            serviceService.update(
                service.id,
                databases(
                    database("orders", user("reporting", read = true)),
                    database("invoices", user("reporting", admin = true)),
                ),
                tenant.permissions,
            )

            val configuration = serviceService.getConfiguration(service.id, tenant.permissions)!!
            PostgresqlStandaloneServiceConfig
                .from(configuration)
                .databases
                .flatMap { it.users }
                .map { it.name } shouldBe
                listOf("reporting", "reporting")
            // and it is one role, so it has one password
            postgresqlStandaloneService.rolePassword(service.id, "reporting").shouldNotBeNull()
        }

        @Test
        fun `the same user listed twice for one database is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
                        service.id,
                        databases(database("orders", user("reporting", read = true), user("reporting", write = true))),
                        tenant.permissions,
                    )
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.DUPLICATE_VALUE)
        }

        @Test
        fun `a user named after a database is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
                        service.id,
                        databases(database("orders", user("orders", read = true))),
                        tenant.permissions,
                    )
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.DUPLICATE_VALUE)
        }

        /**
         * The admin user comes with the database, so its password is minted with the rest - it is
         * what a link hands over, and a link that resolved to nothing would fail the apply.
         */
        @Test
        fun `a database is given an admin user with a password of its own`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            serviceService.update(service.id, databases("orders"), tenant.permissions)

            val owner = postgresqlStandaloneService.rolePassword(service.id, "orders").shouldNotBeNull()
            val admin = postgresqlStandaloneService.rolePassword(service.id, "orders_admin").shouldNotBeNull()

            admin.shouldNotBeBlank()
            (owner == admin) shouldBe false
        }

        /** The name is taken by the database's own admin user, so nothing else may claim it. */
        @Test
        fun `a user named after a database's admin user is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(
                        service.id,
                        databases(database("orders", user("orders_admin", read = true))),
                        tenant.permissions,
                    )
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.DUPLICATE_VALUE)
        }

        @Test
        fun `a database named after another database's admin user is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(service.id, databases("orders", "orders_admin"), tenant.permissions)
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.DUPLICATE_VALUE)
        }

        @Test
        fun `a database named after the superuser is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(service.id, databases(PostgresqlStandaloneService.SUPERUSER), tenant.permissions)
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.REJECTED)
        }

        /** Every other name in blcks carries dashes, so a database named after one may too. */
        @Test
        fun `a database name with a dash is accepted`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            serviceService.update(service.id, databases("orders-eu"), tenant.permissions)

            postgresqlStandaloneService.rolePassword(service.id, "orders-eu").shouldNotBeNull()
        }

        @Test
        fun `a database name that would have to be quoted is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(service.id, databases("Orders Ltd"), tenant.permissions)
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.PATTERN)
        }

        @Test
        fun `the same database listed twice is refused`() {
            val tenant = provisionTenant()
            val service = create(tenant)

            val errors =
                shouldThrow<ValidationErrorsException> {
                    serviceService.update(service.id, databases("orders", "orders"), tenant.permissions)
                }.errors

            errors.map { it.code } shouldBe listOf(ErrorCodes.DUPLICATE_VALUE)
        }

        /** A configuration holding the named databases, none of them with users. */
        private fun databases(vararg names: String) = databases(*names.map { database(it) }.toTypedArray())

        private fun databases(vararg databases: Map<String, Any>) = mapOf(PostgresqlStandaloneServiceConfig.DATABASES to databases.toList())

        private fun database(
            name: String,
            vararg users: Map<String, Any>,
        ) = mapOf(PostgresqlStandaloneServiceConfig.NAME to name, PostgresqlStandaloneServiceConfig.USERS to users.toList())

        private fun user(
            name: String,
            admin: Boolean = false,
            read: Boolean = false,
            write: Boolean = false,
        ) = mapOf(
            PostgresqlStandaloneServiceConfig.NAME to name,
            PostgresqlStandaloneServiceConfig.ADMIN to admin,
            PostgresqlStandaloneServiceConfig.READ to read,
            PostgresqlStandaloneServiceConfig.WRITE to write,
        )
    }
