package de.solidblocks.cloud.controller.jobs

import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor
import net.javacrumbs.shedlock.provider.jdbc.JdbcLockProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import javax.sql.DataSource

@Configuration
class JobsContextConfiguration {
    @Bean
    fun lockingTaskExecutor(dataSource: DataSource): DefaultLockingTaskExecutor = DefaultLockingTaskExecutor(JdbcLockProvider(dataSource))
}
