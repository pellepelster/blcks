package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import de.solidblocks.cloud.ansible.roles.PgbackrestRetention
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PostgresqlStandaloneServiceConfigTest {
    private val config =
        PostgresqlStandaloneServiceConfig(
            version = 17,
            databases =
                listOf(
                    PostgresqlDatabaseConfiguration(
                        "orders",
                        listOf(PostgresqlDatabaseUserConfiguration("app", admin = false, read = true, write = true)),
                    ),
                    PostgresqlDatabaseConfiguration("reports", emptyList()),
                ),
        )

    @Test
    fun `a configuration survives the round trip through the stored document`() {
        PostgresqlStandaloneServiceConfig.from(config.toConfiguration()) shouldBe config
    }

    @Test
    fun `the document keeps the version as the dropdown writes it`() {
        config.toConfiguration()[PostgresqlStandaloneServiceConfig.VERSION] shouldBe "17"
    }

    /**
     * Not the newest supported one: that default moves with every release, and a cluster read
     * under it would be pointed at another major version on its next apply.
     */
    @Test
    fun `a document without a version is refused rather than read as the newest`() {
        shouldThrow<IllegalStateException> { PostgresqlStandaloneServiceConfig.from(emptyMap()) }
        shouldThrow<IllegalStateException> {
            PostgresqlStandaloneServiceConfig.from(mapOf(PostgresqlStandaloneServiceConfig.VERSION to "seventeen"))
        }
    }

    @Test
    fun `a version reads whether the document holds it as text or as a number`() {
        PostgresqlStandaloneServiceConfig.from(mapOf(PostgresqlStandaloneServiceConfig.VERSION to "16")).version shouldBe 16
        PostgresqlStandaloneServiceConfig.from(mapOf(PostgresqlStandaloneServiceConfig.VERSION to 16)).version shouldBe 16
    }

    @Test
    fun `an entry without a name is left out, as the option validation is what reports it`() {
        val parsed =
            PostgresqlStandaloneServiceConfig.from(
                mapOf(
                    PostgresqlStandaloneServiceConfig.VERSION to "17",
                    PostgresqlStandaloneServiceConfig.DATABASES to
                        listOf(
                            mapOf(PostgresqlStandaloneServiceConfig.NAME to ""),
                            "junk",
                            mapOf(
                                PostgresqlStandaloneServiceConfig.NAME to "orders",
                                PostgresqlStandaloneServiceConfig.USERS to listOf(mapOf(PostgresqlStandaloneServiceConfig.ADMIN to true)),
                            ),
                        ),
                ),
            )

        parsed.databases shouldBe listOf(PostgresqlDatabaseConfiguration("orders", emptyList()))
    }

    @Test
    fun `a database is given an admin user of its own`() {
        PostgresqlStandaloneServiceConfig.adminUser("hello-world") shouldBe "hello-world_admin"
        config.roleNames() shouldBe listOf("orders", "orders_admin", "app", "reports", "reports_admin")
    }

    @Test
    fun `roleNames lists every owner and user once`() {
        val shared =
            PostgresqlStandaloneServiceConfig(
                17,
                listOf(
                    PostgresqlDatabaseConfiguration("a", listOf(PostgresqlDatabaseUserConfiguration("u", true, true, true))),
                    PostgresqlDatabaseConfiguration("b", listOf(PostgresqlDatabaseUserConfiguration("u", false, true, false))),
                ),
            )

        shared.roleNames() shouldBe listOf("a", "a_admin", "u", "b", "b_admin")
    }

    /**
     * Unlike the version, an absent window is read as the default rather than refused. Every
     * document written before the setting existed has no such key, and the default is the window
     * those instances were already given.
     */
    @Test
    fun `a document without a recovery window is read as the default`() {
        val stored = config.toConfiguration() - PostgresqlStandaloneServiceConfig.BACKUP_RETENTION_DAYS

        PostgresqlStandaloneServiceConfig.from(stored).backupRetentionDays shouldBe
            PgbackrestRetention.DEFAULT_RECOVERY_WINDOW_DAYS
    }

    /**
     * Clamped and not refused. The bounds are a product decision and may move, and a document
     * written under wider bounds must not make its service unreadable: an out of range value costs
     * the service the window it asked for, never the service itself.
     */
    @Test
    fun `a recovery window outside the bounds is clamped rather than refused`() {
        fun windowOf(value: String) =
            PostgresqlStandaloneServiceConfig
                .from(config.toConfiguration() + (PostgresqlStandaloneServiceConfig.BACKUP_RETENTION_DAYS to value))
                .backupRetentionDays

        windowOf("1") shouldBe PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS
        windowOf("365") shouldBe PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS
        windowOf("14") shouldBe 14
    }

    /** The editor posts numbers as strings, and the document keeps them that way. */
    @Test
    fun `the document keeps the recovery window as the editor writes it`() {
        PostgresqlStandaloneServiceConfig(version = 17, databases = emptyList(), backupRetentionDays = 21)
            .toConfiguration()[PostgresqlStandaloneServiceConfig.BACKUP_RETENTION_DAYS] shouldBe "21"
    }

    /**
     * The editor populates its form from the response object by attribute name, so the key the
     * document keeps has to be the name the response carries. Stated literally rather than through
     * the constant, which is what the editor's own option is named with too.
     */
    @Test
    fun `the recovery window is stored under the name the response carries`() {
        PostgresqlStandaloneServiceConfig.BACKUP_RETENTION_DAYS shouldBe "backupRetentionDays"
        config.toConfiguration() shouldContainKey "backupRetentionDays"
    }

    /** No caller can build a config that asks pgBackRest for a window nobody agreed to. */
    @Test
    fun `a recovery window outside the bounds cannot be constructed`() {
        shouldThrow<IllegalArgumentException> {
            PostgresqlStandaloneServiceConfig(version = 17, databases = emptyList(), backupRetentionDays = 1)
        }
    }
}
