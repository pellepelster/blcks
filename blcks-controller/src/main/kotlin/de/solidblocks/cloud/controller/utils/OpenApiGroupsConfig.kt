package de.solidblocks.cloud.controller.utils

import org.springdoc.core.models.GroupedOpenApi
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiGroupsConfig {
    @Bean
    fun frontendApiGroup(): GroupedOpenApi =
        GroupedOpenApi
            .builder()
            .group("frontend")
            .pathsToMatch("/**")
            .pathsToExclude("/s3/**", "/api/v1/admin/**", "/api/v1/tenant/status")
            .build()

    @Bean
    fun coreApiGroup(): GroupedOpenApi =
        GroupedOpenApi
            .builder()
            .group("core")
            .pathsToExclude("/api/v1/services/wizard/configuration", "/s3/**")
            .build()
}
