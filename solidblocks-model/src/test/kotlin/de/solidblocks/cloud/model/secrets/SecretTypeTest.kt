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
    @Test
    fun `all registers every secret type`() {
        val declared =
            SecretType::class.java.permittedSubclasses.map {
                it.getDeclaredField("INSTANCE").get(null)
            }

        SecretType.all shouldContainExactlyInAnyOrder declared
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
