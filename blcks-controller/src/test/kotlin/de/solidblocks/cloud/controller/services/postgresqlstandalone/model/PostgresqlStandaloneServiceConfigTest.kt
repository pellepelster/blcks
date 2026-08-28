package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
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

    @Test
    fun `a missing version reads as the default a service is seeded with`() {
        PostgresqlStandaloneServiceConfig.from(emptyMap()).version shouldBe PostgresqlStandaloneService.DEFAULT_VERSION
    }

    @Test
    fun `an entry without a name is left out, as the option validation is what reports it`() {
        val parsed =
            PostgresqlStandaloneServiceConfig.from(
                mapOf(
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
}
