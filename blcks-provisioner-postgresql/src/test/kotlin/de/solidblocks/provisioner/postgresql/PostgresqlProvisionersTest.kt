package de.solidblocks.provisioner.postgresql

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.postgresql.database.PostgresqlDatabase
import de.solidblocks.provisioner.postgresql.database.PostgresqlDatabaseProvisioner
import de.solidblocks.provisioner.postgresql.grant.PostgresqlDatabaseGrant
import de.solidblocks.provisioner.postgresql.grant.PostgresqlDatabaseGrantProvisioner
import de.solidblocks.provisioner.postgresql.grant.PostgresqlDatabaseGrantRuntime
import de.solidblocks.provisioner.postgresql.user.PostgresqlUser
import de.solidblocks.provisioner.postgresql.user.PostgresqlUserProvisioner
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.postgresql.util.PSQLException
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

/**
 * The three provisioners against a real cluster. What the ssh implementation reaches through a
 * tunnel this test reaches on a published port - the resources, the sql and the diffs are the
 * same either way, so nothing here has to stand in for a machine.
 *
 * Each test brings its own roles and databases, named after a fresh uuid, so one cluster serves
 * them all and no test depends on what another left behind.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresqlProvisionersTest {
    private val postgres =
        GenericContainer("postgres:18")
            .withEnv("POSTGRES_USER", SUPERUSER)
            .withEnv("POSTGRES_PASSWORD", SUPERUSER_PASSWORD)
            .withExposedPorts(PostgresqlInstance.DEFAULT_PORT)
            .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2))
            .also { it.start() }

    private val serviceEnvironmentId = ServiceEnvironmentId(UUID.randomUUID())

    /** Read live by the lookup provider, so a password can be registered as the test needs it. */
    private val secrets = mutableMapOf<String, String>()

    private val connections by lazy { DirectPostgresqlConnections(postgres.host, postgres.firstMappedPort) }

    private val userProvisioner by lazy { PostgresqlUserProvisioner(connections) }
    private val databaseProvisioner by lazy { PostgresqlDatabaseProvisioner(connections) }
    private val grantProvisioner by lazy { PostgresqlDatabaseGrantProvisioner(connections) }

    private val context by lazy {
        TestProvisionerContext(
            listOf(FakeSecretLookupProvider(secrets), userProvisioner, databaseProvisioner, grantProvisioner),
        )
    }

    private val instance by lazy {
        PostgresqlInstance(
            TestServerLookup,
            // never resolved: the test connects to the cluster without a machine in front of it
            SecretLookup(SecretType.ServerSshPrivateKey, ServerId(UUID.randomUUID())),
            SecretLookup(SecretType.ServerSshHostPublicKey, ServerId(UUID.randomUUID())),
            SUPERUSER,
            secret(SecretType.ServicePostgresqlSuperuserPassword, SUPERUSER_PASSWORD),
        )
    }

    @Test
    fun `a user is missing until it is applied`() {
        runBlocking {
            val user = user(newName(), "secret1")

            userProvisioner.lookup(user.asLookup(), context) shouldBe null
            assertSoftly(userProvisioner.diff(user, context).diffData()) {
                it.status shouldBe missing
                it.changes.shouldHaveSize(0)
            }

            userProvisioner.apply(user, context).shouldBeInstanceOf<Success<*>>()

            userProvisioner.lookup(user.asLookup(), context)?.name shouldBe user.name
            userProvisioner.diff(user, context).diffData().status shouldBe up_to_date
        }
    }

    @Test
    fun `a password the user no longer has reads as a change`() {
        runBlocking {
            val name = newName()
            val user = user(name, "secret1")
            userProvisioner.apply(user, context).shouldBeInstanceOf<Success<*>>()

            val rotated = user(name, "secret2")
            assertSoftly(userProvisioner.diff(rotated, context).diffData()) {
                it.status shouldBe has_changes
                it.changes.shouldHaveSize(1)
                it.changes[0].name shouldBe "password"
                it.changes[0].changed shouldBe true
            }

            userProvisioner.apply(rotated, context).shouldBeInstanceOf<Success<*>>()
            userProvisioner.diff(rotated, context).diffData().status shouldBe up_to_date
        }
    }

    @Test
    fun `a database is created owned by the role it names`() {
        runBlocking {
            val owner = user(newName(), "secret1")
            val database = database(newName(), owner)

            databaseProvisioner.lookup(database.asLookup(), context) shouldBe null
            databaseProvisioner.diff(database, context).diffData().status shouldBe missing

            userProvisioner.apply(owner, context).shouldBeInstanceOf<Success<*>>()
            databaseProvisioner.apply(database, context).shouldBeInstanceOf<Success<*>>()

            assertSoftly(databaseProvisioner.lookup(database.asLookup(), context).shouldNotBeNull()) {
                it.name shouldBe database.name
                it.owner shouldBe owner.name
            }
            databaseProvisioner.diff(database, context).diffData().status shouldBe up_to_date
        }
    }

    @Test
    fun `a read grant allows select and refuses insert`() {
        runBlocking {
            val fixture = fixture()
            val grant = grant(fixture, read = true)

            grantProvisioner.lookup(grant.asLookup(), context) shouldBe null
            grantProvisioner.diff(grant, context).diffData().status shouldBe missing

            assertSoftly(grantProvisioner.apply(grant, context).shouldBeInstanceOf<Success<PostgresqlDatabaseGrantRuntime>>().data) {
                it.admin shouldBe false
                it.read shouldBe true
                it.write shouldBe false
            }
            grantProvisioner.diff(grant, context).diffData().status shouldBe up_to_date

            fixture.asUser {
                it.executeQuery("SELECT * FROM numbers").use { rows -> rows.next() shouldBe true }
                shouldThrow<PSQLException> { it.execute("INSERT INTO numbers VALUES (2)") }
            }
        }
    }

    @Test
    fun `a write grant allows insert and refuses select`() {
        runBlocking {
            val fixture = fixture()
            val grant = grant(fixture, write = true)

            grantProvisioner.apply(grant, context).shouldBeInstanceOf<Success<*>>()
            grantProvisioner.diff(grant, context).diffData().status shouldBe up_to_date

            fixture.asUser {
                it.execute("INSERT INTO numbers VALUES (2)")
                shouldThrow<PSQLException> { it.executeQuery("SELECT * FROM numbers") }
            }
        }
    }

    @Test
    fun `an admin grant carries read and write with it`() {
        runBlocking {
            val fixture = fixture()
            val grant = grant(fixture, admin = true)

            assertSoftly(grantProvisioner.apply(grant, context).shouldBeInstanceOf<Success<PostgresqlDatabaseGrantRuntime>>().data) {
                it.admin shouldBe true
                it.read shouldBe true
                it.write shouldBe true
            }
            grantProvisioner.diff(grant, context).diffData().status shouldBe up_to_date

            fixture.asUser {
                it.execute("CREATE TABLE letters (letter TEXT)")
                it.executeQuery("SELECT * FROM numbers").use { rows -> rows.next() shouldBe true }
            }
        }
    }

    /** Both the permissions the user holds and the ones it no longer holds are reported. */
    @Test
    fun `taking a permission away is a change on the grant`() {
        runBlocking {
            val fixture = fixture()
            grantProvisioner.apply(grant(fixture, read = true), context).shouldBeInstanceOf<Success<*>>()

            assertSoftly(grantProvisioner.diff(grant(fixture, write = true), context).diffData()) {
                it.status shouldBe has_changes
                it.changes.map { change -> change.name }.toSet() shouldBe setOf("read", "write")
            }
        }
    }

    /**
     * The grant is applied before the table exists, and the table is created by the owner
     * afterwards - which is what the default privileges the apply sets are there for.
     */
    @Test
    fun `a table the owner creates after the grant is covered too`() {
        runBlocking {
            val fixture = fixture()
            grantProvisioner.apply(grant(fixture, read = true), context).shouldBeInstanceOf<Success<*>>()

            fixture.asOwner { it.execute("CREATE TABLE later (id INT)") }

            fixture.asUser {
                it.executeQuery("SELECT * FROM later").use { rows -> rows.next() shouldBe false }
            }
            grantProvisioner.diff(grant(fixture, read = true), context).diffData().status shouldBe up_to_date
        }
    }

    /**
     * Every identifier is written through `enquoteIdentifier`, so a name postgres would refuse
     * unquoted is still a name blcks can carry - which is what lets a database be called after
     * the dash-separated thing that uses it.
     */
    @Test
    fun `a database and a role whose names carry dashes are created and granted`() {
        runBlocking {
            val owner = user("${newName()}-eu", "owner-secret")
            val database = database("${newName()}-eu", owner)
            val reader = user("${newName()}-ro", "user-secret")

            userProvisioner.apply(owner, context).shouldBeInstanceOf<Success<*>>()
            databaseProvisioner.apply(database, context).shouldBeInstanceOf<Success<*>>()
            userProvisioner.apply(reader, context).shouldBeInstanceOf<Success<*>>()

            databaseProvisioner.lookup(database.asLookup(), context).shouldNotBeNull().owner shouldBe owner.name

            val grant = PostgresqlDatabaseGrant(reader, database, false, true, false, instance)
            grantProvisioner.apply(grant, context).shouldBeInstanceOf<Success<*>>()
            grantProvisioner.diff(grant, context).diffData().status shouldBe up_to_date

            connect(database.name, owner.name, "owner-secret").use {
                it.createStatement().use { statement -> statement.execute("CREATE TABLE numbers (id INT)") }
            }
            connect(database.name, reader.name, "user-secret").use {
                it.createStatement().use { statement ->
                    statement.executeQuery("SELECT * FROM numbers").use { rows -> rows.next() shouldBe false }
                }
            }
        }
    }

    /**
     * A database with one table the owner already filled, and a role with no grant on it yet -
     * which is where every grant test starts.
     */
    private suspend fun fixture(): Fixture {
        val owner = user(newName(), "owner-secret")
        val database = database(newName(), owner)
        val user = user(newName(), "user-secret")

        userProvisioner.apply(owner, context).shouldBeInstanceOf<Success<*>>()
        databaseProvisioner.apply(database, context).shouldBeInstanceOf<Success<*>>()
        userProvisioner.apply(user, context).shouldBeInstanceOf<Success<*>>()

        val fixture = Fixture(owner, database, user)
        fixture.asOwner {
            it.execute("CREATE TABLE numbers (id INT)")
            it.execute("INSERT INTO numbers VALUES (1)")
        }

        return fixture
    }

    private inner class Fixture(
        val owner: PostgresqlUser,
        val database: PostgresqlDatabase,
        val user: PostgresqlUser,
    ) {
        fun asOwner(block: (java.sql.Statement) -> Unit) =
            connect(database.name, owner.name, "owner-secret").use { it.createStatement().use(block) }

        fun asUser(block: (java.sql.Statement) -> Unit) =
            connect(database.name, user.name, "user-secret").use { it.createStatement().use(block) }
    }

    private fun grant(
        fixture: Fixture,
        admin: Boolean = false,
        read: Boolean = false,
        write: Boolean = false,
    ) = PostgresqlDatabaseGrant(fixture.user, fixture.database, admin, read, write, instance)

    private fun user(
        name: String,
        password: String,
    ) = PostgresqlUser(name, secret(SecretType.ServicePostgresqlUserPassword(name), password), instance)

    private fun database(
        name: String,
        owner: PostgresqlUser,
    ) = PostgresqlDatabase(name, owner, instance)

    private fun secret(
        type: SecretType<ServiceEnvironmentId>,
        value: String,
    ) = SecretLookup(type, serviceEnvironmentId).also { secrets[it.name] = value }

    private fun connect(
        database: String,
        user: String,
        password: String,
    ): Connection =
        DriverManager.getConnection(
            "jdbc:postgresql://${postgres.host}:${postgres.firstMappedPort}/$database",
            user,
            password,
        )

    /**
     * A role or database name no other test uses. Both are identifiers, so the uuid's dashes are
     * dropped and it is given a leading letter.
     */
    private fun newName() = "t${UUID.randomUUID().toString().replace("-", "").take(16)}"

    private object TestServerRuntime : ServerResourceRuntime {
        override val ipAddress = "127.0.0.1"
        override val sshUser = "root"
    }

    private object TestServerLookup : BaseResourceLookup<TestServerRuntime>("test-server", emptySet()) {
        override fun logText() = "test server 'test-server'"
    }

    companion object {
        private const val SUPERUSER = "rds"
        private const val SUPERUSER_PASSWORD = "verysecret"
    }
}
