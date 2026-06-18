package de.solidblocks.model

import de.solidblocks.model.ModelConstants.modelNow
import de.solidblocks.model.ModelConstants.newId
import de.solidblocks.model.ModelConstants.newResourceId
import de.solidblocks.model.db.tables.references.TENANTS
import de.solidblocks.model.db.tables.references.USERS
import de.solidblocks.model.entities.TenantId
import de.solidblocks.model.entities.UserName
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import liquibase.Contexts
import liquibase.LabelExpression
import liquibase.Liquibase
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.ClassLoaderResourceAccessor
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.conf.RenderNameCase
import org.jooq.conf.Settings
import org.jooq.impl.DSL
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.sql.Connection
import java.sql.DriverManager

@Testcontainers
class UserRepositoryTest {
    private lateinit var repository: UserRepository

    @BeforeEach
    fun setUp() {
        dsl.deleteFrom(USERS).execute()
        dsl.deleteFrom(TENANTS).execute()
        repository = UserRepository(dsl)
    }

    /** Inserts a tenant row directly so a user can link to it (the FK requires an existing tenant). */
    private fun insertTenant(): TenantId {
        val id = newId()
        dsl
            .insertInto(TENANTS)
            .columns(TENANTS.ID, TENANTS.RESOURCE_ID, TENANTS.NAME, TENANTS.CREATED)
            .values(id, newResourceId(), "t-" + id.toString().replace("-", "").take(20), modelNow())
            .execute()
        return TenantId(id)
    }

    @Test
    fun `hasUser is false when the user does not exist`() {
        repository.hasUser("alice") shouldBe false
    }

    @Test
    fun `create persists the user linked to its tenant`() {
        val tenant = insertTenant()

        val created = repository.create("alice", "sub-alice", tenant)

        created.id.uuid.version() shouldBe 7
        created.name shouldBe UserName("alice")
        created.keycloakSub shouldBe "sub-alice"
        created.tenant shouldBe tenant
        repository.hasUser("alice") shouldBe true
        repository.hasUserBySub("sub-alice") shouldBe true
    }

    @Test
    fun `getUser returns the persisted user`() {
        val tenant = insertTenant()
        val created = repository.create("alice", "sub-alice", tenant)

        repository.getUser("alice") shouldBe created
    }

    @Test
    fun `getUser is null when the user does not exist`() {
        repository.getUser("nobody").shouldBeNull()
    }

    @Test
    fun `create rejects a name that could forge an srn permission`() {
        shouldThrow<IllegalArgumentException> {
            repository.create("*", "sub", TenantId(newId()))
        }
        shouldThrow<IllegalArgumentException> {
            repository.create("acme:globex", "sub", TenantId(newId()))
        }
    }

    companion object {
        @Container
        @JvmStatic
        val POSTGRES = PostgreSQLContainer(DockerImageName.parse("postgres:18"))

        private lateinit var connection: Connection
        private lateinit var dsl: DSLContext

        @BeforeAll
        @JvmStatic
        fun setUpDatabase() {
            applyChangelog()

            // jOOQ keeps this connection for the lifetime of the test class.
            connection = newConnection()
            // The jOOQ sources are generated against H2, which upper-cases
            // unquoted identifiers; Postgres lower-cases them. Render names in
            // lower case so the generated USERS/NAME match the actual objects.
            dsl =
                DSL.using(
                    connection,
                    SQLDialect.POSTGRES,
                    Settings().withRenderNameCase(RenderNameCase.LOWER),
                )
        }

        @AfterAll
        @JvmStatic
        fun tearDownDatabase() {
            if (::connection.isInitialized) {
                connection.close()
            }
        }

        private fun newConnection(): Connection = DriverManager.getConnection(POSTGRES.jdbcUrl, POSTGRES.username, POSTGRES.password)

        private fun applyChangelog() {
            // Liquibase closes the underlying connection when the Database is
            // closed, so it gets its own rather than sharing the jOOQ one.
            val database =
                DatabaseFactory
                    .getInstance()
                    .findCorrectDatabaseImplementation(JdbcConnection(newConnection()))
            Liquibase(
                "db/changelog/db.changelog-master.yaml",
                ClassLoaderResourceAccessor(),
                database,
            ).use { it.update(Contexts(), LabelExpression()) }
        }
    }
}
