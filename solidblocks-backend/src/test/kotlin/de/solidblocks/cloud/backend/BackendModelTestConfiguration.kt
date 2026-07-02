package de.solidblocks.cloud.backend

import de.solidblocks.cloud.model.ModelConfiguration
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.testcontainers.containers.PostgreSQLContainer

@SpringBootConfiguration
@EnableAutoConfiguration
@Import(ModelConfiguration::class)
class BackendModelTestConfiguration {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer<*> = PostgreSQLContainer("postgres:18")
}
