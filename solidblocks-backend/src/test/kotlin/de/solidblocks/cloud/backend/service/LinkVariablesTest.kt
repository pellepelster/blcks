package de.solidblocks.cloud.backend.service

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import org.junit.jupiter.api.Test

class LinkVariablesTest {
    @Test
    fun `postgres exposes its connection variables`() {
        PostgresService().linkVariables("docker").map { it.name } shouldContainExactly
            listOf("host", "port", "database", "username", "password")
    }

    @Test
    fun `a service offers no link variables by default`() {
        DockerService().linkVariables("postgresql").shouldBeEmpty()
    }
}
