package de.solidblocks.cloud.controller.utils

import org.springdoc.core.models.GroupedOpenApi
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Splits the OpenAPI surface into two groups so each client generator can consume
 * the spec it can actually handle:
 *
 * - [frontendApiGroup] ("frontend") exposes the full API at `/v3/api-docs/frontend`,
 *   including the wizard UI configuration endpoint whose polymorphic
 *   `ConfigurationOption` schemas only the Angular client renders.
 * - [coreApiGroup] ("core") exposes everything except that one endpoint at
 *   `/v3/api-docs/core`. Those polymorphic schemas don't generate valid Kotlin and
 *   are not referenced by any other operation, so excluding the single UI path
 *   yields a spec that the other generated clients (blcks-admin-cli, and the go
 *   client in blcks-cli) generate cleanly.
 *
 * The Gradle `generateOpenApiDocs` task dumps both groups (see build.gradle.kts):
 * the core group to `openapi.json` and the frontend group to `frontend-openapi.json`.
 */
@Configuration
class OpenApiGroupsConfig {
    @Bean
    fun frontendApiGroup(): GroupedOpenApi =
        GroupedOpenApi
            .builder()
            .group("frontend")
            .pathsToMatch("/**")
            // the S3 wire format is XML and not consumed by generated clients
            .pathsToExclude("/s3/**")
            .build()

    @Bean
    fun coreApiGroup(): GroupedOpenApi =
        GroupedOpenApi
            .builder()
            .group("core")
            .pathsToExclude("/api/v1/services/wizard/configuration", "/s3/**")
            .build()
}
