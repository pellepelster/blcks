package de.solidblocks.cloud.backend

import de.solidblocks.cloud.model.ModelConfiguration
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.testcontainers.containers.PostgreSQLContainer

/**
 * Boots the persistence layer (Liquibase + jOOQ via [ModelConfiguration]) against a
 * Testcontainers Postgres, mirroring the model module's test configuration, so
 * backend service beans can be exercised against a real database.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@Import(ModelConfiguration::class)
class BackendModelTestConfiguration {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer<*> = PostgreSQLContainer("postgres:18")
}
