package de.solidblocks.cloud.model

import com.zaxxer.hikari.HikariDataSource
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import javax.sql.DataSource

@SpringBootConfiguration
@EnableAutoConfiguration
@Import(ModelConfiguration::class)
class ModelTestConfiguration {
    @Bean
    fun dataSource(): DataSource =
        HikariDataSource().apply {
            jdbcUrl = "jdbc:postgresql://localhost:5432/test"
            username = "postgres"
            password = "postgres"
            maximumPoolSize = 2
        }
}
