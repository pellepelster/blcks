package de.solidblocks.cloud.model

import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.testcontainers.containers.PostgreSQLContainer

/**
 * Boots a minimal Spring context for the persistence layer against a
 * Testcontainers Postgres. Liquibase auto-config applies the default changelog
 * (classpath:/db/changelog/db.changelog-master.yaml) and jOOQ auto-config
 * provides the DSLContext (lower-case rendering via [ModelConfiguration]).
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@Import(ModelConfiguration::class)
class ModelTestConfiguration {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer<*> = PostgreSQLContainer("postgres:18")
}
