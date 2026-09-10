package de.solidblocks.cloud.controller.utils

import org.springdoc.core.models.GroupedOpenApi
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Splits the OpenAPI surface into two groups, so each client generator gets a spec it can handle:
 *
 * - [frontendApiGroup] ("frontend") exposes the full API at `/api-docs/frontend`, including the
 *   wizard UI configuration endpoint whose polymorphic `ConfigurationOption` schemas only the
 *   Angular client renders.
 * - [coreApiGroup] ("core") exposes everything except that endpoint at `/api-docs/core`. Those
 *   schemas do not generate valid Kotlin and no other operation references them, so leaving the one
 *   UI path out makes a spec the other generated clients read cleanly.
 *
 * The Gradle `generateOpenApiDocs` task dumps both groups (see build.gradle.kts): core to
 * `openapi.json`, frontend to `frontend-openapi.json`. The `/api-docs` prefix is springdoc's
 * `api-docs.path` from application.yml; the swagger ui at `/swagger-ui.html` lists both groups.
 */
@Configuration
class OpenApiGroupsConfig {
    @Bean
    fun frontendApiGroup(): GroupedOpenApi =
        GroupedOpenApi
            .builder()
            .group("frontend")
            .pathsToMatch("/**")
            // the S3 wire format is XML and not consumed by generated clients, and the admin
            // and tenant status endpoints have no caller in the console - generating them only
            // puts services nothing imports into its bundle. `/api/v1/info` is not among them:
            // the registration page reads the root domain from it.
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
