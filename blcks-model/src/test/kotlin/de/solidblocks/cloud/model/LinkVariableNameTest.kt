package de.solidblocks.cloud.model

import de.solidblocks.base.entities.ServiceName
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class LinkVariableNameTest {
    @Test
    fun `a variable is named after the target service, upper-cased`() {
        ModelConstants.linkVariableName(ServiceName("database-1"), null, "HOST") shouldBe "BLCKS_DATABASE_1_HOST"
    }

    @Test
    fun `a group's segment sits between the service and the variable`() {
        ModelConstants.linkVariableName(ServiceName("database-1"), "ADMIN", "USER") shouldBe "BLCKS_DATABASE_1_ADMIN_USER"
        ModelConstants.linkVariableName(ServiceName("database-1"), "orders", "PASSWORD") shouldBe "BLCKS_DATABASE_1_ORDERS_PASSWORD"
    }

    @Test
    fun `every character a shell would refuse in a name becomes an underscore`() {
        ModelConstants.linkVariableName(ServiceName("my.db_2"), null, "PORT") shouldBe "BLCKS_MY_DB_2_PORT"
    }
}
