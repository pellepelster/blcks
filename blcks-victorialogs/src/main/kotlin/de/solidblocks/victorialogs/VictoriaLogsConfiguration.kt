package de.solidblocks.victorialogs

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@EnableConfigurationProperties(VictoriaLogsProperties::class)
class VictoriaLogsConfiguration {
    @Bean
    fun victoriaLogsManager(properties: VictoriaLogsProperties) =
        VictoriaLogsManager(properties.url, properties.username, properties.password)

    @Bean
    fun logsTokenMinter(properties: VictoriaLogsProperties) = LogsTokenMinter(properties.signingKey)

    @Bean
    fun victoriaMetricsManager(properties: VictoriaLogsProperties) =
        VictoriaMetricsManager(properties.url, properties.username, properties.password)
}
