package de.solidblocks.cloud.model.secrets

import de.solidblocks.cloud.model.db.tables.records.SecretsRecord
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.jooq.SQLDialect
import org.jooq.TableField
import org.jooq.impl.DSL
import org.junit.jupiter.api.Test
import java.util.UUID

class SecretTypeTest {
    /**
     * `all` is the fixed vocabulary. A parameterised family has no fixed members, so it is
     * recognised by not being an object at all rather than by being listed here.
     */
    @Test
    fun `all registers every secret type declared as an object`() {
        val declared =
            SecretType::class.java.permittedSubclasses
                .filter { subclass -> subclass.declaredFields.any { it.name == "INSTANCE" } }
                .map { it.getDeclaredField("INSTANCE").get(null) }

        SecretType.all shouldContainExactlyInAnyOrder declared
    }

    @Test
    fun `fromRecord resolves a parameterised user password back to its user`() {
        SecretType.fromRecord(
            secretsRecord("${SecretType.SERVICE_POSTGRESQL_USER_PREFIX}reporting", SECRETS.SERVICE_ENVIRONMENT),
        ) shouldBe SecretType.ServicePostgresqlUserPassword("reporting")
    }

    /** The prefix is fixed, so a role name carrying dashes of its own comes back whole. */
    @Test
    fun `fromRecord keeps the dashes of a user password's role name`() {
        SecretType.fromRecord(
            secretsRecord("${SecretType.SERVICE_POSTGRESQL_USER_PREFIX}orders-eu", SECRETS.SERVICE_ENVIRONMENT),
        ) shouldBe SecretType.ServicePostgresqlUserPassword("orders-eu")
    }

    @Test
    fun `no fixed secret name reads as a parameterised user password`() {
        SecretType.all.forEach {
            it.secretName.startsWith(SecretType.SERVICE_POSTGRESQL_USER_PREFIX) shouldBe false
        }
    }

    /** The prefix alone is not a name: a role has one, and it is what the secret is filed under. */
    @Test
    fun `a user password scoped to anything but a service environment is unknown`() {
        shouldThrow<IllegalArgumentException> {
            SecretType.fromRecord(
                secretsRecord("${SecretType.SERVICE_POSTGRESQL_USER_PREFIX}reporting", SECRETS.ENVIRONMENT),
            )
        }
    }

    @Test
    fun `secret name and scope column identify exactly one secret type`() {
        SecretType.all
            .groupBy { it.secretName to it.tableField }
            .values
            .forEach { it shouldHaveSize 1 }
    }

    @Test
    fun `fromRecord resolves every secret type by name and scope column`() {
        SecretType.all.forEach { type ->
            SecretType.fromRecord(secretsRecord(type.secretName, type.tableField)) shouldBe type
        }
    }

    @Test
    fun `fromRecord rejects an unknown secret name`() {
        shouldThrow<IllegalArgumentException> {
            SecretType.fromRecord(secretsRecord("does-not-exist", SECRETS.ENVIRONMENT))
        }
    }

    private fun secretsRecord(
        name: String,
        scopeColumn: TableField<SecretsRecord, UUID?>,
    ): SecretsRecord =
        DSL.using(SQLDialect.POSTGRES).newRecord(SECRETS).apply {
            set(SECRETS.NAME, name)
            set(scopeColumn, UUID.randomUUID())
        }
}
